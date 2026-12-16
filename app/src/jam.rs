//! GX Jam for Desktop (`gx-player`): E2EE Watch-Together (Mode A + Mode B Host-Stream).
//!
//! Interoperates over the wire with Android GX Player via:
//! - Supabase Auth (anonymous JWT), Edge Functions, and private Realtime channels (`jam:<nameplate>`)
//! - `gx_crypto` (SPAKE2, Noise KK, HKDF-SHA256, XChaCha20-Poly1305 AEAD, Ed25519/X25519)
//! - CBOR control frames matching `JamProtocol.kt`

use crate::jam_stream::{
    DesktopDirectTransport, DesktopStreamStore, DesktopWebRtcEvent, DesktopWebRtcTransport,
    DirectTransportMsg, LocalLoopbackStreamServer,
};
use base64::engine::general_purpose::{STANDARD as B64, URL_SAFE_NO_PAD as B64_URL};
use base64::Engine as _;
use gx_crypto::channel::{JamRole, JamSessionCrypto};
use gx_crypto::code::{generate_code_secret, generate_nonce_hex, normalize_code};
use gx_crypto::identity::{
    compute_friend_id, compute_mailbox_id, compute_safety_number, generate_identity, open_invite,
    seal_invite, sign_ed25519, IdentityKeypair,
};
use gx_crypto::noise::NoiseKkSession;
use gx_crypto::pake::Spake2Session;
pub use gx_jam::clock_sync::ClockSync;
pub use gx_jam::drift::{DriftController, DriftCorrection};
pub use gx_jam::protocol::{
    compare_fingerprints, decode_cbor, encode_cbor, frame_allowed_over_aead_relay,
    is_friend_presence_online, scheduled_reminder_trigger_ms, validate_cbor_limits,
    BufferingPayload, ChatPayload, ClockPingPayload, ClockPongPayload, DirectOfferPayload,
    DrawPoint, DrawStrokePayload, FileFingerprintPayload, FileMatchResult, FriendSavePayload,
    HelloPayload, JamControlMode, JamFrame, JamFrameType, JamQueueOpKind, JamQueuePlaybackMode,
    ParticipantSummary, PresenceHeartbeatPayload, QueueOpPayload, QueueStatePayload, ReactPayload,
    ReadyAckPayload, ReadyCheckPayload, ReqRatePayload, ReqSeekPayload, RoomStatePayload,
    ScheduledPartyPayload, SealedFriendInvitePayload, SharedQueueItem, StreamChunkDataPayload,
    StreamChunkReqPayload, StreamMetaPayload, StreamReadyPayload, SubtitleSharePayload,
    UdpChunkFragmentPayload, UdpOfferPayload, VoiceStatePayload, AEAD_RELAY_STREAM_BLOCKED_MSG,
    DRAW_MAX_POINTS_PER_STROKE, DRAW_MAX_STROKES, DRAW_STROKE_DP, HOST_LEFT_WAITING_MSG,
    MAX_AEAD_FRAME_BYTES, MAX_CBOR_DEPTH, MAX_CBOR_FRAME_BYTES, MAX_GUESTS, MAX_PARTICIPANTS,
    MAX_SUBTITLE_SHARE_BYTES, PRESENCE_HEARTBEAT_INTERVAL_MS, PRESENCE_STALE_AFTER_MS,
    PROTOCOL_VERSION_MAJOR, PROTOCOL_VERSION_MINOR, RECONNECTING_STATUS_MSG,
    SCHEDULED_REMINDER_LEAD_MS, STREAM_CHUNK_BYTES, VERSION_MISMATCH_MESSAGE, VOICE_DUCK_FACTOR,
};
pub use gx_jam::session::{
    sanitize_draw_stroke, upsert_draw_stroke, CorrectionEntry, SESSION_RESUME_WINDOW_MS,
};
use gx_jam::session::{
    HOST_HANDOFF_GRACE_MS, MAX_DIAGNOSTIC_CORRECTIONS, READY_CHECK_COUNTDOWN_MS,
    READY_CHECK_TIMEOUT_MS, SLOW_GUEST_STALL_LIMIT, SLOW_GUEST_WINDOW_MS,
};
use gx_jam::transport::JamConnectionKind;
use gx_jam::webrtc_peer::TurnIceServerSpec;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::collections::{HashMap, HashSet, VecDeque};
use std::fs::File;
use std::io::{Read, Seek, SeekFrom};
use std::path::{Path, PathBuf};
use std::sync::mpsc::{self, Receiver, Sender};
use std::sync::Arc;
use std::thread;
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};
use tungstenite::Message as WsMessage;

/// Returns true iff local direct LAN/UDP transport may be created (disabled under Hide My IP).
pub fn is_direct_transport_allowed(relay_only: bool) -> bool {
    !relay_only
}

pub const FAST_STREAM_CHUNK_BYTES: usize = 256 * 1024;
const HOST_READAHEAD_BLOCK_BYTES: usize = 2 * 1024 * 1024;

pub const MAX_STREAM_GUESTS: usize = 4;
const MAX_INVITE_AGE_MS: i64 = 5 * 60 * 1000;
const NONCE_RETENTION_MS: i64 = 10 * 60 * 1000;
const QUEUE_LINK_PREFIX: &str = "qlink_";

pub fn link_fingerprint(canonical_url: &str, duration_ms: i64) -> FileFingerprintPayload {
    let mut h = Sha256::new();
    h.update(b"gx-link-v1|");
    h.update(canonical_url.trim().as_bytes());
    let sha256_hex = hex_encode(&h.finalize());
    FileFingerprintPayload {
        sha256_hex,
        size_bytes: 0,
        duration_ms: duration_ms.max(0),
    }
}

pub fn encode_queue_link_item_id(url: &str) -> String {
    format!(
        "{QUEUE_LINK_PREFIX}{}",
        B64_URL.encode(url.trim().as_bytes())
    )
}

pub fn decode_queue_link_item_id(item_id: &str) -> Option<String> {
    let tail = item_id.strip_prefix(QUEUE_LINK_PREFIX)?;
    let raw = B64_URL.decode(tail.as_bytes()).ok()?;
    let url = String::from_utf8(raw).ok()?;
    if url.starts_with("http://") || url.starts_with("https://") {
        Some(url)
    } else {
        None
    }
}

fn epoch_now_ms() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0)
}

pub fn extract_jam_code_input(raw: &str) -> String {
    let trimmed = raw.trim();
    let payload = trimmed
        .rsplit_once('#')
        .map(|(_, tail)| tail)
        .unwrap_or(trimmed);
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

pub fn validate_scheduled_party_invite(
    payload: &ScheduledPartyPayload,
    authenticated_ed_hex: &str,
    seen_nonces: &mut HashMap<String, i64>,
    now_ms: i64,
) -> bool {
    seen_nonces.retain(|_, seen_at| now_ms - *seen_at <= NONCE_RETENTION_MS);
    if payload.party_id.trim().is_empty()
        || payload.host_uid.trim().is_empty()
        || payload.scheduled_start_epoch_ms <= now_ms
    {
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
    let key = format!("{clean_auth}|sched|{clean_nonce}");
    if seen_nonces.contains_key(&key) {
        return false;
    }
    seen_nonces.insert(key, now_ms);
    true
}

pub fn validate_presence_heartbeat(
    payload: &PresenceHeartbeatPayload,
    authenticated_ed_hex: &str,
    seen_nonces: &mut HashMap<String, i64>,
    now_ms: i64,
) -> bool {
    seen_nonces.retain(|_, seen_at| now_ms - *seen_at <= NONCE_RETENTION_MS);
    let clean_auth = authenticated_ed_hex.trim().to_ascii_lowercase();
    let clean_sender = payload.sender_ed_pub_hex.trim().to_ascii_lowercase();
    if clean_auth.is_empty() || clean_auth != clean_sender {
        return false;
    }
    if payload.ts_ms <= 0 || (now_ms - payload.ts_ms).abs() > PRESENCE_STALE_AFTER_MS {
        return false;
    }
    let clean_nonce = payload.nonce_hex.trim().to_ascii_lowercase();
    if clean_nonce.len() < 16 {
        return false;
    }
    let key = format!("{clean_auth}|pres|{clean_nonce}");
    if seen_nonces.contains_key(&key) {
        return false;
    }
    seen_nonces.insert(key, now_ms);
    true
}

pub fn build_sealed_presence_heartbeats(
    identity: &StoredIdentity,
    friends: &[DesktopFriend],
    presence_enabled: bool,
    now_ms: i64,
) -> Vec<(String, Vec<u8>)> {
    if !presence_enabled {
        return Vec::new();
    }
    let Ok(kp) = identity.to_keypair() else {
        return Vec::new();
    };
    let mut out = Vec::new();
    for f in friends.iter().filter(|f| !f.blocked) {
        let payload = PresenceHeartbeatPayload {
            sender_ed_pub_hex: identity.ed_pub_hex.clone(),
            ts_ms: now_ms,
            nonce_hex: generate_nonce_hex(),
            online: true,
        };
        let Ok(inner) = encode_cbor(&payload) else {
            continue;
        };
        let frame = JamFrame {
            v: 1,
            seq: 1,
            frame_type: JamFrameType::PRESENCE_HEARTBEAT,
            sent_at: now_ms,
            payload: inner,
        };
        let (Ok(frame_bytes), Ok(friend_x)) = (encode_cbor(&frame), hex_decode(&f.x_pub_hex))
        else {
            continue;
        };
        if let Ok(sealed) = seal_invite(kp.ed_priv.clone(), friend_x, frame_bytes) {
            out.push((f.mailbox_id.clone(), sealed));
        }
    }
    out
}

pub const RESUME_SYNC_KIND_V1: &str = "resume_sync_v1";
const RESUME_SYNC_MAX_SKEW_MS: i64 = 5 * 60_000;
const RESUME_SYNC_MAX_AGE_MS: i64 = 30 * 24 * 3_600_000;

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct ResumeSyncEnvelope {
    pub gx_kind: String,
    pub fp: String,
    pub size: u64,
    pub pos_ms: i64,
    pub dur_ms: i64,
    pub ts_ms: i64,
    pub sender_ed: String,
    pub nonce: String,
}

pub fn build_sealed_resume_sync_packets(
    identity: &StoredIdentity,
    friends: &[DesktopFriend],
    fp_hex: &str,
    file_size_bytes: u64,
    pos_ms: i64,
    dur_ms: i64,
    now_ms: i64,
) -> Vec<(String, Vec<u8>)> {
    let Ok(kp) = identity.to_keypair() else {
        return Vec::new();
    };
    let clean_fp = fp_hex.trim().to_ascii_lowercase();
    if clean_fp.len() != 64 {
        return Vec::new();
    }
    let mut targets: HashMap<String, String> = HashMap::new();
    for f in friends.iter().filter(|f| !f.blocked) {
        targets.insert(f.mailbox_id.clone(), f.x_pub_hex.clone());
    }
    targets.insert(identity.mailbox_id(), identity.x_pub_hex.clone());

    let mut out = Vec::new();
    for (mailbox_id, x_hex) in targets {
        let Ok(receiver_x) = hex_decode(&x_hex) else {
            continue;
        };
        let env = ResumeSyncEnvelope {
            gx_kind: RESUME_SYNC_KIND_V1.into(),
            fp: clean_fp.clone(),
            size: file_size_bytes,
            pos_ms: pos_ms.max(0),
            dur_ms: dur_ms.max(0),
            ts_ms: now_ms,
            sender_ed: identity.ed_pub_hex.to_ascii_lowercase(),
            nonce: generate_nonce_hex(),
        };
        let Ok(json_bytes) = serde_json::to_vec(&env) else {
            continue;
        };
        if let Ok(sealed) = seal_invite(kp.ed_priv.clone(), receiver_x, json_bytes) {
            out.push((mailbox_id, sealed));
        }
    }
    out
}

pub fn try_parse_and_verify_resume_sync_envelope(
    payload: &[u8],
    authenticated_sender_ed_hex: &str,
    seen_nonces: &mut HashMap<String, i64>,
    now_ms: i64,
) -> Option<ResumeSyncEnvelope> {
    if !payload.starts_with(b"{") {
        return None;
    }
    let env: ResumeSyncEnvelope = serde_json::from_slice(payload).ok()?;
    if env.gx_kind != RESUME_SYNC_KIND_V1 {
        return None;
    }
    let auth_ed = authenticated_sender_ed_hex.trim().to_ascii_lowercase();
    if env.sender_ed.trim().to_ascii_lowercase() != auth_ed || auth_ed.is_empty() {
        return None;
    }
    let fp = env.fp.trim().to_ascii_lowercase();
    if fp.len() != 64 || !fp.chars().all(|c| c.is_ascii_hexdigit()) {
        return None;
    }
    if env.ts_ms <= 0
        || env.ts_ms > now_ms + RESUME_SYNC_MAX_SKEW_MS
        || now_ms - env.ts_ms > RESUME_SYNC_MAX_AGE_MS
    {
        return None;
    }
    let nonce = env.nonce.trim().to_ascii_lowercase();
    if nonce.len() < 16 {
        return None;
    }
    let nonce_key = format!("rs:{auth_ed}:{nonce}");
    if seen_nonces.contains_key(&nonce_key) {
        return None;
    }
    seen_nonces.insert(nonce_key, now_ms);
    Some(ResumeSyncEnvelope {
        gx_kind: env.gx_kind,
        fp,
        size: env.size,
        pos_ms: env.pos_ms.max(0),
        dur_ms: env.dur_ms.max(0),
        ts_ms: env.ts_ms,
        sender_ed: auth_ed,
        nonce,
    })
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

/// Bounded frame decrypt + CBOR decode entrypoint for ingress validation and fuzzing.
pub fn decrypt_aead_and_decode_jam(
    crypto: &JamSessionCrypto,
    raw_aead: &[u8],
) -> Result<JamFrame, String> {
    if raw_aead.len() > MAX_AEAD_FRAME_BYTES {
        return Err(format!(
            "AEAD frame exceeds max size ({} > {} bytes)",
            raw_aead.len(),
            MAX_AEAD_FRAME_BYTES
        ));
    }
    let dec = crypto
        .decrypt_frame(raw_aead.to_vec())
        .map_err(|e| format!("AEAD decrypt failed: {e}"))?;
    decode_cbor::<JamFrame>(&dec.plaintext).map_err(|e| e.to_string())
}

fn try_decode_frame_payload(frame: &JamFrame) {
    match frame.frame_type {
        JamFrameType::HELLO => {
            let _ = decode_cbor::<HelloPayload>(&frame.payload);
        }
        JamFrameType::FILE_FP => {
            let _ = decode_cbor::<FileFingerprintPayload>(&frame.payload);
        }
        JamFrameType::CLOCK_PING => {
            let _ = decode_cbor::<ClockPingPayload>(&frame.payload);
        }
        JamFrameType::CLOCK_PONG => {
            let _ = decode_cbor::<ClockPongPayload>(&frame.payload);
        }
        JamFrameType::STATE => {
            let _ = decode_cbor::<RoomStatePayload>(&frame.payload);
        }
        JamFrameType::REQ_PLAY
        | JamFrameType::REQ_PAUSE
        | JamFrameType::BUFFERING
        | JamFrameType::READY
        | JamFrameType::REQ_CHANGE_VIDEO
        | JamFrameType::DRAW_CLEAR
        | JamFrameType::BYE => {}
        JamFrameType::REQ_SEEK => {
            let _ = decode_cbor::<ReqSeekPayload>(&frame.payload);
        }
        JamFrameType::REQ_RATE => {
            let _ = decode_cbor::<ReqRatePayload>(&frame.payload);
        }
        JamFrameType::CHAT => {
            let _ = decode_cbor::<ChatPayload>(&frame.payload);
        }
        JamFrameType::REACT => {
            let _ = decode_cbor::<ReactPayload>(&frame.payload);
        }
        JamFrameType::FRIEND_SAVE => {
            let _ = decode_cbor::<FriendSavePayload>(&frame.payload);
        }
        JamFrameType::STREAM_META => {
            let _ = decode_cbor::<StreamMetaPayload>(&frame.payload);
        }
        JamFrameType::STREAM_READY => {
            let _ = decode_cbor::<StreamReadyPayload>(&frame.payload);
        }
        JamFrameType::SUBTITLE_SHARE => {
            let _ = decode_cbor::<SubtitleSharePayload>(&frame.payload);
        }
        JamFrameType::STREAM_REQ => {
            let _ = decode_cbor::<StreamChunkReqPayload>(&frame.payload);
        }
        JamFrameType::STREAM_DATA => {
            let _ = decode_cbor::<StreamChunkDataPayload>(&frame.payload);
        }
        JamFrameType::DIRECT_OFFER => {
            let _ = decode_cbor::<DirectOfferPayload>(&frame.payload);
        }
        JamFrameType::UDP_OFFER => {
            let _ = decode_cbor::<UdpOfferPayload>(&frame.payload);
        }
        JamFrameType::READY_CHECK => {
            let _ = decode_cbor::<ReadyCheckPayload>(&frame.payload);
        }
        JamFrameType::READY_ACK => {
            let _ = decode_cbor::<ReadyAckPayload>(&frame.payload);
        }
        JamFrameType::QUEUE_STATE => {
            let _ = decode_cbor::<QueueStatePayload>(&frame.payload);
        }
        JamFrameType::QUEUE_OP => {
            let _ = decode_cbor::<QueueOpPayload>(&frame.payload);
        }
        JamFrameType::SCHEDULED_INVITE => {
            let _ = decode_cbor::<ScheduledPartyPayload>(&frame.payload);
        }
        JamFrameType::PRESENCE_HEARTBEAT => {
            let _ = decode_cbor::<PresenceHeartbeatPayload>(&frame.payload);
        }
        JamFrameType::DRAW_STROKE => {
            let _ = decode_cbor::<DrawStrokePayload>(&frame.payload);
        }
        JamFrameType::VOICE_STATE => {
            let _ = decode_cbor::<VoiceStatePayload>(&frame.payload);
        }
    }
}

/// Fuzz harness exercising raw AEAD decryption + bounded CBOR decode + AEAD-authenticated CBOR fuzzing.
pub fn fuzz_frame_decrypt_and_decode(data: &[u8]) {
    let key = vec![0x5Au8; 32];
    let Ok(sender) = gx_crypto::channel::create_stream_cipher(JamRole::Host, key.clone()) else {
        return;
    };
    let Ok(receiver) = gx_crypto::channel::create_stream_cipher(JamRole::Guest, key) else {
        return;
    };

    // Path 1: Arbitrary raw bytes directly into AEAD decrypt + CBOR decode
    if let Ok(frame) = decrypt_aead_and_decode_jam(&receiver, data) {
        try_decode_frame_payload(&frame);
    }

    // Path 2: Arbitrary bytes as authenticated plaintext through encrypt -> decrypt -> bounded CBOR decode
    if data.len() <= MAX_CBOR_FRAME_BYTES {
        if let Ok(sealed) = sender.encrypt_frame(data.to_vec()) {
            if let Ok(frame) = decrypt_aead_and_decode_jam(&receiver, &sealed) {
                try_decode_frame_payload(&frame);
            }
        }
    }

    // Path 3: Direct bounded CBOR decode across secondary wire types
    let _ = decode_cbor::<SealedFriendInvitePayload>(data);
    let _ = decode_cbor::<UdpChunkFragmentPayload>(data);
}

pub fn compute_file_fingerprint(
    path: &Path,
    duration_ms: i64,
) -> Result<FileFingerprintPayload, String> {
    const SLICE: usize = 4 * 1024 * 1024;
    let mut f = File::open(path).map_err(|e| format!("Cannot open file: {e}"))?;
    let size = f
        .metadata()
        .map_err(|e| format!("Metadata error: {e}"))?
        .len();
    let mut hasher = Sha256::new();
    hasher.update(size.to_be_bytes());

    let mut buf = vec![0u8; SLICE];
    if size <= (SLICE * 3) as u64 {
        let mut remaining = size;
        while remaining > 0 {
            let to_read = (remaining as usize).min(SLICE);
            let mut total = 0usize;
            while total < to_read {
                let n = f
                    .read(&mut buf[total..to_read])
                    .map_err(|e| format!("Read error: {e}"))?;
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
            f.seek(SeekFrom::Start(off))
                .map_err(|e| format!("Seek error: {e}"))?;
            let mut total = 0usize;
            while total < SLICE {
                let n = f
                    .read(&mut buf[total..SLICE])
                    .map_err(|e| format!("Read error: {e}"))?;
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
        let byte =
            u8::from_str_radix(&clean[i..i + 2], 16).map_err(|_| "Invalid hex char".to_string())?;
        out.push(byte);
    }
    Ok(out)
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

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq, Eq)]
pub struct FriendWatchHistoryEntry {
    pub entry_id: String,
    pub friend_id: String,
    pub video_title: String,
    pub video_path: String,
    pub duration_ms: i64,
    pub watched_at_ms: i64,
}

fn watch_history_key(identity: &StoredIdentity) -> Vec<u8> {
    let mut h = Sha256::new();
    h.update(b"gx-jam-watch-history-v1|");
    h.update(identity.ed_priv_hex.as_bytes());
    h.update(b"|");
    h.update(identity.x_priv_hex.as_bytes());
    h.finalize().to_vec()
}

pub fn load_encrypted_watch_history_at(
    path: &Path,
    identity: &StoredIdentity,
) -> Vec<FriendWatchHistoryEntry> {
    let Ok(raw) = std::fs::read(path) else {
        return Vec::new();
    };
    let Ok(cipher) =
        gx_crypto::channel::create_stream_cipher(JamRole::Guest, watch_history_key(identity))
    else {
        return Vec::new();
    };
    let Ok(dec) = cipher.decrypt_frame(raw) else {
        return Vec::new();
    };
    serde_json::from_slice(&dec.plaintext).unwrap_or_default()
}

pub fn save_encrypted_watch_history_at(
    path: &Path,
    identity: &StoredIdentity,
    entries: &[FriendWatchHistoryEntry],
) {
    let Ok(json) = serde_json::to_vec(entries) else {
        return;
    };
    let Ok(cipher) =
        gx_crypto::channel::create_stream_cipher(JamRole::Host, watch_history_key(identity))
    else {
        return;
    };
    let Ok(sealed) = cipher.encrypt_frame(json) else {
        return;
    };
    if let Some(dir) = path.parent() {
        let _ = std::fs::create_dir_all(dir);
    }
    let _ = std::fs::write(path, sealed);
}

fn watch_history_path() -> PathBuf {
    jam_data_dir().join("jam_watch_history.enc")
}

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq, Eq)]
pub struct ScheduledWatchPartyDesktop {
    pub party_id: String,
    pub host_name: String,
    pub video_title: String,
    pub scheduled_start_epoch_ms: i64,
    pub reminder_trigger_ms: i64,
    pub reminder_fired: bool,
}

fn scheduled_parties_path() -> PathBuf {
    jam_data_dir().join("jam_scheduled_parties.json")
}

pub fn load_scheduled_parties_at(path: &Path) -> Vec<ScheduledWatchPartyDesktop> {
    std::fs::read(path)
        .ok()
        .and_then(|b| serde_json::from_slice(&b).ok())
        .unwrap_or_default()
}

pub fn save_scheduled_parties_at(path: &Path, list: &[ScheduledWatchPartyDesktop]) {
    if let Some(dir) = path.parent() {
        let _ = std::fs::create_dir_all(dir);
    }
    if let Ok(json) = serde_json::to_vec_pretty(list) {
        let _ = std::fs::write(path, json);
    }
}

pub fn format_safety_number(my_ed_pub_hex: &str, peer_ed_pub_hex: &str) -> String {
    let Ok(a) = hex_decode(my_ed_pub_hex) else {
        return String::new();
    };
    let Ok(b) = hex_decode(peer_ed_pub_hex) else {
        return String::new();
    };
    let Ok(raw) = compute_safety_number(a, b) else {
        return String::new();
    };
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
    pub can_control: bool,
    pub catching_up: bool,
}

#[derive(Clone, Debug)]
#[allow(dead_code)]
pub struct JamChatItem {
    pub id: String,
    pub sender_id: String,
    pub sender_name: String,
    pub text: String,
    pub sent_at_ms: i64,
    pub is_local: bool,
}

#[derive(Clone, Debug)]
#[allow(dead_code)]
pub struct JamFloatingReactionItem {
    pub id: i64,
    pub sender_name: String,
    pub symbol: String,
    pub position_ms: Option<i64>,
    pub created_at: Instant,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct JamPinnedReactionItem {
    pub id: i64,
    pub sender_name: String,
    pub symbol: String,
    pub position_ms: i64,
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

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct JamReadyCheckView {
    pub check_id: String,
    pub local_ready: bool,
    pub ready_count: usize,
    pub total_count: usize,
    pub ready_peer_ids: Vec<String>,
    pub remaining_wait_sec: i32,
    pub can_force_start: bool,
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
    pub status_banner: Option<String>,
    pub path_type: String,
    pub clock_offset_ms: i64,
    pub bytes_in: u64,
    pub bytes_out: u64,
    pub last_corrections: Vec<CorrectionEntry>,
    pub drift_ms: i64,
    pub rtt_ms: i64,
    pub participants: Vec<JamParticipantView>,
    pub remote_stream_meta: Option<StreamMetaPayload>,
    pub stream_progress_bytes: u64,
    pub stream_blocked_reason: Option<String>,
    pub can_control_playback: bool,
    pub can_change_video: bool,
    pub allow_viewer_video_change: bool,
    #[allow(dead_code)]
    pub active_source_peer_id: String,
    pub room_playing: bool,
    pub room_pos_ms: i64,
    pub room_duration_ms: i64,
    pub room_rate: f32,
    pub clock_synced: bool,
    pub pause_on_buffer: bool,
    pub video_title: String,
    pub ready_check: Option<JamReadyCheckView>,
    pub countdown_sec: Option<i32>,
    pub pinned_reactions: Vec<JamPinnedReactionItem>,
    pub queue: Vec<SharedQueueItem>,
    pub local_can_add_queue: bool,
    pub queue_allow_members: bool,
    pub draw_strokes: Vec<DrawStrokePayload>,
    pub voice_open_mic: bool,
    pub local_voice_speaking: bool,
    pub speaking_peer_ids: Vec<String>,
    pub muted_voice_peer_ids: Vec<String>,
    pub video_duck_factor: f32,
    pub local_uid: String,
    pub local_video_path: Option<String>,
    pub active_link_url: Option<String>,
    pub active_link_platform: Option<String>,
    pub resolving_link: bool,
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
            status_banner: None,
            path_type: "AeadRelay".into(),
            clock_offset_ms: 0,
            bytes_in: 0,
            bytes_out: 0,
            last_corrections: Vec::new(),
            drift_ms: 0,
            rtt_ms: 0,
            participants: Vec::new(),
            remote_stream_meta: None,
            stream_progress_bytes: 0,
            stream_blocked_reason: None,
            can_control_playback: true,
            can_change_video: false,
            allow_viewer_video_change: false,
            active_source_peer_id: String::new(),
            room_playing: false,
            room_pos_ms: 0,
            room_duration_ms: 0,
            room_rate: 1.0,
            clock_synced: false,
            pause_on_buffer: true,
            video_title: String::new(),
            ready_check: None,
            countdown_sec: None,
            pinned_reactions: Vec::new(),
            queue: Vec::new(),
            local_can_add_queue: true,
            queue_allow_members: false,
            draw_strokes: Vec::new(),
            voice_open_mic: false,
            local_voice_speaking: false,
            speaking_peer_ids: Vec::new(),
            muted_voice_peer_ids: Vec::new(),
            video_duck_factor: 1.0,
            local_uid: String::new(),
            local_video_path: None,
            active_link_url: None,
            active_link_platform: None,
            resolving_link: false,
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
    StartHostLink {
        display_name: String,
        url: String,
        user_agent: String,
        relay_only: bool,
    },
    ChangeLinkVideo {
        url: String,
        user_agent: String,
        from_local_open: bool,
    },
    InternalLinkResolved {
        for_host_start: bool,
        for_switch: bool,
        display_name: String,
        relay_only: bool,
        canonical_url: String,
        result: Result<crate::link_downloader::ResolvedLinkStream, String>,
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
    ChangeVideo {
        path: PathBuf,
        duration_ms: i64,
        from_local_open: bool,
    },
    ChangeVirtualVideo {
        title: String,
        duration_ms: i64,
    },
    ShareSubtitle {
        file_name: String,
        content: String,
    },
    ForceResync,
    SetPauseOnBuffer(bool),
    SetTightSync(bool),
    HostSyncInitial {
        pos_ms: i64,
        playing: bool,
        rate: f32,
    },
    StartModeBStream,
    EnterPlayer,
    StartReadyCheck,
    RespondReadyCheck(bool),
    ForceReadyCheckStart,
    SetControlMode(JamControlMode),
    SetPeerControl {
        peer_id: String,
        allowed: bool,
    },
    SetAllowViewerVideoChange(bool),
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
    ReplayPinnedReaction(i64),
    AddQueueItem {
        item_id: String,
        path: Option<PathBuf>,
        title: String,
        duration_ms: i64,
        playback_mode: JamQueuePlaybackMode,
    },
    UpvoteQueueItem(String),
    RemoveQueueItem(String),
    SetQueueItemMode {
        item_id: String,
        playback_mode: JamQueuePlaybackMode,
    },
    SetQueueAllowMembers(bool),
    AdvanceQueue(Option<JamQueuePlaybackMode>),
    SendDrawStroke {
        stroke_id: String,
        color_idx: u8,
        points: Vec<DrawPoint>,
    },
    ClearDrawStrokes,
    SetVoiceTalking(bool),
    SetVoiceOpenMic(bool),
    SetPeerVoiceMuted {
        peer_id: String,
        muted: bool,
    },
    ScheduleWatchParty {
        friends: Vec<DesktopFriend>,
        display_name: String,
        video_title: String,
        scheduled_start_epoch_ms: i64,
    },
    SetPresenceEnabled(bool),
    PublishResumeSync {
        path: PathBuf,
        pos_ms: i64,
        dur_ms: i64,
    },
    SaveFriend(String),
    SyncFriends(Vec<DesktopFriend>),
    CheckPendingInvites,
    KickPeer(String),
    Leave,
}

#[allow(clippy::large_enum_variant)]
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
    ModeBStreamReady(String, String),
    LinkStreamReady(crate::link_downloader::ResolvedLinkStream),
    LinkResolveFailed(String),
    SubtitleReceived {
        file_name: String,
        content: String,
    },
    QueueItemStarted {
        item: SharedQueueItem,
        local_path: Option<PathBuf>,
    },
    ScheduledPartyAdded(ScheduledWatchPartyDesktop),
    FriendPresence {
        friend_id: String,
        online: bool,
        seen_at_ms: i64,
    },
    SyncedResumeReceived {
        fp: String,
        pos_ms: i64,
        dur_ms: i64,
        ts_ms: i64,
    },
    Toast(String),
}

// ---------------------------------------------------------------------------
// Desktop Jam Controller (held by PlayerApp)
// ---------------------------------------------------------------------------

pub struct DesktopJamController {
    pub identity: StoredIdentity,
    pub friends: Vec<DesktopFriend>,
    pub watch_history: Vec<FriendWatchHistoryEntry>,
    pub scheduled_parties: Vec<ScheduledWatchPartyDesktop>,
    pub online_friends: HashMap<String, i64>,
    pub snap: JamUiSnapshot,
    pub chat: Vec<JamChatItem>,
    pub unread_chat: usize,
    pub reactions: Vec<JamFloatingReactionItem>,
    pub pending_invite: Option<PendingInviteView>,
    pub join_code_input: String,
    pub display_name_input: String,
    pub chat_draft: String,
    pub link_input: String,
    pub link_error: Option<String>,
    pub show_chat_drawer: bool,
    pub active_tab: usize, // 0 = Session, 1 = Chat, 2 = Friends
    pub selected_friend_id: Option<String>,
    pub show_my_qr: bool,
    tx: Sender<JamCmd>,
    rx: Receiver<JamEvent>,
}

impl Default for DesktopJamController {
    fn default() -> Self {
        Self::new()
    }
}

impl DesktopJamController {
    pub fn new() -> Self {
        let identity = load_or_create_identity();
        let friends = load_friends();
        let watch_history = load_encrypted_watch_history_at(&watch_history_path(), &identity);
        let scheduled_parties = load_scheduled_parties_at(&scheduled_parties_path());
        let (cmd_tx, cmd_rx) = mpsc::channel();
        let (evt_tx, evt_rx) = mpsc::channel();

        let id_clone = identity.clone();
        let worker_cmd_tx = cmd_tx.clone();
        thread::spawn(move || {
            run_jam_worker(id_clone, worker_cmd_tx, cmd_rx, evt_tx);
        });

        Self {
            identity,
            friends,
            watch_history,
            scheduled_parties,
            online_friends: HashMap::new(),
            snap: JamUiSnapshot::default(),
            chat: Vec::new(),
            unread_chat: 0,
            reactions: Vec::new(),
            pending_invite: None,
            join_code_input: String::new(),
            display_name_input: "Desktop".into(),
            chat_draft: String::new(),
            link_input: String::new(),
            link_error: None,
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
        self.reactions
            .retain(|r| now.duration_since(r.created_at) < Duration::from_millis(1500));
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
                    if s.active
                        && s.room_playing
                        && s.participants.len() > 1
                        && !s.video_title.trim().is_empty()
                    {
                        self.record_watched_snapshot(s);
                    }
                    if !s.active {
                        self.chat.clear();
                        self.unread_chat = 0;
                        self.reactions.clear();
                    }
                }
                JamEvent::LinkStreamReady(_) => {
                    self.link_error = None;
                }
                JamEvent::LinkResolveFailed(msg) => {
                    self.link_error = Some(msg.clone());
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
                JamEvent::ScheduledPartyAdded(sp) => {
                    self.scheduled_parties.retain(|x| x.party_id != sp.party_id);
                    self.scheduled_parties.push(sp.clone());
                    self.scheduled_parties
                        .sort_by_key(|x| x.scheduled_start_epoch_ms);
                    save_scheduled_parties_at(&scheduled_parties_path(), &self.scheduled_parties);
                }
                JamEvent::FriendPresence {
                    friend_id,
                    online,
                    seen_at_ms,
                } => {
                    if *online {
                        self.online_friends.insert(friend_id.clone(), *seen_at_ms);
                    } else {
                        self.online_friends.remove(friend_id);
                    }
                }
                _ => {}
            }
            out.push(ev);
        }
        let now_epoch = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|d| d.as_millis() as i64)
            .unwrap_or(0);
        self.online_friends
            .retain(|_, seen| is_friend_presence_online(*seen, now_epoch));
        let mut fired_any = false;
        for sp in &mut self.scheduled_parties {
            if !sp.reminder_fired
                && now_epoch >= sp.reminder_trigger_ms
                && now_epoch <= sp.scheduled_start_epoch_ms
            {
                sp.reminder_fired = true;
                fired_any = true;
                out.push(JamEvent::Toast(format!(
                    "Watch party starts in 10 minutes: {}",
                    sp.video_title
                )));
            }
        }
        if fired_any {
            save_scheduled_parties_at(&scheduled_parties_path(), &self.scheduled_parties);
        }
        out
    }

    pub fn is_friend_online(&self, friend_id: &str, now_ms: i64) -> bool {
        self.online_friends
            .get(friend_id)
            .is_some_and(|seen| is_friend_presence_online(*seen, now_ms))
    }

    pub fn upsert_friend(&mut self, friend: DesktopFriend) {
        if let Some(existing) = self
            .friends
            .iter_mut()
            .find(|x| x.friend_id == friend.friend_id)
        {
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
        self.watch_history.retain(|h| h.friend_id != friend_id);
        save_friends(&self.friends);
        save_encrypted_watch_history_at(&watch_history_path(), &self.identity, &self.watch_history);
        self.send(JamCmd::SyncFriends(self.friends.clone()));
    }

    pub fn history_for_friend(&self, friend_id: &str) -> Vec<FriendWatchHistoryEntry> {
        let mut items: Vec<_> = self
            .watch_history
            .iter()
            .filter(|h| h.friend_id == friend_id)
            .cloned()
            .collect();
        items.sort_by_key(|a| std::cmp::Reverse(a.watched_at_ms));
        items.truncate(20);
        items
    }

    pub fn record_watched_with_friend(
        &mut self,
        friend_id: &str,
        video_title: &str,
        video_path: &str,
        duration_ms: i64,
        watched_at_ms: i64,
    ) {
        let clean_title = video_title.trim();
        if clean_title.is_empty() {
            return;
        }
        let entry_id = format!("{friend_id}:{}", clean_title.to_ascii_lowercase());
        if let Some(existing) = self
            .watch_history
            .iter_mut()
            .find(|h| h.entry_id == entry_id)
        {
            if (watched_at_ms - existing.watched_at_ms).abs() < 10_000
                && existing.video_path == video_path
            {
                return;
            }
            existing.video_title = clean_title.to_string();
            if !video_path.is_empty() {
                existing.video_path = video_path.to_string();
            }
            existing.duration_ms = duration_ms.max(0);
            existing.watched_at_ms = watched_at_ms;
        } else {
            self.watch_history.push(FriendWatchHistoryEntry {
                entry_id,
                friend_id: friend_id.to_string(),
                video_title: clean_title.to_string(),
                video_path: video_path.to_string(),
                duration_ms: duration_ms.max(0),
                watched_at_ms,
            });
        }
        self.watch_history
            .sort_by_key(|a| std::cmp::Reverse(a.watched_at_ms));
        if self.watch_history.len() > 200 {
            self.watch_history.truncate(200);
        }
        save_encrypted_watch_history_at(&watch_history_path(), &self.identity, &self.watch_history);
    }

    fn record_watched_snapshot(&mut self, snap: &JamUiSnapshot) {
        let now_ms = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|d| d.as_millis() as i64)
            .unwrap_or(0);
        let path_str = snap.local_video_path.as_deref().unwrap_or("");
        let matching_fids: Vec<String> = snap
            .participants
            .iter()
            .filter(|p| p.id != snap.local_uid && !p.ed_pub_hex.is_empty())
            .filter_map(|p| {
                self.friends
                    .iter()
                    .find(|f| f.ed_pub_hex.eq_ignore_ascii_case(&p.ed_pub_hex))
                    .map(|f| f.friend_id.clone())
            })
            .collect();
        for fid in matching_fids {
            self.record_watched_with_friend(
                &fid,
                &snap.video_title,
                path_str,
                snap.room_duration_ms,
                now_ms,
            );
        }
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

#[derive(Default)]
struct HostBlockCache {
    path: Option<PathBuf>,
    file: Option<File>,
    total_len: u64,
    block_offset: u64,
    block_data: Vec<u8>,
}

impl HostBlockCache {
    fn reset(&mut self) {
        self.path = None;
        self.file = None;
        self.total_len = 0;
        self.block_offset = 0;
        self.block_data.clear();
    }

    fn read_chunk(
        &mut self,
        path: &Path,
        offset_bytes: u64,
        req_len: usize,
    ) -> Option<(Vec<u8>, bool)> {
        let need_open = self.path.as_deref() != Some(path) || self.file.is_none();
        if need_open {
            self.reset();
            let f = File::open(path).ok()?;
            let total_len = f.metadata().map(|m| m.len()).unwrap_or(0);
            self.path = Some(path.to_path_buf());
            self.file = Some(f);
            self.total_len = total_len;
        }
        let total_len = self.total_len;
        if offset_bytes >= total_len || req_len == 0 {
            return None;
        }
        let expected = req_len.min((total_len - offset_bytes) as usize);
        if expected == 0 {
            return None;
        }
        if !self.block_data.is_empty()
            && offset_bytes >= self.block_offset
            && offset_bytes + (expected as u64)
                <= self.block_offset + (self.block_data.len() as u64)
        {
            let rel = (offset_bytes - self.block_offset) as usize;
            let data = self.block_data[rel..rel + expected].to_vec();
            let eof = offset_bytes + (data.len() as u64) >= total_len;
            return Some((data, eof));
        }

        let file = self.file.as_mut()?;
        if file.seek(SeekFrom::Start(offset_bytes)).is_err() {
            self.reset();
            return None;
        }
        let block_len = HOST_READAHEAD_BLOCK_BYTES
            .max(expected)
            .min((total_len - offset_bytes) as usize);
        let mut buf = vec![0u8; block_len];
        let mut filled = 0usize;
        while filled < block_len {
            match file.read(&mut buf[filled..]) {
                Ok(0) => break,
                Ok(n) => filled += n,
                Err(_) => break,
            }
        }
        buf.truncate(filled);
        if buf.is_empty() {
            return None;
        }
        self.block_offset = offset_bytes;
        self.block_data = buf;
        let out_len = expected.min(self.block_data.len());
        let data = self.block_data[..out_len].to_vec();
        let eof = offset_bytes + (data.len() as u64) >= total_len;
        Some((data, eof))
    }
}

struct HostReadReq {
    peer_id: String,
    path: PathBuf,
    stream_id: String,
    offset_bytes: u64,
    req_len: usize,
}

struct HostReadRes {
    peer_id: String,
    stream_id: String,
    offset_bytes: i64,
    data: Vec<u8>,
    eof: bool,
}

fn spawn_host_stream_reader() -> (Sender<HostReadReq>, Receiver<HostReadRes>) {
    let (req_tx, req_rx) = mpsc::channel::<HostReadReq>();
    let (res_tx, res_rx) = mpsc::channel::<HostReadRes>();
    thread::Builder::new()
        .name("gx-jam-host-reader".into())
        .spawn(move || {
            let mut cache = HostBlockCache::default();
            let mut peer_queues: HashMap<String, VecDeque<HostReadReq>> = HashMap::new();
            let mut peer_order: VecDeque<String> = VecDeque::new();
            loop {
                if peer_order.is_empty() {
                    let Ok(first) = req_rx.recv() else {
                        break;
                    };
                    let pid = first.peer_id.clone();
                    peer_order.push_back(pid.clone());
                    peer_queues.entry(pid).or_default().push_back(first);
                }
                while let Ok(more) = req_rx.try_recv() {
                    let pid = more.peer_id.clone();
                    let q = peer_queues.entry(pid.clone()).or_insert_with(|| {
                        peer_order.push_back(pid);
                        VecDeque::new()
                    });
                    if !q.iter().any(|r| {
                        r.offset_bytes == more.offset_bytes && r.stream_id == more.stream_id
                    }) {
                        q.push_back(more);
                    }
                }
                let Some(next_pid) = peer_order.pop_front() else {
                    continue;
                };
                let Some(q) = peer_queues.get_mut(&next_pid) else {
                    continue;
                };
                let Some(req) = q.pop_front() else {
                    peer_queues.remove(&next_pid);
                    continue;
                };
                if !q.is_empty() {
                    peer_order.push_back(next_pid);
                } else {
                    peer_queues.remove(&next_pid);
                }
                if let Some((data, eof)) =
                    cache.read_chunk(&req.path, req.offset_bytes, req.req_len)
                {
                    if res_tx
                        .send(HostReadRes {
                            peer_id: req.peer_id,
                            stream_id: req.stream_id,
                            offset_bytes: req.offset_bytes as i64,
                            data,
                            eof,
                        })
                        .is_err()
                    {
                        break;
                    }
                }
            }
        })
        .ok();
    (req_tx, res_rx)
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
    stream_store: Option<Arc<DesktopStreamStore>>,
    stream_server: Option<LocalLoopbackStreamServer>,
    stream_req_tx: Sender<(String, u64, usize)>,
    stream_req_rx: Receiver<(String, u64, usize)>,
    stream_written_bytes: u64,
    stream_ready_emitted: bool,
    auto_stream_started: bool,
    host_stream_cache: HostBlockCache,
    host_read_tx: Option<Sender<HostReadReq>>,
    host_read_rx: Option<Receiver<HostReadRes>>,
    allow_viewer_video_change: bool,
    active_source_peer_id: String,
    active_stream_id: String,
    stream_gen: u32,
    local_stream_meta: Option<StreamMetaPayload>,
    proxied_stream_waiters: HashMap<i64, HashSet<String>>,
    cmd_tx: Option<Sender<JamCmd>>,
    external_link_url: Option<String>,
    external_link_platform: Option<String>,
    resolving_link: bool,
    link_user_agent: String,

    ws: Option<tungstenite::WebSocket<tungstenite::stream::MaybeTlsStream<std::net::TcpStream>>>,
    ws_ref: u64,
    last_ws_hb: Instant,
    joined_topics: Vec<String>,
    confirmed_topics: HashSet<String>,
    pending_sig_by_topic: HashMap<String, Vec<SignalingPacket>>,

    direct_transport: Option<Arc<DesktopDirectTransport>>,
    direct_rx: Option<Receiver<DirectTransportMsg>>,
    direct_labels: HashMap<String, String>,
    direct_grace_deadline: Option<Instant>,
    webrtc_transport: Option<DesktopWebRtcTransport>,
    ice_servers: Vec<TurnIceServerSpec>,
    ws_disconnected_since: Option<Instant>,
    ws_last_reconnect_try: Option<Instant>,
    status_banner: Option<String>,
    host_disconnected_at: Option<Instant>,
    stall_history: HashMap<String, VecDeque<Instant>>,
    bytes_in: u64,
    bytes_out: u64,
    last_corrections: VecDeque<CorrectionEntry>,
    local_resume_token_hex: String,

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
    host_pos_updated_at: Option<Instant>,
    host_rate: f32,
    state_seq: i64,
    out_seq: i64,
    last_heartbeat: Instant,
    last_ping_tick: Instant,
    scheduled_play_at: Option<Instant>,
    scheduled_play_pos: i64,
    follower_scheduled_play_at: Option<Instant>,
    ready_check: Option<ReadyCheckPayload>,
    countdown_start_host_ms: Option<i64>,
    last_countdown_sec: Option<i32>,
    last_ready_check_key: Option<i32>,
    follower_pos_ms: i64,
    follower_drift_ms: i64,
    last_applied_playing: Option<bool>,
    last_applied_rate: Option<f32>,
    local_buffering: bool,
    buffering_peers: HashMap<String, Instant>,
    buffer_toggle_times: VecDeque<Instant>,
    paused_by_buffering: bool,
    resume_after_buffer: bool,
    pause_on_buffer: bool,
    host_override_until: Option<Instant>,
    last_seek_at: Option<Instant>,
    last_seek_target_ms: i64,
    last_snapshot_at: Instant,
    virtual_video_title: String,
    seen_chats: HashSet<String>,
    seen_reactions: HashSet<i64>,
    pinned_reactions: Vec<JamPinnedReactionItem>,
    replay_counter: i64,
    queue_items: Vec<SharedQueueItem>,
    queue_seq: i64,
    queue_add_seq: i64,
    queue_allow_members: bool,
    queue_local_paths: HashMap<String, PathBuf>,
    draw_strokes: Vec<DrawStrokePayload>,
    voice_open_mic: bool,
    local_voice_speaking: bool,
    speaking_peer_ids: HashSet<String>,
    muted_voice_peer_ids: HashSet<String>,
    streaming_guests: HashSet<String>,
    seen_invite_nonces: HashMap<String, i64>,
    presence_enabled: bool,
    last_presence_heartbeat: Option<Instant>,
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
        let parsed: AuthSignupResponse = resp
            .into_json()
            .map_err(|e| format!("Auth JSON error: {e}"))?;
        self.access_token = parsed.access_token;
        self.local_uid = parsed.user.id;
        self.register_mailbox();
        Ok(())
    }

    fn register_mailbox(&self) {
        if self.access_token.is_empty() || self.local_uid.is_empty() {
            return;
        }
        let Ok(kp) = self.identity.to_keypair() else {
            return;
        };
        let mailbox_id = self.identity.mailbox_id();
        let ts = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|d| d.as_millis() as i64)
            .unwrap_or(0);
        let msg = format!("gx-jam-mailbox-v1|{mailbox_id}|{}||{ts}", self.local_uid);
        let Ok(sig) = sign_ed25519(kp.ed_priv, msg.into_bytes()) else {
            return;
        };
        let body = serde_json::json!({
            "mailboxId": mailbox_id,
            "edPubHex": self.identity.ed_pub_hex,
            "fcmToken": "",
            "signatureHex": hex_encode(&sig),
            "timestampMs": ts,
        });
        let _ = self.invoke_fn_raw("register-mailbox", body);
    }

    fn invoke_fn_raw(
        &self,
        fn_name: &str,
        body: serde_json::Value,
    ) -> Result<serde_json::Value, String> {
        let url = format!(
            "{}/functions/v1/{fn_name}",
            self.base_url.trim_end_matches('/')
        );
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
        resp.into_json()
            .map_err(|e| format!("Invalid JSON response: {e}"))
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
        let ws_url = format!(
            "wss://{host}/realtime/v1/websocket?apikey={}&vsn=1.0.0",
            self.anon_key
        );
        let (mut socket, _) =
            tungstenite::connect(&ws_url).map_err(|e| format!("Realtime connect failed: {e}"))?;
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
        if !self.joined_topics.contains(&topic) {
            self.joined_topics.push(topic);
        }
        Ok(())
    }

    fn broadcast_sig(&mut self, nameplate: &str, pkt: &SignalingPacket) {
        let topic = format!("realtime:jam:{nameplate}");
        if !self.confirmed_topics.contains(&topic)
            && matches!(pkt.kind.as_str(), "PAKE_HELLO" | "NOISE_KK_1")
        {
            self.pending_sig_by_topic
                .entry(topic)
                .or_default()
                .push(pkt.clone());
            return;
        }
        self.broadcast_sig_raw(&topic, pkt);
    }

    fn broadcast_sig_raw(&mut self, topic: &str, pkt: &SignalingPacket) {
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

    fn ensure_direct_transport(&mut self) {
        self.ensure_webrtc_transport();
        if !is_direct_transport_allowed(self.relay_only)
            || self.local_uid.is_empty()
            || self.direct_transport.is_some()
        {
            return;
        }
        let (tx, rx) = mpsc::channel();
        let dt = Arc::new(DesktopDirectTransport::start(
            self.local_uid.clone(),
            self.relay_only,
            tx,
        ));
        self.direct_transport = Some(dt);
        self.direct_rx = Some(rx);
    }

    fn fetch_turn_servers(&mut self) {
        if !self.ice_servers.is_empty() || self.base_url.is_empty() || self.access_token.is_empty()
        {
            return;
        }
        let Ok(resp) = self.invoke_fn_raw("turn-credentials", serde_json::json!({})) else {
            return;
        };
        let mut parsed = Vec::new();
        if let Some(arr) = resp.get("iceServers").and_then(|v| v.as_array()) {
            for item in arr {
                let mut urls = Vec::new();
                if let Some(u) = item.get("urls").and_then(|v| v.as_str()) {
                    urls.push(u.to_string());
                } else if let Some(list) = item.get("urls").and_then(|v| v.as_array()) {
                    for u in list {
                        if let Some(s) = u.as_str() {
                            urls.push(s.to_string());
                        }
                    }
                }
                if !urls.is_empty() {
                    parsed.push(TurnIceServerSpec {
                        urls,
                        username: item
                            .get("username")
                            .and_then(|v| v.as_str())
                            .map(|s| s.to_string()),
                        credential: item
                            .get("credential")
                            .and_then(|v| v.as_str())
                            .map(|s| s.to_string()),
                    });
                }
            }
        }
        self.ice_servers = parsed;
    }

    fn ensure_webrtc_transport(&mut self) {
        if self.local_uid.is_empty() || self.webrtc_transport.is_some() {
            return;
        }
        self.fetch_turn_servers();
        if let Some(mut wrtc) = DesktopWebRtcTransport::new(self.relay_only) {
            wrtc.set_ice_servers(self.ice_servers.clone());
            self.webrtc_transport = Some(wrtc);
        }
    }

    fn register_webrtc_peer(&mut self, peer_id: &str, crypto: Arc<JamSessionCrypto>) {
        self.ensure_webrtc_transport();
        if let Some(wrtc) = &mut self.webrtc_transport {
            // Guest initiates WebRTC offer; host answers (matches Android WebRtcTransport).
            wrtc.add_peer(peer_id, !self.is_host, crypto);
        }
    }

    fn push_correction(&mut self, kind: &str, drift_ms: i64, detail: String) {
        if self.last_corrections.len() >= MAX_DIAGNOSTIC_CORRECTIONS {
            self.last_corrections.pop_front();
        }
        self.last_corrections.push_back(CorrectionEntry {
            at_ms: self.now_ms(),
            kind: kind.to_string(),
            drift_ms,
            detail,
        });
    }

    fn current_connection_kind(&self) -> JamConnectionKind {
        let target = if self.is_host {
            self.participants
                .iter()
                .find(|p| p.id != self.local_uid)
                .map(|p| p.id.as_str())
                .unwrap_or("")
        } else {
            self.host_uid.as_str()
        };
        if let Some(lbl) = self.direct_labels.get(target) {
            if lbl.contains("TCP") {
                return JamConnectionKind::DirectTcp;
            }
            if lbl.contains("UDP") {
                return JamConnectionKind::DirectUdp;
            }
            if lbl.contains("TURN") {
                return JamConnectionKind::WebRtcTurn;
            }
            if lbl.contains("WebRTC") {
                return JamConnectionKind::WebRtcP2p;
            }
        }
        if let Some(k) = self
            .webrtc_transport
            .as_ref()
            .and_then(|w| w.peer_kind(target))
        {
            return k;
        }
        JamConnectionKind::AeadRelay
    }

    fn handle_host_handoff(&mut self, old_host_uid: &str, tx: &Sender<JamEvent>) {
        if let Some(dt) = &self.direct_transport {
            dt.remove_peer(old_host_uid);
        }
        if let Some(wrtc) = &mut self.webrtc_transport {
            wrtc.remove_peer(old_host_uid);
        }
        self.direct_labels.remove(old_host_uid);
        self.peer_cryptos.remove(old_host_uid);
        self.participants.retain(|p| p.id != old_host_uid);
        self.buffering_peers.remove(old_host_uid);
        self.host_disconnected_at = None;

        // Longest-connected guest with a local matched copy (Mode A) becomes host.
        let promoted_id = self
            .participants
            .iter()
            .find(|p| p.file_matched && p.id != old_host_uid)
            .map(|p| p.id.clone());

        if let Some(new_host) = promoted_id {
            self.host_uid = new_host.clone();
            for p in &mut self.participants {
                p.is_host = p.id == new_host;
            }
            if new_host == self.local_uid {
                self.is_host = true;
                self.active_source_peer_id = new_host;
                self.host_pos_ms = self.follower_pos_ms.max(0);
                self.host_pos_updated_at = Some(Instant::now());
                self.host_playing = self.last_applied_playing.unwrap_or(false);
                self.phase = JamPhaseView::InSession;
                self.status_banner = None;
                self.broadcast_host_state(None, self.host_pos_ms, self.host_playing);
                let _ = tx.send(JamEvent::Toast("You are now the host.".into()));
            } else {
                self.is_host = false;
                if self.local_fp.is_some() {
                    self.status_banner = None;
                    self.phase = JamPhaseView::InSession;
                } else {
                    self.status_banner = Some(HOST_LEFT_WAITING_MSG.into());
                    self.emit_apply_playing(tx, false);
                    let _ = tx.send(JamEvent::Toast(HOST_LEFT_WAITING_MSG.into()));
                }
                self.clock_sync.reset_burst_keep_synced();
            }
        } else {
            self.status_banner = Some(HOST_LEFT_WAITING_MSG.into());
            self.emit_apply_playing(tx, false);
            let _ = tx.send(JamEvent::Toast(HOST_LEFT_WAITING_MSG.into()));
        }
        self.refresh_safety_words();
        self.emit_snapshot(tx);
    }

    pub(crate) fn has_direct_connection_to(&self, peer_id: &str) -> bool {
        if peer_id.is_empty() {
            return false;
        }
        if is_direct_transport_allowed(self.relay_only)
            && (self.direct_labels.contains_key(peer_id)
                || self
                    .direct_transport
                    .as_ref()
                    .is_some_and(|dt| dt.is_direct_connected(peer_id)))
        {
            return true;
        }
        self.webrtc_transport
            .as_ref()
            .is_some_and(|w| w.is_open(peer_id))
    }

    fn mode_b_target_peer(&self) -> String {
        if self.is_host
            && !self.active_source_peer_id.is_empty()
            && self.active_source_peer_id != self.local_uid
        {
            self.active_source_peer_id.clone()
        } else {
            self.host_uid.clone()
        }
    }

    pub(crate) fn is_host_path_aead_relay_only(&self) -> bool {
        if self.is_host || !self.active {
            return false;
        }
        let target = self.mode_b_target_peer();
        if self.has_direct_connection_to(&target) {
            return false;
        }
        if self.relay_only {
            return true;
        }
        self.direct_grace_deadline
            .is_some_and(|deadline| Instant::now() >= deadline)
    }

    fn current_stream_blocked_reason(&self) -> Option<String> {
        let has_stream = self
            .remote_stream_meta
            .as_ref()
            .is_some_and(|m| !m.stream_id.trim().is_empty() && !m.stream_limit_reached);
        if has_stream && self.is_host_path_aead_relay_only() {
            Some(AEAD_RELAY_STREAM_BLOCKED_MSG.to_string())
        } else {
            None
        }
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
                Err(tungstenite::Error::Io(ref e))
                    if e.kind() == std::io::ErrorKind::WouldBlock && retries < 20 =>
                {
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
        if let Some(srv) = self.stream_server.take() {
            srv.shutdown();
        }
        if let Some(store) = self.stream_store.take() {
            store.close();
        }
        self.host_stream_cache.reset();
        self.allow_viewer_video_change = false;
        self.active_source_peer_id.clear();
        self.active_stream_id.clear();
        self.local_stream_meta = None;
        self.proxied_stream_waiters.clear();
        self.streaming_guests.clear();
        self.draw_strokes.clear();
        self.voice_open_mic = false;
        self.local_voice_speaking = false;
        self.speaking_peer_ids.clear();
        self.muted_voice_peer_ids.clear();
        self.stream_written_bytes = 0;
        self.stream_ready_emitted = false;
        self.auto_stream_started = false;
        self.confirmed_topics.clear();
        self.pending_sig_by_topic.clear();
        if let Some(dt) = self.direct_transport.take() {
            dt.shutdown();
        }
        self.direct_rx = None;
        self.direct_labels.clear();
        self.direct_grace_deadline = None;
        self.webrtc_transport = None;
        self.ws_disconnected_since = None;
        self.ws_last_reconnect_try = None;
        self.status_banner = None;
        self.host_disconnected_at = None;
        self.stall_history.clear();
        self.bytes_in = 0;
        self.bytes_out = 0;
        self.last_corrections.clear();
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
        self.ready_check = None;
        self.countdown_start_host_ms = None;
        self.last_countdown_sec = None;
        self.last_ready_check_key = None;
        self.last_applied_playing = None;
        self.last_applied_rate = None;
        self.local_buffering = false;
        self.buffering_peers.clear();
        self.buffer_toggle_times.clear();
        self.paused_by_buffering = false;
        self.resume_after_buffer = false;
        self.pause_on_buffer = true;
        self.host_override_until = None;
        self.host_pos_updated_at = None;
        self.last_seek_at = None;
        self.last_seek_target_ms = 0;
        self.virtual_video_title.clear();
        self.external_link_url = None;
        self.external_link_platform = None;
        self.resolving_link = false;
        self.seen_chats.clear();
        self.seen_reactions.clear();
        self.pinned_reactions.clear();
        self.replay_counter = 0;
        self.queue_items.clear();
        self.queue_seq = 0;
        self.queue_add_seq = 0;
        self.queue_allow_members = false;
        self.queue_local_paths.clear();
    }

    fn current_video_title(&self) -> String {
        if let Some(meta) = &self.remote_stream_meta {
            if !meta.title_hint.trim().is_empty() {
                return meta.title_hint.clone();
            }
        }
        if let Some(meta) = &self.local_stream_meta {
            if !meta.title_hint.trim().is_empty() {
                return meta.title_hint.clone();
            }
        }
        if let Some(p) = &self.local_video_path {
            if let Some(name) = p.file_stem().or_else(|| p.file_name()) {
                let s = name.to_string_lossy().to_string();
                if !s.trim().is_empty() {
                    return s;
                }
            }
        }
        self.virtual_video_title.clone()
    }

    fn live_host_pos_ms(&self) -> i64 {
        if !self.host_playing || self.paused_by_buffering || self.scheduled_play_at.is_some() {
            return self.host_pos_ms.max(0);
        }
        let elapsed_ms = self
            .host_pos_updated_at
            .map(|t| t.elapsed().as_millis().min(3000) as f64)
            .unwrap_or(0.0);
        (self.host_pos_ms.max(0) + (elapsed_ms * (self.host_rate as f64)).round() as i64).max(0)
    }

    fn live_room_pos_ms(&self) -> i64 {
        if self.is_host {
            if self.scheduled_play_at.is_some() {
                self.scheduled_play_pos.max(0)
            } else {
                self.live_host_pos_ms()
            }
        } else if let Some(state) = &self.last_known_host_state {
            if self.clock_sync.is_synced {
                DriftController::expected_position_ms(
                    state,
                    self.clock_sync.local_to_host_ms(self.now_ms()),
                )
                .max(0)
            } else {
                state.position_ms.max(0)
            }
        } else {
            self.follower_pos_ms.max(0)
        }
    }

    fn emit_apply_seek(&mut self, tx: &Sender<JamEvent>, target_ms: i64, force: bool) {
        let clamped = target_ms.max(0);
        if !force {
            if let Some(last) = self.last_seek_at {
                let elapsed = last.elapsed();
                if elapsed < Duration::from_millis(2600)
                    && (clamped - self.last_seek_target_ms).abs() < 1400
                {
                    return;
                }
                if elapsed < Duration::from_millis(2400) {
                    return;
                }
            }
        }
        self.last_seek_at = Some(Instant::now());
        self.last_seek_target_ms = clamped;
        self.follower_pos_ms = clamped;
        self.push_correction(
            "HardSeek",
            self.follower_drift_ms,
            format!("-> {clamped} ms"),
        );
        let _ = tx.send(JamEvent::ApplySeek(clamped));
    }

    fn current_video_duck_factor(&self) -> f32 {
        let anyone_unmuted_speaking = self
            .speaking_peer_ids
            .iter()
            .any(|id| !self.muted_voice_peer_ids.contains(id));
        if anyone_unmuted_speaking {
            VOICE_DUCK_FACTOR
        } else {
            1.0
        }
    }

    fn set_voice_talking(&mut self, speaking: bool, tx: &Sender<JamEvent>) {
        self.local_voice_speaking = speaking;
        if speaking {
            self.speaking_peer_ids.insert(self.local_uid.clone());
        } else {
            self.speaking_peer_ids.remove(&self.local_uid);
        }
        if let Some(wrtc) = &mut self.webrtc_transport {
            wrtc.set_voice_transmitting(speaking);
        }
        if let Ok(payload) = encode_cbor(&VoiceStatePayload {
            participant_id: self.local_uid.clone(),
            speaking,
            open_mic: self.voice_open_mic,
        }) {
            let f = self.make_frame(JamFrameType::VOICE_STATE, payload);
            self.broadcast_encrypted(&f);
        }
        self.emit_snapshot(tx);
    }

    fn emit_snapshot(&self, tx: &Sender<JamEvent>) {
        let formatted = if !self.nameplate.is_empty() && self.secret.len() == 8 {
            format!(
                "{} · {} · {}",
                self.nameplate,
                &self.secret[..4],
                &self.secret[4..8]
            )
        } else {
            self.nameplate.clone()
        };
        let deep_link = if !self.nameplate.is_empty() && self.secret.len() == 8 {
            format!(
                "gxplayer://jam#{}-{}-{}",
                self.nameplate,
                &self.secret[..4],
                &self.secret[4..8]
            )
        } else {
            String::new()
        };
        let conn_label = if let Some(lbl) = self.direct_labels.values().next() {
            lbl.clone()
        } else if self.relay_only {
            "E2EE XChaCha20-Poly1305 · Relay Only".into()
        } else {
            "E2EE XChaCha20-Poly1305 · Realtime Relay".into()
        };
        let buffered = self
            .stream_store
            .as_ref()
            .map(|s| s.buffered_bytes())
            .unwrap_or(self.stream_written_bytes);
        let room_playing = if self.is_host {
            self.host_playing && !self.paused_by_buffering
        } else {
            self.last_known_host_state
                .as_ref()
                .is_some_and(|s| s.playing && s.waiting_for_name.is_none())
        };
        let room_rate = if self.is_host {
            self.host_rate
        } else {
            self.last_known_host_state.as_ref().map_or(1.0, |s| s.rate)
        };
        let room_duration_ms = self
            .local_fp
            .as_ref()
            .map(|f| f.duration_ms)
            .filter(|&d| d > 0)
            .or_else(|| {
                self.remote_stream_meta
                    .as_ref()
                    .map(|m| m.duration_ms)
                    .filter(|&d| d > 0)
            })
            .or_else(|| {
                self.remote_host_fp
                    .as_ref()
                    .map(|f| f.duration_ms)
                    .filter(|&d| d > 0)
            })
            .unwrap_or(0);
        let ready_check = self.ready_check.as_ref().filter(|rc| rc.active).map(|rc| {
            let host_now = if self.is_host {
                self.now_ms()
            } else if self.clock_sync.is_synced {
                self.clock_sync.local_to_host_ms(self.now_ms())
            } else {
                self.now_ms()
            };
            let rem_ms = (rc.deadline_host_ms - host_now).max(0);
            JamReadyCheckView {
                check_id: rc.check_id.clone(),
                local_ready: rc.ready_peer_ids.contains(&self.local_uid),
                ready_count: rc.ready_peer_ids.len(),
                total_count: self.participants.len().max(rc.ready_peer_ids.len()),
                ready_peer_ids: rc.ready_peer_ids.clone(),
                remaining_wait_sec: ((rem_ms + 999) / 1000) as i32,
                can_force_start: self.is_host && host_now >= rc.deadline_host_ms,
            }
        });
        let countdown_sec = self.current_countdown_sec();
        let _ = tx.send(JamEvent::Snapshot(JamUiSnapshot {
            active: self.active,
            is_host: self.is_host,
            phase: self.phase.clone(),
            nameplate: self.nameplate.clone(),
            formatted_code: formatted,
            deep_link,
            expires_at: self.expires_at,
            safety_words: self.safety_words.clone(),
            connection_label: conn_label,
            control_mode: self.control_mode,
            waiting_for: self.waiting_for.clone(),
            status_banner: self.status_banner.clone(),
            path_type: format!("{:?}", self.current_connection_kind()),
            clock_offset_ms: if self.is_host || !self.clock_sync.is_synced {
                0
            } else {
                self.clock_sync.offset_ms
            },
            bytes_in: self.bytes_in,
            bytes_out: self.bytes_out,
            last_corrections: self.last_corrections.iter().cloned().collect(),
            drift_ms: if self.is_host {
                0
            } else {
                self.follower_drift_ms
            },
            rtt_ms: if self.is_host || self.clock_sync.best_rtt_ms == i64::MAX {
                0
            } else {
                self.clock_sync.best_rtt_ms
            },
            participants: self.participants.clone(),
            remote_stream_meta: self.remote_stream_meta.clone(),
            stream_progress_bytes: buffered,
            stream_blocked_reason: self.current_stream_blocked_reason(),
            can_control_playback: self.can_local_control(),
            can_change_video: self.is_local_authorized_video_change(),
            allow_viewer_video_change: self.allow_viewer_video_change,
            active_source_peer_id: self.active_source_peer_id.clone(),
            room_playing,
            room_pos_ms: self.live_room_pos_ms(),
            room_duration_ms,
            room_rate,
            clock_synced: self.is_host || self.clock_sync.is_synced,
            pause_on_buffer: self.pause_on_buffer,
            video_title: self.current_video_title(),
            ready_check,
            countdown_sec,
            pinned_reactions: self.pinned_reactions.clone(),
            queue: self.queue_items.clone(),
            local_can_add_queue: self.can_peer_add_queue(&self.local_uid),
            queue_allow_members: self.queue_allow_members,
            draw_strokes: self.draw_strokes.clone(),
            voice_open_mic: self.voice_open_mic,
            local_voice_speaking: self.local_voice_speaking,
            speaking_peer_ids: {
                let mut v: Vec<String> = self.speaking_peer_ids.iter().cloned().collect();
                v.sort();
                v
            },
            muted_voice_peer_ids: {
                let mut v: Vec<String> = self.muted_voice_peer_ids.iter().cloned().collect();
                v.sort();
                v
            },
            video_duck_factor: self.current_video_duck_factor(),
            local_uid: self.local_uid.clone(),
            local_video_path: self
                .local_video_path
                .as_ref()
                .map(|p| p.to_string_lossy().to_string()),
            active_link_url: self.external_link_url.clone(),
            active_link_platform: self.external_link_platform.clone(),
            resolving_link: self.resolving_link,
        }));
    }

    fn current_countdown_sec(&self) -> Option<i32> {
        let sched = self.countdown_start_host_ms?;
        let host_now = if self.is_host {
            self.now_ms()
        } else if self.clock_sync.is_synced {
            self.clock_sync.local_to_host_ms(self.now_ms())
        } else {
            return None;
        };
        let rem_ms = sched - host_now;
        if rem_ms <= 0 {
            None
        } else {
            Some(((rem_ms + 999) / 1000).clamp(1, 3) as i32)
        }
    }

    fn all_ready_for_check(&self, rc: &ReadyCheckPayload) -> bool {
        self.participants
            .iter()
            .all(|p| rc.ready_peer_ids.contains(&p.id))
    }

    fn start_ready_check_host(&mut self, pos_ms: i64) {
        if !self.is_host {
            return;
        }
        let now_ms = self.now_ms();
        let rc = ReadyCheckPayload {
            check_id: format!("rc-{now_ms}-{}", self.state_seq + 1),
            initiated_by: self.local_uid.clone(),
            active: true,
            deadline_host_ms: now_ms + READY_CHECK_TIMEOUT_MS,
            ready_peer_ids: vec![self.local_uid.clone()],
            countdown_start_host_ms: None,
        };
        self.scheduled_play_pos = pos_ms.max(0);
        self.ready_check = Some(rc.clone());
        self.countdown_start_host_ms = None;
        self.last_countdown_sec = None;
        self.last_ready_check_key = None;
        if let Ok(payload) = encode_cbor(&rc) {
            let f = self.make_frame(JamFrameType::READY_CHECK, payload);
            self.broadcast_encrypted(&f);
        }
        if self.participants.len() <= 1 || self.all_ready_for_check(&rc) {
            self.begin_ready_countdown_host();
        }
    }

    fn begin_ready_countdown_host(&mut self) {
        let prev = self.ready_check.take();
        let now_ms = self.now_ms();
        let sched_ms = now_ms + READY_CHECK_COUNTDOWN_MS;
        let pos = self.scheduled_play_pos.max(self.host_pos_ms).max(0);
        self.countdown_start_host_ms = Some(sched_ms);
        self.scheduled_play_at =
            Some(Instant::now() + Duration::from_millis(READY_CHECK_COUNTDOWN_MS as u64));
        self.scheduled_play_pos = pos;
        self.host_playing = true;
        if !self.draw_strokes.is_empty() {
            self.draw_strokes.clear();
            let clr = self.make_frame(JamFrameType::DRAW_CLEAR, Vec::new());
            self.broadcast_encrypted(&clr);
        }
        self.host_pos_ms = pos;
        self.host_pos_updated_at = Some(Instant::now());
        self.paused_by_buffering = false;
        self.resume_after_buffer = false;
        self.waiting_for = None;
        self.host_override_until =
            Some(Instant::now() + Duration::from_millis((READY_CHECK_COUNTDOWN_MS + 600) as u64));

        let done_rc = ReadyCheckPayload {
            check_id: prev.map_or_else(|| format!("rc-{now_ms}"), |p| p.check_id),
            initiated_by: self.local_uid.clone(),
            active: false,
            deadline_host_ms: now_ms,
            ready_peer_ids: self.participants.iter().map(|p| p.id.clone()).collect(),
            countdown_start_host_ms: Some(sched_ms),
        };
        if let Ok(payload) = encode_cbor(&done_rc) {
            let f = self.make_frame(JamFrameType::READY_CHECK, payload);
            self.broadcast_encrypted(&f);
        }
        self.broadcast_host_state(Some(sched_ms), pos, true);
    }

    fn can_peer_control(&self, peer_id: &str) -> bool {
        if self.is_host && peer_id == self.local_uid {
            return true;
        }
        if self
            .participants
            .iter()
            .any(|p| p.id == peer_id && p.is_host)
        {
            return true;
        }
        self.control_mode == JamControlMode::EVERYONE
            || self
                .participants
                .iter()
                .any(|p| p.id == peer_id && p.can_control)
    }

    fn can_local_control(&self) -> bool {
        self.can_peer_control(&self.local_uid)
    }

    fn is_peer_authorized_video_change(&self, peer_id: &str) -> bool {
        if (self.is_host && peer_id == self.local_uid)
            || self
                .participants
                .iter()
                .any(|p| p.id == peer_id && p.is_host)
        {
            return true;
        }
        self.allow_viewer_video_change && self.can_peer_control(peer_id)
    }

    fn is_local_authorized_video_change(&self) -> bool {
        self.is_host || (self.allow_viewer_video_change && self.can_local_control())
    }

    fn can_peer_add_queue(&self, peer_id: &str) -> bool {
        if (self.is_host && peer_id == self.local_uid)
            || self
                .participants
                .iter()
                .any(|p| p.id == peer_id && p.is_host)
        {
            return true;
        }
        self.queue_allow_members
            || self
                .participants
                .iter()
                .any(|p| p.id == peer_id && p.can_control)
    }

    fn sort_queue_items(&mut self) {
        self.queue_items.sort_by(|a, b| {
            b.voter_ids
                .len()
                .cmp(&a.voter_ids.len())
                .then_with(|| a.added_seq.cmp(&b.added_seq))
        });
    }

    fn broadcast_queue_state(&mut self) {
        if let Ok(p) = encode_cbor(&QueueStatePayload {
            queue_seq: self.queue_seq,
            items: self.queue_items.clone(),
            can_members_add: self.queue_allow_members,
            external_url: String::new(),
        }) {
            let f = self.make_frame(JamFrameType::QUEUE_STATE, p);
            self.broadcast_encrypted(&f);
        }
    }

    fn apply_host_queue_op(
        &mut self,
        actor_id: &str,
        actor_name: &str,
        op: QueueOpPayload,
        tx: &Sender<JamEvent>,
    ) {
        if !self.is_host {
            return;
        }
        match op.op {
            JamQueueOpKind::ADD => {
                if !self.can_peer_add_queue(actor_id) {
                    return;
                }
                let title: String = op.title.trim().chars().take(120).collect();
                if title.is_empty() {
                    return;
                }
                self.queue_add_seq += 1;
                let seq = self.queue_add_seq;
                let id = if op.item_id.trim().is_empty() {
                    format!("q-{}-{seq}", self.now_ms())
                } else {
                    op.item_id
                };
                if let Some(existing) = self.queue_items.iter_mut().find(|i| i.item_id == id) {
                    if !existing.voter_ids.iter().any(|v| v == actor_id) {
                        existing.voter_ids.push(actor_id.to_string());
                    }
                } else {
                    if self.queue_items.len() >= 64 {
                        self.queue_items.pop();
                    }
                    self.queue_items.push(SharedQueueItem {
                        item_id: id,
                        title,
                        duration_ms: op.duration_ms.max(0),
                        added_by_id: actor_id.to_string(),
                        added_by_name: actor_name.to_string(),
                        playback_mode: op.playback_mode,
                        voter_ids: vec![actor_id.to_string()],
                        added_seq: seq,
                        external_url: op.external_url.clone(),
                    });
                }
                self.sort_queue_items();
                self.queue_seq += 1;
                self.broadcast_queue_state();
                self.emit_snapshot(tx);
            }
            JamQueueOpKind::UPVOTE => {
                if let Some(item) = self
                    .queue_items
                    .iter_mut()
                    .find(|i| i.item_id == op.item_id)
                {
                    if !item.voter_ids.iter().any(|v| v == actor_id) {
                        item.voter_ids.push(actor_id.to_string());
                    }
                    self.sort_queue_items();
                    self.queue_seq += 1;
                    self.broadcast_queue_state();
                    self.emit_snapshot(tx);
                }
            }
            JamQueueOpKind::REMOVE => {
                let is_owner = self
                    .queue_items
                    .iter()
                    .any(|i| i.item_id == op.item_id && i.added_by_id == actor_id);
                if (self.is_host && actor_id == self.local_uid) || is_owner {
                    let before = self.queue_items.len();
                    self.queue_items.retain(|i| i.item_id != op.item_id);
                    if self.queue_items.len() != before {
                        self.queue_seq += 1;
                        self.broadcast_queue_state();
                        self.emit_snapshot(tx);
                    }
                }
            }
            JamQueueOpKind::SET_MODE => {
                if !self.can_peer_add_queue(actor_id) {
                    return;
                }
                if let Some(item) = self
                    .queue_items
                    .iter_mut()
                    .find(|i| i.item_id == op.item_id)
                {
                    item.playback_mode = op.playback_mode;
                    self.queue_seq += 1;
                    self.broadcast_queue_state();
                    self.emit_snapshot(tx);
                }
            }
            JamQueueOpKind::ADVANCE => {
                if self.can_peer_control(actor_id) && !self.queue_items.is_empty() {
                    let mut top = self.queue_items.remove(0);
                    top.playback_mode = op.playback_mode;
                    self.queue_seq += 1;
                    self.broadcast_queue_state();
                    let local_path = self.queue_local_paths.remove(&top.item_id);
                    let _ = tx.send(JamEvent::QueueItemStarted {
                        item: top,
                        local_path,
                    });
                    self.emit_snapshot(tx);
                }
            }
            JamQueueOpKind::SET_PERMISSION => {
                if self.is_host && actor_id == self.local_uid {
                    self.queue_allow_members = op.can_members_add;
                    self.queue_seq += 1;
                    self.broadcast_queue_state();
                    self.emit_snapshot(tx);
                }
            }
        }
    }

    fn build_next_stream_meta(
        &mut self,
        path: &Path,
        fp: &FileFingerprintPayload,
        limit_reached: bool,
    ) -> StreamMetaPayload {
        self.stream_gen += 1;
        let prefix = if fp.sha256_hex.is_empty() {
            "s".to_string()
        } else {
            fp.sha256_hex.chars().take(12).collect()
        };
        let sid = format!("{prefix}-g{}", self.stream_gen);
        let title = path
            .file_name()
            .map(|n| n.to_string_lossy().to_string())
            .unwrap_or_default();
        let ext_mime = match path
            .extension()
            .and_then(|e| e.to_str())
            .map(|e| e.to_ascii_lowercase())
            .as_deref()
        {
            Some("mkv") => "video/x-matroska",
            Some("webm") => "video/webm",
            Some("mov") => "video/quicktime",
            Some("avi") => "video/x-msvideo",
            _ => "video/mp4",
        };
        let bitrate_bps = if fp.duration_ms > 0 && fp.size_bytes > 0 {
            (fp.size_bytes * 8 * 1000) / fp.duration_ms
        } else {
            0
        };
        self.active_stream_id = sid.clone();
        let meta = StreamMetaPayload {
            stream_id: sid,
            file_size_bytes: fp.size_bytes,
            chunk_size_bytes: FAST_STREAM_CHUNK_BYTES as i32,
            mime_type: ext_mime.into(),
            duration_ms: fp.duration_ms,
            title_hint: title,
            resolution_label: "4K/HD".into(),
            bitrate_bps,
            poster_webp_b64: String::new(),
            stream_limit_reached: limit_reached,
            source_peer_id: self.local_uid.clone(),
            external_url: String::new(),
            platform_label: String::new(),
        };
        self.local_stream_meta = Some(meta.clone());
        meta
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
        if !matches!(
            frame.frame_type,
            JamFrameType::DIRECT_OFFER | JamFrameType::UDP_OFFER
        ) {
            if let Some(dt) = &self.direct_transport {
                if dt.send_frame(peer_id, frame) {
                    self.bytes_out = self.bytes_out.saturating_add(frame.payload.len() as u64);
                    return;
                }
            }
            if let Some(wrtc) = &mut self.webrtc_transport {
                if wrtc.send_frame(peer_id, frame) {
                    self.bytes_out = self.bytes_out.saturating_add(frame.payload.len() as u64);
                    return;
                }
            }
        }
        if !frame_allowed_over_aead_relay(frame.frame_type) {
            return;
        }
        let Some(crypto) = self.peer_cryptos.get(peer_id) else {
            return;
        };
        let Ok(cbor) = encode_cbor(frame) else { return };
        let Ok(enc) = crypto.encrypt_frame(cbor) else {
            return;
        };
        self.bytes_out = self.bytes_out.saturating_add(enc.len() as u64);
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

    fn broadcast_host_state(
        &mut self,
        scheduled_start_host_ms: Option<i64>,
        pos_ms: i64,
        playing: bool,
    ) {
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
                can_control: p.can_control,
                catching_up: p.catching_up,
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
            active_source_peer_id: self.active_source_peer_id.clone(),
            allow_viewer_video_change: self.allow_viewer_video_change,
        };
        if let Ok(payload) = encode_cbor(&state) {
            let f = self.make_frame(JamFrameType::STATE, payload);
            self.broadcast_encrypted(&f);
        }
        self.last_heartbeat = Instant::now();
    }

    fn send_hello_and_fp(&mut self, peer_id: &str) {
        self.ensure_direct_transport();
        let tcp_offer = self
            .direct_transport
            .as_ref()
            .and_then(|d| d.build_tcp_offer());
        let udp_offer = self
            .direct_transport
            .as_ref()
            .and_then(|d| d.build_udp_offer());
        if let Some(offer) = tcp_offer {
            if let Ok(p) = encode_cbor(&offer) {
                let f = self.make_frame(JamFrameType::DIRECT_OFFER, p);
                self.send_encrypted_to(peer_id, &f);
            }
        }
        if let Some(offer) = udp_offer {
            if let Ok(p) = encode_cbor(&offer) {
                let f = self.make_frame(JamFrameType::UDP_OFFER, p);
                self.send_encrypted_to(peer_id, &f);
            }
        }
        let hello = HelloPayload {
            participant_id: self.local_uid.clone(),
            display_name: self.local_name.clone(),
            avatar_color: 0,
            ed_pub_hex: self.identity.ed_pub_hex.clone(),
            x_pub_hex: self.identity.x_pub_hex.clone(),
            protocol_major: Some(PROTOCOL_VERSION_MAJOR),
            protocol_minor: Some(PROTOCOL_VERSION_MINOR),
            resume_token_hex: Some(self.local_resume_token_hex.clone()),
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
        if self.active_source_peer_id.is_empty() || self.active_source_peer_id == self.local_uid {
            if self.is_host {
                if let Some(link_meta) = self
                    .local_stream_meta
                    .as_ref()
                    .filter(|m| !m.external_url.trim().is_empty())
                    .cloned()
                {
                    if let Ok(p) = encode_cbor(&link_meta) {
                        let f = self.make_frame(JamFrameType::STREAM_META, p);
                        self.send_encrypted_to(peer_id, &f);
                    }
                } else if self.host_stream_enabled {
                    if let (Some(path), Some(fp)) =
                        (self.local_video_path.clone(), self.local_fp.clone())
                    {
                        let limit_reached = self.streaming_guests.len() >= MAX_STREAM_GUESTS
                            && !self.streaming_guests.contains(peer_id);
                        let meta = if let Some(cached) = self.local_stream_meta.clone() {
                            StreamMetaPayload {
                                stream_limit_reached: limit_reached,
                                source_peer_id: self.local_uid.clone(),
                                ..cached
                            }
                        } else {
                            self.build_next_stream_meta(&path, &fp, limit_reached)
                        };
                        if let Ok(p) = encode_cbor(&meta) {
                            let f = self.make_frame(JamFrameType::STREAM_META, p);
                            self.send_encrypted_to(peer_id, &f);
                        }
                    }
                }
            }
        } else if self.is_host {
            if let Some(meta) = self.remote_stream_meta.clone() {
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
            let _ = tx.send(if playing {
                JamEvent::ApplyPlay
            } else {
                JamEvent::ApplyPause
            });
        }
    }

    fn emit_apply_rate(&mut self, tx: &Sender<JamEvent>, rate: f32) {
        if self
            .last_applied_rate
            .is_none_or(|prev| (prev - rate).abs() > 0.003)
        {
            self.last_applied_rate = Some(rate);
            self.push_correction("Nominal", self.follower_drift_ms, format!("{rate:.3}x"));
            let _ = tx.send(JamEvent::ApplyRate(rate));
        }
    }

    fn emit_apply_rate_nudge(&mut self, tx: &Sender<JamEvent>, rate: f32) {
        if self
            .last_applied_rate
            .is_none_or(|prev| (prev - rate).abs() > 0.008)
        {
            self.last_applied_rate = Some(rate);
            self.push_correction("Nudge", self.follower_drift_ms, format!("{rate:.3}x"));
            let _ = tx.send(JamEvent::ApplyRate(rate));
        }
    }
}

fn run_jam_worker(
    identity: StoredIdentity,
    cmd_tx: Sender<JamCmd>,
    cmd_rx: Receiver<JamCmd>,
    evt_tx: Sender<JamEvent>,
) {
    let initial_friends: HashMap<String, DesktopFriend> = load_friends()
        .into_iter()
        .map(|f| (f.ed_pub_hex.to_ascii_lowercase(), f))
        .collect();
    let (stream_req_tx, stream_req_rx) = mpsc::channel();
    let (host_read_tx, host_read_rx) = spawn_host_stream_reader();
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
        host_stream_enabled: true,
        remote_stream_meta: None,
        stream_store: None,
        stream_server: None,
        stream_req_tx,
        stream_req_rx,
        stream_written_bytes: 0,
        stream_ready_emitted: false,
        auto_stream_started: false,
        host_stream_cache: HostBlockCache::default(),
        host_read_tx: Some(host_read_tx),
        host_read_rx: Some(host_read_rx),
        allow_viewer_video_change: false,
        active_source_peer_id: String::new(),
        active_stream_id: String::new(),
        stream_gen: 0,
        local_stream_meta: None,
        proxied_stream_waiters: HashMap::new(),
        cmd_tx: Some(cmd_tx),
        external_link_url: None,
        external_link_platform: None,
        resolving_link: false,
        link_user_agent: "GXPlayer (Windows)".into(),
        ws: None,
        ws_ref: 0,
        last_ws_hb: Instant::now(),
        joined_topics: Vec::new(),
        confirmed_topics: HashSet::new(),
        pending_sig_by_topic: HashMap::new(),
        direct_transport: None,
        direct_rx: None,
        direct_labels: HashMap::new(),
        direct_grace_deadline: None,
        webrtc_transport: None,
        ice_servers: Vec::new(),
        ws_disconnected_since: None,
        ws_last_reconnect_try: None,
        status_banner: None,
        host_disconnected_at: None,
        stall_history: HashMap::new(),
        bytes_in: 0,
        bytes_out: 0,
        last_corrections: VecDeque::with_capacity(MAX_DIAGNOSTIC_CORRECTIONS),
        local_resume_token_hex: generate_nonce_hex(),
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
        host_pos_updated_at: None,
        host_rate: 1.0,
        state_seq: 0,
        out_seq: 0,
        last_heartbeat: Instant::now(),
        last_ping_tick: Instant::now(),
        scheduled_play_at: None,
        scheduled_play_pos: 0,
        follower_scheduled_play_at: None,
        ready_check: None,
        countdown_start_host_ms: None,
        last_countdown_sec: None,
        last_ready_check_key: None,
        follower_pos_ms: 0,
        follower_drift_ms: 0,
        last_applied_playing: None,
        last_applied_rate: None,
        local_buffering: false,
        buffering_peers: HashMap::new(),
        buffer_toggle_times: VecDeque::new(),
        paused_by_buffering: false,
        resume_after_buffer: false,
        pause_on_buffer: true,
        host_override_until: None,
        last_seek_at: None,
        last_seek_target_ms: 0,
        last_snapshot_at: Instant::now(),
        virtual_video_title: String::new(),
        seen_chats: HashSet::new(),
        seen_reactions: HashSet::new(),
        pinned_reactions: Vec::new(),
        replay_counter: 0,
        queue_items: Vec::new(),
        queue_seq: 0,
        queue_add_seq: 0,
        queue_allow_members: false,
        queue_local_paths: HashMap::new(),
        draw_strokes: Vec::new(),
        voice_open_mic: false,
        local_voice_speaking: false,
        speaking_peer_ids: HashSet::new(),
        muted_voice_peer_ids: HashSet::new(),
        streaming_guests: HashSet::new(),
        seen_invite_nonces: HashMap::new(),
        presence_enabled: false,
        last_presence_heartbeat: None,
        start_epoch: Instant::now(),
    };

    let mut startup_mailbox_done = false;
    let mut last_invite_poll = Instant::now();
    loop {
        while let Ok(cmd) = cmd_rx.try_recv() {
            handle_cmd(&mut st, cmd, &evt_tx);
        }
        if !st.base_url.is_empty() && !st.anon_key.is_empty() {
            if st.presence_enabled
                && st.last_presence_heartbeat.is_none_or(|t| {
                    t.elapsed() >= Duration::from_millis(PRESENCE_HEARTBEAT_INTERVAL_MS as u64)
                })
            {
                st.last_presence_heartbeat = Some(Instant::now());
                send_presence_heartbeats(&mut st);
            }
            if !st.active {
                if !startup_mailbox_done && st.start_epoch.elapsed() >= Duration::from_millis(250) {
                    startup_mailbox_done = true;
                    poll_pending_invites(&mut st, &evt_tx);
                    last_invite_poll = Instant::now();
                } else if last_invite_poll.elapsed() >= Duration::from_secs(15) {
                    last_invite_poll = Instant::now();
                    poll_pending_invites(&mut st, &evt_tx);
                }
            }
        }
        pump_ws(&mut st, &evt_tx);
        let did_direct = pump_direct_and_stream_reqs(&mut st, &evt_tx);
        tick_engine(&mut st, &evt_tx);
        if did_direct {
            thread::yield_now();
        } else {
            let active_streaming = st.stream_store.is_some()
                || st.local_stream_meta.is_some()
                || !st.streaming_guests.is_empty();
            let sleep_ms = if active_streaming { 1 } else { 8 };
            thread::sleep(Duration::from_millis(sleep_ms));
        }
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
            st.local_name = if display_name.trim().is_empty() {
                "Host".into()
            } else {
                display_name
            };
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
                let alloc: AllocateResponse =
                    serde_json::from_value(alloc_val).map_err(|e| format!("Decode error: {e}"))?;
                st.nameplate = alloc.nameplate.clone();
                st.secret = generate_code_secret();
                st.host_uid = st.local_uid.clone();
                st.active_source_peer_id = st.local_uid.clone();
                if host_stream_enabled {
                    if let (Some(p), Some(fp)) = (st.local_video_path.clone(), st.local_fp.clone())
                    {
                        st.build_next_stream_meta(&p, &fp, false);
                    }
                }
                st.channel_secrets
                    .insert(st.nameplate.clone(), st.secret.clone());
                st.join_realtime_topic(&alloc.nameplate)?;
                st.expires_at =
                    Some(Instant::now() + Duration::from_secs(alloc.ttl_seconds.unwrap_or(600)));
                st.participants = vec![JamParticipantView {
                    id: st.local_uid.clone(),
                    display_name: st.local_name.clone(),
                    is_host: true,
                    file_matched: true,
                    is_buffering: false,
                    ed_pub_hex: st.identity.ed_pub_hex.clone(),
                    x_pub_hex: st.identity.x_pub_hex.clone(),
                    friend_save: FriendSaveStatus::None,
                    can_control: true,
                    catching_up: false,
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
            st.local_name = if display_name.trim().is_empty() {
                "Host".into()
            } else {
                display_name
            };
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
                let alloc: AllocateResponse =
                    serde_json::from_value(alloc_val).map_err(|e| format!("Decode error: {e}"))?;
                st.nameplate = alloc.nameplate.clone();
                st.secret = generate_code_secret();
                st.host_uid = st.local_uid.clone();
                st.channel_secrets
                    .insert(st.nameplate.clone(), st.secret.clone());
                st.expected_noise_friends
                    .insert(st.nameplate.clone(), friend.clone());

                let kp = st.identity.to_keypair()?;
                let title = video_path
                    .as_ref()
                    .and_then(|p| p.file_name())
                    .map(|n| n.to_string_lossy().to_string())
                    .unwrap_or_default();
                let now_ms = SystemTime::now()
                    .duration_since(UNIX_EPOCH)
                    .map(|d| d.as_millis() as i64)
                    .unwrap_or(0);
                let payload = encode_cbor(&SealedFriendInvitePayload {
                    nameplate: st.nameplate.clone(),
                    host_uid: st.local_uid.clone(),
                    host_ed_pub_hex: st.identity.ed_pub_hex.clone(),
                    host_x_pub_hex: st.identity.x_pub_hex.clone(),
                    host_name: st.local_name.clone(),
                    video_title: title,
                    ts_ms: now_ms,
                    nonce_hex: generate_nonce_hex(),
                })
                .map_err(|e| e.to_string())?;
                let friend_x = hex_decode(&friend.x_pub_hex)?;
                let sealed =
                    seal_invite(kp.ed_priv, friend_x, payload).map_err(|e| format!("{e:?}"))?;
                let _ = st.invoke_fn_raw(
                    "send-invite",
                    serde_json::json!({
                        "toMailbox": friend.mailbox_id,
                        "ciphertext": B64.encode(sealed)
                    }),
                )?;

                st.join_realtime_topic(&alloc.nameplate)?;
                st.active_source_peer_id = st.local_uid.clone();
                if host_stream_enabled {
                    if let (Some(p), Some(fp)) = (st.local_video_path.clone(), st.local_fp.clone())
                    {
                        st.build_next_stream_meta(&p, &fp, false);
                    }
                }
                st.expires_at =
                    Some(Instant::now() + Duration::from_secs(alloc.ttl_seconds.unwrap_or(600)));
                st.participants = vec![JamParticipantView {
                    id: st.local_uid.clone(),
                    display_name: st.local_name.clone(),
                    is_host: true,
                    file_matched: true,
                    is_buffering: false,
                    ed_pub_hex: st.identity.ed_pub_hex.clone(),
                    x_pub_hex: st.identity.x_pub_hex.clone(),
                    friend_save: FriendSaveStatus::None,
                    can_control: true,
                    catching_up: false,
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
            st.local_name = if display_name.trim().is_empty() {
                "Guest".into()
            } else {
                display_name
            };
            st.nameplate = parsed.nameplate.clone();
            st.secret = parsed.secret.clone();
            st.active = true;
            st.phase = JamPhaseView::Connecting;
            st.emit_snapshot(tx);

            let res: Result<(), String> = (|| {
                st.ensure_signed_in()?;
                let jval = st.invoke_fn_raw(
                    "join-nameplate",
                    serde_json::json!({ "nameplate": st.nameplate }),
                )?;
                let joined: JoinResponse =
                    serde_json::from_value(jval).map_err(|e| format!("Join decode: {e}"))?;
                st.host_uid = joined.host_uid;
                let pake =
                    Spake2Session::new(st.nameplate.clone(), st.secret.clone(), JamRole::Guest)
                        .map_err(|e| format!("SPAKE2 init: {e:?}"))?;
                let out_msg = pake
                    .outbound_message()
                    .map_err(|e| format!("SPAKE2 msg: {e:?}"))?;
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
        JamCmd::AcceptFriendInvite {
            invite,
            display_name,
        } => {
            st.reset_session(false);
            st.is_host = false;
            st.local_name = if display_name.trim().is_empty() {
                "Guest".into()
            } else {
                display_name
            };
            st.nameplate = invite.nameplate.clone();
            st.host_uid = invite.host_uid.clone();
            st.active = true;
            st.phase = JamPhaseView::Connecting;
            st.emit_snapshot(tx);

            let res: Result<(), String> = (|| {
                st.ensure_signed_in()?;
                let jval = st.invoke_fn_raw(
                    "join-nameplate",
                    serde_json::json!({ "nameplate": st.nameplate }),
                )?;
                let joined: JoinResponse =
                    serde_json::from_value(jval).map_err(|e| format!("Join decode: {e}"))?;
                st.host_uid = joined.host_uid;
                let kp = st.identity.to_keypair()?;
                let host_x = hex_decode(&invite.host_x_pub_hex)?;
                let noise = NoiseKkSession::new_initiator(
                    kp.x_priv,
                    host_x,
                    st.nameplate.clone(),
                    JamRole::Guest,
                )
                .map_err(|e| format!("Noise KK init: {e:?}"))?;
                let msg1 = noise
                    .write_handshake_message()
                    .map_err(|e| format!("Noise KK write: {e:?}"))?;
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
                    st.channel_secrets
                        .insert(st.nameplate.clone(), st.secret.clone());
                    let _ = st.join_realtime_topic(&alloc.nameplate);
                    st.expires_at = Some(
                        Instant::now() + Duration::from_secs(alloc.ttl_seconds.unwrap_or(600)),
                    );
                    st.emit_snapshot(tx);
                }
            }
        }
        JamCmd::SelectGuestVideo { path, duration_ms } => {
            if let Ok(fp) = compute_file_fingerprint(&path, duration_ms) {
                if let Some(srv) = st.stream_server.take() {
                    srv.shutdown();
                }
                if let Some(store) = st.stream_store.take() {
                    store.close();
                }
                st.auto_stream_started = false;
                st.local_video_path = Some(path);
                st.local_fp = Some(fp.clone());
                st.last_applied_playing = None;
                st.last_applied_rate = None;
                let (res, diff) = match st.remote_host_fp.as_ref() {
                    Some(h) => (
                        compare_fingerprints(&fp, h),
                        (fp.duration_ms - h.duration_ms).abs(),
                    ),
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
            let target = st.mode_b_target_peer();
            let direct_ok = st.has_direct_connection_to(&target);
            if !direct_ok
                && (st.relay_only
                    || st.is_host_path_aead_relay_only()
                    || st.peer_cryptos.contains_key(&target))
            {
                let _ = tx.send(JamEvent::Toast(AEAD_RELAY_STREAM_BLOCKED_MSG.into()));
                st.emit_snapshot(tx);
            } else {
                start_progressive_stream(st, tx);
            }
        }
        JamCmd::EnterPlayer => {
            st.phase = JamPhaseView::InSession;
            st.last_applied_playing = None;
            st.last_applied_rate = None;
            st.last_seek_at = None;
            if !st.is_host {
                if let Some(state) = st.last_known_host_state.clone() {
                    let expected = if st.clock_sync.is_synced {
                        DriftController::expected_position_ms(
                            &state,
                            st.clock_sync.local_to_host_ms(st.now_ms()),
                        )
                    } else {
                        state.position_ms.max(0)
                    };
                    if expected > 0 {
                        st.emit_apply_seek(tx, expected, true);
                    }
                    let want_play = state.playing
                        && state.waiting_for_name.is_none()
                        && st.follower_scheduled_play_at.is_none();
                    st.emit_apply_playing(tx, want_play);
                    st.emit_apply_rate(tx, state.rate);
                }
            }
            st.emit_snapshot(tx);
        }
        JamCmd::ChangeVideo {
            path,
            duration_ms,
            from_local_open,
        } => {
            if !st.active || !st.is_local_authorized_video_change() {
                return;
            }
            let Ok(fp) = compute_file_fingerprint(&path, duration_ms) else {
                let _ = tx.send(JamEvent::Toast("Could not read selected video.".into()));
                return;
            };
            if let Some(srv) = st.stream_server.take() {
                srv.shutdown();
            }
            if let Some(store) = st.stream_store.take() {
                store.close();
            }
            st.streaming_guests.clear();
            st.proxied_stream_waiters.clear();
            st.host_stream_cache.reset();
            st.remote_stream_meta = None;
            st.virtual_video_title.clear();
            st.stream_written_bytes = 0;
            st.stream_ready_emitted = false;
            st.auto_stream_started = false;
            st.local_video_path = Some(path.clone());
            st.local_fp = Some(fp.clone());
            st.external_link_url = None;
            st.external_link_platform = None;
            st.resolving_link = false;
            st.host_stream_enabled = true;
            st.active_source_peer_id = st.local_uid.clone();
            let meta = st.build_next_stream_meta(&path, &fp, false);
            if st.is_host {
                st.scheduled_play_at = None;
                st.host_playing = false;
                st.host_pos_ms = 0;
                st.paused_by_buffering = false;
                st.resume_after_buffer = false;
                st.waiting_for = None;
                st.buffering_peers.clear();
                st.host_override_until = Some(Instant::now() + Duration::from_millis(600));
                st.broadcast_host_state(None, 0, false);
                if let Ok(fp_bytes) = encode_cbor(&fp) {
                    let f = st.make_frame(JamFrameType::FILE_FP, fp_bytes);
                    st.broadcast_encrypted(&f);
                }
                if let Ok(meta_bytes) = encode_cbor(&meta) {
                    let f = st.make_frame(JamFrameType::STREAM_META, meta_bytes);
                    st.broadcast_encrypted(&f);
                }
                if !from_local_open {
                    let _ = tx.send(JamEvent::ApplySeek(0));
                }
                let _ = tx.send(JamEvent::ApplyPause);
                let _ = tx.send(JamEvent::Toast(format!(
                    "Switched Jam video: {}",
                    meta.title_hint
                )));
            } else {
                let host = st.host_uid.clone();
                if let Ok(fp_bytes) = encode_cbor(&fp) {
                    let f = st.make_frame(JamFrameType::FILE_FP, fp_bytes);
                    st.send_encrypted_to(&host, &f);
                }
                if let Ok(meta_bytes) = encode_cbor(&meta) {
                    let f = st.make_frame(JamFrameType::REQ_CHANGE_VIDEO, meta_bytes);
                    st.send_encrypted_to(&host, &f);
                }
                let _ = tx.send(JamEvent::Toast(format!(
                    "Sharing video: {}",
                    meta.title_hint
                )));
            }
            st.emit_snapshot(tx);
        }
        JamCmd::ChangeVirtualVideo { title, duration_ms } => {
            if !st.active || !st.is_host {
                return;
            }
            if let Some(srv) = st.stream_server.take() {
                srv.shutdown();
            }
            if let Some(store) = st.stream_store.take() {
                store.close();
            }
            st.streaming_guests.clear();
            st.proxied_stream_waiters.clear();
            st.host_stream_cache.reset();
            st.remote_stream_meta = None;
            st.local_video_path = None;
            st.local_fp = None;
            st.local_stream_meta = None;
            st.active_stream_id.clear();
            st.pinned_reactions.clear();
            st.host_stream_enabled = false;
            st.active_source_peer_id = st.local_uid.clone();
            st.virtual_video_title = title.clone();
            st.external_link_url = None;
            st.external_link_platform = None;
            st.resolving_link = false;
            st.scheduled_play_at = None;
            st.host_playing = false;
            st.host_pos_ms = 0;
            st.paused_by_buffering = false;
            st.resume_after_buffer = false;
            st.waiting_for = None;
            st.buffering_peers.clear();
            st.host_override_until = Some(Instant::now() + Duration::from_millis(600));
            let fp = FileFingerprintPayload {
                sha256_hex: format!("virtual-{title}-{duration_ms}"),
                size_bytes: 0,
                duration_ms: duration_ms.max(0),
            };
            st.local_fp = Some(fp.clone());
            let meta = StreamMetaPayload {
                stream_id: String::new(),
                file_size_bytes: 0,
                chunk_size_bytes: FAST_STREAM_CHUNK_BYTES as i32,
                mime_type: "video/mp4".into(),
                duration_ms: duration_ms.max(0),
                title_hint: title.clone(),
                resolution_label: String::new(),
                bitrate_bps: 0,
                poster_webp_b64: String::new(),
                stream_limit_reached: false,
                source_peer_id: st.local_uid.clone(),
                external_url: String::new(),
                platform_label: String::new(),
            };
            st.broadcast_host_state(None, 0, false);
            if let Ok(fp_bytes) = encode_cbor(&fp) {
                let f = st.make_frame(JamFrameType::FILE_FP, fp_bytes);
                st.broadcast_encrypted(&f);
            }
            if let Ok(meta_bytes) = encode_cbor(&meta) {
                let f = st.make_frame(JamFrameType::STREAM_META, meta_bytes);
                st.broadcast_encrypted(&f);
            }
            let _ = tx.send(JamEvent::ApplyPause);
            let _ = tx.send(JamEvent::Toast(format!("Switched Jam video: {title}")));
            st.emit_snapshot(tx);
        }
        JamCmd::StartHostLink {
            display_name,
            url,
            user_agent,
            relay_only,
        } => {
            let Some(clean) = crate::link_downloader::normalize_input_url(&url) else {
                let _ = tx.send(JamEvent::LinkResolveFailed(
                    "Enter a valid http:// or https:// video link.".into(),
                ));
                return;
            };
            st.reset_session(false);
            st.is_host = true;
            st.relay_only = relay_only;
            st.local_name = if display_name.trim().is_empty() {
                "Host".into()
            } else {
                display_name.clone()
            };
            st.link_user_agent = if user_agent.trim().is_empty() {
                "GXPlayer (Windows)".into()
            } else {
                user_agent.clone()
            };
            st.external_link_url = Some(clean.clone());
            st.external_link_platform =
                Some(crate::link_downloader::classify_url(&clean).label().into());
            st.resolving_link = true;
            st.host_stream_enabled = false;
            st.phase = JamPhaseView::Creating;
            st.active = true;
            st.emit_snapshot(tx);

            let ua = st.link_user_agent.clone();
            if let Some(cmd_tx) = st.cmd_tx.clone() {
                let dname = st.local_name.clone();
                let c_url = clean.clone();
                thread::spawn(move || {
                    let result = crate::link_downloader::resolve_link_for_jam(&c_url, &ua);
                    let _ = cmd_tx.send(JamCmd::InternalLinkResolved {
                        for_host_start: true,
                        for_switch: false,
                        display_name: dname,
                        relay_only,
                        canonical_url: c_url,
                        result,
                    });
                });
            } else {
                let result = crate::link_downloader::resolve_link_for_jam(&clean, &ua);
                handle_cmd(
                    st,
                    JamCmd::InternalLinkResolved {
                        for_host_start: true,
                        for_switch: false,
                        display_name: st.local_name.clone(),
                        relay_only,
                        canonical_url: clean,
                        result,
                    },
                    tx,
                );
            }
        }
        JamCmd::ChangeLinkVideo {
            url,
            user_agent,
            from_local_open: _,
        } => {
            if !st.active || !st.is_local_authorized_video_change() {
                return;
            }
            let Some(clean) = crate::link_downloader::normalize_input_url(&url) else {
                let _ = tx.send(JamEvent::LinkResolveFailed(
                    "Enter a valid http:// or https:// video link.".into(),
                ));
                return;
            };
            if !user_agent.trim().is_empty() {
                st.link_user_agent = user_agent.clone();
            }
            st.resolving_link = true;
            st.emit_snapshot(tx);
            let ua = st.link_user_agent.clone();
            let dname = st.local_name.clone();
            let relay_only = st.relay_only;
            if let Some(cmd_tx) = st.cmd_tx.clone() {
                let c_url = clean.clone();
                thread::spawn(move || {
                    let result = crate::link_downloader::resolve_link_for_jam(&c_url, &ua);
                    let _ = cmd_tx.send(JamCmd::InternalLinkResolved {
                        for_host_start: false,
                        for_switch: true,
                        display_name: dname,
                        relay_only,
                        canonical_url: c_url,
                        result,
                    });
                });
            } else {
                let result = crate::link_downloader::resolve_link_for_jam(&clean, &ua);
                handle_cmd(
                    st,
                    JamCmd::InternalLinkResolved {
                        for_host_start: false,
                        for_switch: true,
                        display_name: dname,
                        relay_only,
                        canonical_url: clean,
                        result,
                    },
                    tx,
                );
            }
        }
        JamCmd::InternalLinkResolved {
            for_host_start,
            for_switch,
            display_name,
            relay_only,
            canonical_url,
            result,
        } => {
            st.resolving_link = false;
            match result {
                Err(err) => {
                    if for_host_start {
                        st.reset_session(false);
                        st.phase = JamPhaseView::Error(err.clone());
                    } else {
                        st.status_banner = Some(err.clone());
                    }
                    let _ = tx.send(JamEvent::LinkResolveFailed(err.clone()));
                    let _ = tx.send(JamEvent::Toast(err));
                    st.emit_snapshot(tx);
                }
                Ok(resolved) => {
                    let fp = link_fingerprint(&resolved.canonical_url, resolved.duration_ms);
                    if for_host_start {
                        let res: Result<(), String> = (|| {
                            st.is_host = true;
                            st.relay_only = relay_only;
                            st.local_name = display_name;
                            st.local_video_path = None;
                            st.host_stream_enabled = false;
                            st.local_fp = Some(fp.clone());
                            st.external_link_url = Some(resolved.canonical_url.clone());
                            st.external_link_platform = Some(resolved.platform_label.clone());
                            st.virtual_video_title = resolved.title.clone();
                            st.ensure_signed_in()?;
                            let alloc_val =
                                st.invoke_fn_raw("allocate-nameplate", serde_json::json!({}))?;
                            let alloc: AllocateResponse = serde_json::from_value(alloc_val)
                                .map_err(|e| format!("Decode error: {e}"))?;
                            st.nameplate = alloc.nameplate.clone();
                            st.secret = generate_code_secret();
                            st.host_uid = st.local_uid.clone();
                            st.active_source_peer_id = st.local_uid.clone();
                            let meta = StreamMetaPayload {
                                stream_id: String::new(),
                                file_size_bytes: 0,
                                chunk_size_bytes: FAST_STREAM_CHUNK_BYTES as i32,
                                mime_type: "video/mp4".into(),
                                duration_ms: resolved.duration_ms,
                                title_hint: resolved.title.clone(),
                                resolution_label: resolved.platform_label.clone(),
                                bitrate_bps: 0,
                                poster_webp_b64: String::new(),
                                stream_limit_reached: false,
                                source_peer_id: st.local_uid.clone(),
                                external_url: resolved.canonical_url.clone(),
                                platform_label: resolved.platform_label.clone(),
                            };
                            st.local_stream_meta = Some(meta);
                            st.channel_secrets
                                .insert(st.nameplate.clone(), st.secret.clone());
                            st.join_realtime_topic(&alloc.nameplate)?;
                            st.expires_at = Some(
                                Instant::now()
                                    + Duration::from_secs(alloc.ttl_seconds.unwrap_or(600)),
                            );
                            st.participants = vec![JamParticipantView {
                                id: st.local_uid.clone(),
                                display_name: st.local_name.clone(),
                                is_host: true,
                                file_matched: true,
                                is_buffering: false,
                                ed_pub_hex: st.identity.ed_pub_hex.clone(),
                                x_pub_hex: st.identity.x_pub_hex.clone(),
                                friend_save: FriendSaveStatus::None,
                                can_control: true,
                                catching_up: false,
                            }];
                            st.phase = JamPhaseView::HostingLobby;
                            Ok(())
                        })();
                        if let Err(err) = res {
                            st.phase = JamPhaseView::Error(sanitize_log(&err));
                        } else {
                            let _ = tx.send(JamEvent::LinkStreamReady(resolved));
                        }
                        st.emit_snapshot(tx);
                    } else if for_switch {
                        if let Some(srv) = st.stream_server.take() {
                            srv.shutdown();
                        }
                        if let Some(store) = st.stream_store.take() {
                            store.close();
                        }
                        st.streaming_guests.clear();
                        st.proxied_stream_waiters.clear();
                        st.host_stream_cache.reset();
                        st.remote_stream_meta = None;
                        st.local_video_path = None;
                        st.active_stream_id.clear();
                        st.pinned_reactions.clear();
                        st.host_stream_enabled = false;
                        st.stream_written_bytes = 0;
                        st.stream_ready_emitted = false;
                        st.auto_stream_started = false;
                        st.local_fp = Some(fp.clone());
                        st.external_link_url = Some(resolved.canonical_url.clone());
                        st.external_link_platform = Some(resolved.platform_label.clone());
                        st.virtual_video_title = resolved.title.clone();
                        st.active_source_peer_id = st.local_uid.clone();
                        let meta = StreamMetaPayload {
                            stream_id: String::new(),
                            file_size_bytes: 0,
                            chunk_size_bytes: FAST_STREAM_CHUNK_BYTES as i32,
                            mime_type: "video/mp4".into(),
                            duration_ms: resolved.duration_ms,
                            title_hint: resolved.title.clone(),
                            resolution_label: resolved.platform_label.clone(),
                            bitrate_bps: 0,
                            poster_webp_b64: String::new(),
                            stream_limit_reached: false,
                            source_peer_id: st.local_uid.clone(),
                            external_url: resolved.canonical_url.clone(),
                            platform_label: resolved.platform_label.clone(),
                        };
                        if st.is_host {
                            st.local_stream_meta = Some(meta.clone());
                            st.scheduled_play_at = None;
                            st.host_playing = false;
                            st.host_pos_ms = 0;
                            st.paused_by_buffering = false;
                            st.resume_after_buffer = false;
                            st.waiting_for = None;
                            st.buffering_peers.clear();
                            st.host_override_until =
                                Some(Instant::now() + Duration::from_millis(600));
                            st.broadcast_host_state(None, 0, false);
                            if let Ok(fp_bytes) = encode_cbor(&fp) {
                                let f = st.make_frame(JamFrameType::FILE_FP, fp_bytes);
                                st.broadcast_encrypted(&f);
                            }
                            if let Ok(meta_bytes) = encode_cbor(&meta) {
                                let f = st.make_frame(JamFrameType::STREAM_META, meta_bytes);
                                st.broadcast_encrypted(&f);
                            }
                            let _ = tx.send(JamEvent::LinkStreamReady(resolved.clone()));
                            let _ = tx.send(JamEvent::ApplyPause);
                            let _ = tx.send(JamEvent::Toast(format!(
                                "Switched Jam link: {}",
                                resolved.title
                            )));
                        } else {
                            let host = st.host_uid.clone();
                            if let Ok(fp_bytes) = encode_cbor(&fp) {
                                let f = st.make_frame(JamFrameType::FILE_FP, fp_bytes);
                                st.send_encrypted_to(&host, &f);
                            }
                            if let Ok(meta_bytes) = encode_cbor(&meta) {
                                let f = st.make_frame(JamFrameType::REQ_CHANGE_VIDEO, meta_bytes);
                                st.send_encrypted_to(&host, &f);
                            }
                            let _ = tx.send(JamEvent::LinkStreamReady(resolved.clone()));
                            let _ = tx
                                .send(JamEvent::Toast(format!("Sharing link: {}", resolved.title)));
                        }
                        st.emit_snapshot(tx);
                    } else {
                        // Guest resolved incoming STREAM_META link
                        if st.external_link_url.as_deref() == Some(canonical_url.as_str()) {
                            st.local_fp = Some(fp.clone());
                            st.status_banner = None;
                            st.phase = JamPhaseView::InSession;
                            if let Ok(p) = encode_cbor(&fp) {
                                let f = st.make_frame(JamFrameType::FILE_FP, p);
                                let host = st.host_uid.clone();
                                st.send_encrypted_to(&host, &f);
                            }
                            if let Ok(p) = encode_cbor(&StreamReadyPayload {
                                stream_id: String::new(),
                                buffered_bytes: 0,
                                buffered_ms: 0,
                                ready: true,
                            }) {
                                let f = st.make_frame(JamFrameType::STREAM_READY, p);
                                let host = st.host_uid.clone();
                                st.send_encrypted_to(&host, &f);
                            }
                            let _ = tx.send(JamEvent::LinkStreamReady(resolved));
                            st.emit_snapshot(tx);
                        }
                    }
                }
            }
        }
        JamCmd::ShareSubtitle { file_name, content } => {
            if !st.active
                || file_name.trim().is_empty()
                || content.is_empty()
                || content.len() > MAX_SUBTITLE_SHARE_BYTES
            {
                return;
            }
            if let Ok(p) = encode_cbor(&SubtitleSharePayload {
                file_name: file_name.clone(),
                content,
            }) {
                let f = st.make_frame(JamFrameType::SUBTITLE_SHARE, p);
                if st.is_host {
                    st.broadcast_encrypted(&f);
                } else {
                    let h = st.host_uid.clone();
                    st.send_encrypted_to(&h, &f);
                }
                let _ = tx.send(JamEvent::Toast(format!("Shared subtitles: {file_name}")));
            }
        }
        JamCmd::ForceResync => {
            if !st.active {
                return;
            }
            if st.is_host {
                st.broadcast_host_state(
                    None,
                    st.host_pos_ms,
                    st.host_playing && !st.paused_by_buffering,
                );
                st.emit_snapshot(tx);
                let _ = tx.send(JamEvent::Toast("Broadcast sync pulse to room".into()));
            } else {
                st.clock_sync.reset_burst_keep_synced();
                st.drift_ctrl = DriftController::default();
                st.last_seek_at = None;
                st.last_applied_playing = None;
                st.last_applied_rate = None;
                if let Some(state) = st.last_known_host_state.clone() {
                    let expected = if st.clock_sync.is_synced {
                        DriftController::expected_position_ms(
                            &state,
                            st.clock_sync.local_to_host_ms(st.now_ms()),
                        )
                    } else {
                        state.position_ms.max(0)
                    };
                    st.emit_apply_seek(tx, expected, true);
                    st.emit_apply_rate(tx, state.rate);
                    st.emit_apply_playing(tx, state.playing && state.waiting_for_name.is_none());
                }
                st.emit_snapshot(tx);
                let _ = tx.send(JamEvent::Toast("Re-syncing with host…".into()));
            }
        }
        JamCmd::SetPauseOnBuffer(enabled) => {
            if st.is_host {
                st.pause_on_buffer = enabled;
                if !enabled && st.paused_by_buffering {
                    st.paused_by_buffering = false;
                    st.waiting_for = None;
                    if st.resume_after_buffer {
                        st.resume_after_buffer = false;
                        st.host_playing = true;
                        st.host_override_until = Some(Instant::now() + Duration::from_millis(500));
                        let _ = tx.send(JamEvent::ApplyPlay);
                        st.broadcast_host_state(None, st.host_pos_ms, true);
                    } else {
                        st.broadcast_host_state(None, st.host_pos_ms, st.host_playing);
                    }
                }
                st.emit_snapshot(tx);
            }
        }
        JamCmd::SetTightSync(tight) => {
            st.drift_ctrl.tight_sync = tight;
        }
        JamCmd::HostSyncInitial {
            pos_ms,
            playing,
            rate,
        } => {
            if st.is_host {
                st.host_pos_ms = pos_ms.max(0);
                st.host_pos_updated_at = Some(Instant::now());
                st.host_playing = playing;
                st.host_rate = rate.clamp(0.25, 4.0);
                st.host_override_until = Some(Instant::now() + Duration::from_millis(400));
                st.emit_snapshot(tx);
            }
        }
        JamCmd::SetControlMode(mode) => {
            if st.is_host {
                st.control_manually_set = true;
                st.control_mode = mode;
                st.broadcast_host_state(None, st.host_pos_ms, st.host_playing);
                st.emit_snapshot(tx);
            }
        }
        JamCmd::SetPeerControl { peer_id, allowed } => {
            if st.is_host && peer_id != st.local_uid {
                if let Some(p) = st.participants.iter_mut().find(|x| x.id == peer_id) {
                    p.can_control = allowed;
                }
                st.broadcast_host_state(None, st.host_pos_ms, st.host_playing);
                st.emit_snapshot(tx);
            }
        }
        JamCmd::SetAllowViewerVideoChange(allowed) => {
            if st.is_host && st.allow_viewer_video_change != allowed {
                st.allow_viewer_video_change = allowed;
                st.broadcast_host_state(None, st.host_pos_ms, st.host_playing);
                st.emit_snapshot(tx);
            }
        }
        JamCmd::StartReadyCheck => {
            if st.is_host {
                let p = st.live_host_pos_ms();
                st.start_ready_check_host(p);
                st.emit_snapshot(tx);
            }
        }
        JamCmd::RespondReadyCheck(ready) => {
            if let Some(mut rc) = st.ready_check.clone() {
                if rc.active {
                    let uid = st.local_uid.clone();
                    if ready {
                        if !rc.ready_peer_ids.contains(&uid) {
                            rc.ready_peer_ids.push(uid.clone());
                        }
                    } else {
                        rc.ready_peer_ids.retain(|id| id != &uid);
                    }
                    if st.is_host {
                        st.ready_check = Some(rc.clone());
                        if st.all_ready_for_check(&rc) {
                            st.begin_ready_countdown_host();
                        } else if let Ok(p) = encode_cbor(&rc) {
                            let f = st.make_frame(JamFrameType::READY_CHECK, p);
                            st.broadcast_encrypted(&f);
                        }
                    } else {
                        st.ready_check = Some(rc.clone());
                        if let Ok(p) = encode_cbor(&ReadyAckPayload {
                            check_id: rc.check_id,
                            participant_id: uid,
                            ready,
                        }) {
                            let f = st.make_frame(JamFrameType::READY_ACK, p);
                            let h = st.host_uid.clone();
                            st.send_encrypted_to(&h, &f);
                        }
                    }
                    st.emit_snapshot(tx);
                }
            }
        }
        JamCmd::ForceReadyCheckStart => {
            if st.is_host {
                let can_force = st
                    .ready_check
                    .as_ref()
                    .is_some_and(|rc| rc.active && st.now_ms() >= rc.deadline_host_ms);
                if can_force {
                    st.begin_ready_countdown_host();
                    st.emit_snapshot(tx);
                }
            }
        }
        JamCmd::ReqPlay(pos_ms) => {
            let p = pos_ms.max(0);
            if st.is_host {
                if !st.host_playing
                    && !st.paused_by_buffering
                    && st.scheduled_play_at.is_none()
                    && st.participants.len() > 1
                    && st.ready_check.is_none()
                {
                    st.start_ready_check_host(p);
                    st.emit_snapshot(tx);
                    return;
                }
                let sched_ms = st.now_ms() + 180;
                st.scheduled_play_at = Some(Instant::now() + Duration::from_millis(180));
                st.scheduled_play_pos = p;
                st.host_playing = true;
                if !st.draw_strokes.is_empty() {
                    st.draw_strokes.clear();
                    let clr = st.make_frame(JamFrameType::DRAW_CLEAR, Vec::new());
                    st.broadcast_encrypted(&clr);
                }
                st.host_pos_ms = p;
                st.host_pos_updated_at = Some(Instant::now());
                st.paused_by_buffering = false;
                st.resume_after_buffer = false;
                st.waiting_for = None;
                st.host_override_until = Some(Instant::now() + Duration::from_millis(600));
                st.broadcast_host_state(Some(sched_ms), p, true);
                st.emit_snapshot(tx);
            } else if st.can_local_control() {
                let f = st.make_frame(JamFrameType::REQ_PLAY, Vec::new());
                let h = st.host_uid.clone();
                st.send_encrypted_to(&h, &f);
            }
        }
        JamCmd::ReqPause(pos_ms) => {
            let p = pos_ms.max(0);
            if st.is_host {
                st.ready_check = None;
                st.countdown_start_host_ms = None;
                st.scheduled_play_at = None;
                st.host_playing = false;
                st.host_pos_ms = p;
                st.host_pos_updated_at = Some(Instant::now());
                st.paused_by_buffering = false;
                st.resume_after_buffer = false;
                st.waiting_for = None;
                st.host_override_until = Some(Instant::now() + Duration::from_millis(500));
                let _ = tx.send(JamEvent::ApplyPause);
                st.broadcast_host_state(None, p, false);
                st.emit_snapshot(tx);
            } else if st.can_local_control() {
                let f = st.make_frame(JamFrameType::REQ_PAUSE, Vec::new());
                let h = st.host_uid.clone();
                st.send_encrypted_to(&h, &f);
            }
        }
        JamCmd::ReqSeek(pos_ms) => {
            let clamped = pos_ms.max(0);
            if st.is_host {
                st.host_pos_ms = clamped;
                st.host_pos_updated_at = Some(Instant::now());
                if st.scheduled_play_at.is_some() {
                    st.scheduled_play_pos = clamped;
                }
                st.host_override_until = Some(Instant::now() + Duration::from_millis(600));
                let _ = tx.send(JamEvent::ApplySeek(clamped));
                let sched = st.scheduled_play_at.map(|_| st.now_ms() + 120);
                st.broadcast_host_state(sched, clamped, st.host_playing && !st.paused_by_buffering);
                st.emit_snapshot(tx);
            } else if st.can_local_control() {
                if let Ok(p) = encode_cbor(&ReqSeekPayload {
                    position_ms: clamped,
                }) {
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
                st.host_override_until = Some(Instant::now() + Duration::from_millis(500));
                let _ = tx.send(JamEvent::ApplyRate(r));
                st.broadcast_host_state(
                    None,
                    st.host_pos_ms,
                    st.host_playing && !st.paused_by_buffering && st.scheduled_play_at.is_none(),
                );
                st.emit_snapshot(tx);
            } else if st.can_local_control() {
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
                let ty = if buf {
                    JamFrameType::BUFFERING
                } else {
                    JamFrameType::READY
                };
                let f = st.make_frame(ty, Vec::new());
                let h = st.host_uid.clone();
                st.send_encrypted_to(&h, &f);
            }
        }
        JamCmd::UpdateHostPlayback {
            playing,
            pos_ms,
            rate,
        } => {
            if st.is_host {
                let locked = st.scheduled_play_at.is_some()
                    || st.paused_by_buffering
                    || st.host_override_until.is_some_and(|u| Instant::now() < u);
                if !locked {
                    st.host_playing = playing;
                    if playing && !st.draw_strokes.is_empty() {
                        st.draw_strokes.clear();
                        let clr = st.make_frame(JamFrameType::DRAW_CLEAR, Vec::new());
                        st.broadcast_encrypted(&clr);
                        st.emit_snapshot(tx);
                    }
                    st.host_pos_ms = pos_ms.max(0);
                    st.host_pos_updated_at = Some(Instant::now());
                    st.host_rate = rate.clamp(0.25, 4.0);
                }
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
            let now_epoch = epoch_now_ms();
            st.seen_chats.insert(msg_id.clone());
            let _ = tx.send(JamEvent::Chat(JamChatItem {
                id: msg_id.clone(),
                sender_id: st.local_uid.clone(),
                sender_name: st.local_name.clone(),
                text: text.clone(),
                sent_at_ms: now_epoch,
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
            let pos_ms = st.live_room_pos_ms().max(0);
            st.seen_reactions.insert(rid);
            if !st.pinned_reactions.iter().any(|r| r.id == rid) {
                st.pinned_reactions.push(JamPinnedReactionItem {
                    id: rid,
                    sender_name: st.local_name.clone(),
                    symbol: clean.clone(),
                    position_ms: pos_ms,
                });
                if st.pinned_reactions.len() > 64 {
                    let excess = st.pinned_reactions.len() - 64;
                    st.pinned_reactions.drain(..excess);
                }
            }
            let _ = tx.send(JamEvent::Reaction(JamFloatingReactionItem {
                id: rid,
                sender_name: st.local_name.clone(),
                symbol: clean.clone(),
                position_ms: Some(pos_ms),
                created_at: Instant::now(),
            }));
            if let Ok(p) = encode_cbor(&ReactPayload {
                reaction_id: rid,
                sender_id: st.local_uid.clone(),
                sender_name: st.local_name.clone(),
                symbol: clean,
                position_ms: Some(pos_ms),
            }) {
                let f = st.make_frame(JamFrameType::REACT, p);
                if st.is_host {
                    st.broadcast_encrypted(&f);
                } else {
                    let h = st.host_uid.clone();
                    st.send_encrypted_to(&h, &f);
                }
            }
            st.emit_snapshot(tx);
        }
        JamCmd::ReplayPinnedReaction(reaction_id) => {
            if let Some(pin) = st
                .pinned_reactions
                .iter()
                .find(|r| r.id == reaction_id)
                .cloned()
            {
                st.replay_counter += 1;
                let replay_id =
                    -(((st.now_ms().max(0) & 0x7FFF_FFFF) << 12) | (st.replay_counter & 0xFFF));
                let _ = tx.send(JamEvent::Reaction(JamFloatingReactionItem {
                    id: replay_id,
                    sender_name: pin.sender_name,
                    symbol: pin.symbol,
                    position_ms: Some(pin.position_ms),
                    created_at: Instant::now(),
                }));
            }
        }
        JamCmd::AddQueueItem {
            item_id,
            path,
            title,
            duration_ms,
            playback_mode,
        } => {
            let clean_title: String = title.trim().chars().take(120).collect();
            if clean_title.is_empty() || !st.can_peer_add_queue(&st.local_uid) {
                return;
            }
            if let Some(p) = path {
                st.queue_local_paths.insert(item_id.clone(), p);
            }
            let op = QueueOpPayload {
                op: JamQueueOpKind::ADD,
                item_id,
                title: clean_title,
                duration_ms: duration_ms.max(0),
                playback_mode,
                can_members_add: st.queue_allow_members,
                external_url: String::new(),
            };
            if st.is_host {
                let uid = st.local_uid.clone();
                let name = st.local_name.clone();
                st.apply_host_queue_op(&uid, &name, op, tx);
            } else if let Ok(p) = encode_cbor(&op) {
                let f = st.make_frame(JamFrameType::QUEUE_OP, p);
                let h = st.host_uid.clone();
                st.send_encrypted_to(&h, &f);
            }
        }
        JamCmd::UpvoteQueueItem(item_id) => {
            let op = QueueOpPayload {
                op: JamQueueOpKind::UPVOTE,
                item_id,
                title: String::new(),
                duration_ms: 0,
                playback_mode: JamQueuePlaybackMode::MODE_A,
                can_members_add: st.queue_allow_members,
                external_url: String::new(),
            };
            if st.is_host {
                let uid = st.local_uid.clone();
                let name = st.local_name.clone();
                st.apply_host_queue_op(&uid, &name, op, tx);
            } else if let Ok(p) = encode_cbor(&op) {
                let f = st.make_frame(JamFrameType::QUEUE_OP, p);
                let h = st.host_uid.clone();
                st.send_encrypted_to(&h, &f);
            }
        }
        JamCmd::RemoveQueueItem(item_id) => {
            st.queue_local_paths.remove(&item_id);
            let op = QueueOpPayload {
                op: JamQueueOpKind::REMOVE,
                item_id,
                title: String::new(),
                duration_ms: 0,
                playback_mode: JamQueuePlaybackMode::MODE_A,
                can_members_add: st.queue_allow_members,
                external_url: String::new(),
            };
            if st.is_host {
                let uid = st.local_uid.clone();
                let name = st.local_name.clone();
                st.apply_host_queue_op(&uid, &name, op, tx);
            } else if let Ok(p) = encode_cbor(&op) {
                let f = st.make_frame(JamFrameType::QUEUE_OP, p);
                let h = st.host_uid.clone();
                st.send_encrypted_to(&h, &f);
            }
        }
        JamCmd::SetQueueItemMode {
            item_id,
            playback_mode,
        } => {
            if !st.can_peer_add_queue(&st.local_uid) {
                return;
            }
            let op = QueueOpPayload {
                op: JamQueueOpKind::SET_MODE,
                item_id,
                title: String::new(),
                duration_ms: 0,
                playback_mode,
                can_members_add: st.queue_allow_members,
                external_url: String::new(),
            };
            if st.is_host {
                let uid = st.local_uid.clone();
                let name = st.local_name.clone();
                st.apply_host_queue_op(&uid, &name, op, tx);
            } else if let Ok(p) = encode_cbor(&op) {
                let f = st.make_frame(JamFrameType::QUEUE_OP, p);
                let h = st.host_uid.clone();
                st.send_encrypted_to(&h, &f);
            }
        }
        JamCmd::SetQueueAllowMembers(allowed) => {
            if !st.is_host {
                return;
            }
            let uid = st.local_uid.clone();
            let name = st.local_name.clone();
            st.apply_host_queue_op(
                &uid,
                &name,
                QueueOpPayload {
                    op: JamQueueOpKind::SET_PERMISSION,
                    item_id: String::new(),
                    title: String::new(),
                    duration_ms: 0,
                    playback_mode: JamQueuePlaybackMode::MODE_A,
                    can_members_add: allowed,
                    external_url: String::new(),
                },
                tx,
            );
        }
        JamCmd::AdvanceQueue(mode_override) => {
            if !st.is_host || st.queue_items.is_empty() {
                return;
            }
            let mut top = st.queue_items.remove(0);
            if let Some(m) = mode_override {
                top.playback_mode = m;
            }
            st.queue_seq += 1;
            st.broadcast_queue_state();
            let local_path = st.queue_local_paths.remove(&top.item_id);
            let _ = tx.send(JamEvent::QueueItemStarted {
                item: top,
                local_path,
            });
            st.emit_snapshot(tx);
        }
        JamCmd::SendDrawStroke {
            stroke_id,
            color_idx,
            points,
        } => {
            if st.is_host && !st.host_playing {
                let raw = DrawStrokePayload {
                    stroke_id,
                    sender_id: st.local_uid.clone(),
                    color_idx,
                    stroke_dp: DRAW_STROKE_DP,
                    points,
                };
                if let Some(clean) = sanitize_draw_stroke(raw, &st.local_uid) {
                    upsert_draw_stroke(&mut st.draw_strokes, clean.clone());
                    if let Ok(p) = encode_cbor(&clean) {
                        let f = st.make_frame(JamFrameType::DRAW_STROKE, p);
                        st.broadcast_encrypted(&f);
                    }
                    st.emit_snapshot(tx);
                }
            }
        }
        JamCmd::ClearDrawStrokes => {
            if st.is_host && !st.draw_strokes.is_empty() {
                st.draw_strokes.clear();
                let f = st.make_frame(JamFrameType::DRAW_CLEAR, Vec::new());
                st.broadcast_encrypted(&f);
                st.emit_snapshot(tx);
            }
        }
        JamCmd::SetVoiceTalking(speaking) => {
            st.set_voice_talking(speaking, tx);
        }
        JamCmd::SetVoiceOpenMic(open_mic) => {
            st.voice_open_mic = open_mic;
            if !open_mic && st.local_voice_speaking {
                st.set_voice_talking(false, tx);
            } else if open_mic && !st.local_voice_speaking {
                st.set_voice_talking(true, tx);
            } else {
                st.emit_snapshot(tx);
            }
        }
        JamCmd::SetPeerVoiceMuted { peer_id, muted } => {
            if peer_id != st.local_uid {
                if muted {
                    st.muted_voice_peer_ids.insert(peer_id.clone());
                } else {
                    st.muted_voice_peer_ids.remove(&peer_id);
                }
                if let Some(wrtc) = &mut st.webrtc_transport {
                    wrtc.set_peer_voice_muted(&peer_id, muted);
                }
                st.emit_snapshot(tx);
            }
        }
        JamCmd::ScheduleWatchParty {
            friends,
            display_name,
            video_title,
            scheduled_start_epoch_ms,
        } => {
            if friends.is_empty() {
                return;
            }
            let now_ms = SystemTime::now()
                .duration_since(UNIX_EPOCH)
                .map(|d| d.as_millis() as i64)
                .unwrap_or(0);
            let Some(trigger_ms) = scheduled_reminder_trigger_ms(scheduled_start_epoch_ms, now_ms)
            else {
                let _ = tx.send(JamEvent::Toast(
                    "Choose a future time for the party.".into(),
                ));
                return;
            };
            let party_id = format!("sp-{now_ms}");
            let clean_title: String = video_title.trim().chars().take(120).collect();
            let clean_name = if display_name.trim().is_empty() {
                "Host".to_string()
            } else {
                display_name.trim().chars().take(32).collect()
            };
            if st.ensure_signed_in().is_ok() {
                if let Ok(kp) = st.identity.to_keypair() {
                    for f in friends.into_iter().filter(|f| !f.blocked).take(MAX_GUESTS) {
                        let sched = ScheduledPartyPayload {
                            party_id: party_id.clone(),
                            host_uid: st.local_uid.clone(),
                            host_ed_pub_hex: st.identity.ed_pub_hex.clone(),
                            host_x_pub_hex: st.identity.x_pub_hex.clone(),
                            host_name: clean_name.clone(),
                            video_title: clean_title.clone(),
                            scheduled_start_epoch_ms,
                            ts_ms: now_ms,
                            nonce_hex: generate_nonce_hex(),
                        };
                        if let Ok(inner) = encode_cbor(&sched) {
                            let frame = JamFrame {
                                v: 1,
                                seq: 1,
                                frame_type: JamFrameType::SCHEDULED_INVITE,
                                sent_at: now_ms,
                                payload: inner,
                            };
                            if let (Ok(frame_bytes), Ok(friend_x)) =
                                (encode_cbor(&frame), hex_decode(&f.x_pub_hex))
                            {
                                if let Ok(sealed) =
                                    seal_invite(kp.ed_priv.clone(), friend_x, frame_bytes)
                                {
                                    let _ = st.invoke_fn_raw(
                                        "send-invite",
                                        serde_json::json!({
                                            "toMailbox": f.mailbox_id,
                                            "ciphertext": B64.encode(sealed)
                                        }),
                                    );
                                }
                            }
                        }
                    }
                }
            }
            let _ = tx.send(JamEvent::ScheduledPartyAdded(ScheduledWatchPartyDesktop {
                party_id,
                host_name: clean_name,
                video_title: if clean_title.is_empty() {
                    "Watch party".into()
                } else {
                    clean_title
                },
                scheduled_start_epoch_ms,
                reminder_trigger_ms: trigger_ms,
                reminder_fired: false,
            }));
            let _ = tx.send(JamEvent::Toast(
                "Watch party scheduled (10-minute reminder set)".into(),
            ));
        }
        JamCmd::SetPresenceEnabled(enabled) => {
            st.presence_enabled = enabled;
            if enabled {
                st.last_presence_heartbeat = None;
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
                    st.known_friends
                        .insert(f.ed_pub_hex.to_ascii_lowercase(), f.clone());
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
        JamCmd::PublishResumeSync {
            path,
            pos_ms,
            dur_ms,
        } => {
            if let Ok(fp) = compute_file_fingerprint(&path, dur_ms) {
                if st.ensure_signed_in().is_ok() {
                    let now_ms = SystemTime::now()
                        .duration_since(UNIX_EPOCH)
                        .map(|d| d.as_millis() as i64)
                        .unwrap_or(0);
                    let friends: Vec<DesktopFriend> = st.known_friends.values().cloned().collect();
                    for (mailbox_id, sealed) in build_sealed_resume_sync_packets(
                        &st.identity,
                        &friends,
                        &fp.sha256_hex,
                        fp.size_bytes.max(0) as u64,
                        pos_ms,
                        fp.duration_ms,
                        now_ms,
                    ) {
                        let _ = st.invoke_fn_raw(
                            "send-invite",
                            serde_json::json!({
                                "toMailbox": mailbox_id,
                                "ciphertext": B64.encode(sealed)
                            }),
                        );
                    }
                }
            }
        }
        JamCmd::KickPeer(peer_id) => {
            if st.is_host && peer_id != st.local_uid {
                let bye = st.make_frame(JamFrameType::BYE, Vec::new());
                st.send_encrypted_to(&peer_id, &bye);
                if let Some(dt) = &st.direct_transport {
                    dt.remove_peer(&peer_id);
                }
                st.direct_labels.remove(&peer_id);
                st.peer_cryptos.remove(&peer_id);
                st.streaming_guests.remove(&peer_id);
                st.buffering_peers.remove(&peer_id);
                st.participants.retain(|p| p.id != peer_id);
                st.refresh_safety_words();
                st.broadcast_host_state(
                    None,
                    st.host_pos_ms,
                    st.host_playing && !st.paused_by_buffering,
                );
                st.emit_snapshot(tx);
                let _ = tx.send(JamEvent::Toast("Removed participant from Jam".into()));
            }
        }
        JamCmd::Leave => {
            st.reset_session(true);
            st.emit_snapshot(tx);
        }
    }
}

fn send_presence_heartbeats(st: &mut WorkerState) {
    if !st.presence_enabled || st.known_friends.is_empty() {
        return;
    }
    if st.ensure_signed_in().is_err() {
        return;
    }
    let now_ms = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0);
    let friends: Vec<DesktopFriend> = st.known_friends.values().cloned().collect();
    for (mailbox_id, sealed) in
        build_sealed_presence_heartbeats(&st.identity, &friends, st.presence_enabled, now_ms)
    {
        let _ = st.invoke_fn_raw(
            "send-invite",
            serde_json::json!({
                "toMailbox": mailbox_id,
                "ciphertext": B64.encode(sealed)
            }),
        );
    }
}

fn poll_pending_invites(st: &mut WorkerState, tx: &Sender<JamEvent>) {
    if st.ensure_signed_in().is_err() {
        return;
    }
    let Ok(val) = st.invoke_fn_raw("fetch-invite", serde_json::json!({})) else {
        return;
    };
    let Ok(wrap) = serde_json::from_value::<FetchInviteWrap>(val) else {
        return;
    };
    let Some(item) = wrap.invite else { return };
    let (Ok(kp), Ok(sealed)) = (st.identity.to_keypair(), B64.decode(&item.ciphertext)) else {
        return;
    };
    let Ok(opened) = open_invite(kp.x_priv, sealed) else {
        return;
    };
    let auth_ed_hex: String = opened
        .inviter_ed_pub
        .iter()
        .map(|b| format!("{b:02x}"))
        .collect();
    let known = st.known_friends.get(&auth_ed_hex);
    let is_self = auth_ed_hex == st.identity.ed_pub_hex.trim().to_ascii_lowercase();
    if (!is_self && known.is_none()) || known.is_some_and(|f| f.blocked) {
        return;
    }
    let now_ms = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0);
    if let Some(env) = try_parse_and_verify_resume_sync_envelope(
        &opened.payload,
        &auth_ed_hex,
        &mut st.seen_invite_nonces,
        now_ms,
    ) {
        let _ = tx.send(JamEvent::SyncedResumeReceived {
            fp: env.fp,
            pos_ms: env.pos_ms,
            dur_ms: env.dur_ms,
            ts_ms: env.ts_ms,
        });
        return;
    }
    if known.is_none() {
        return;
    }
    if let Ok(frame) = decode_cbor::<JamFrame>(&opened.payload) {
        if frame.frame_type == JamFrameType::SCHEDULED_INVITE {
            if let Ok(sched) = decode_cbor::<ScheduledPartyPayload>(&frame.payload) {
                if validate_scheduled_party_invite(
                    &sched,
                    &auth_ed_hex,
                    &mut st.seen_invite_nonces,
                    now_ms,
                ) {
                    if let Some(trig) =
                        scheduled_reminder_trigger_ms(sched.scheduled_start_epoch_ms, now_ms)
                    {
                        let friend_name = known
                            .map(|f| f.display_name.clone())
                            .filter(|n| !n.trim().is_empty())
                            .unwrap_or(sched.host_name);
                        let _ =
                            tx.send(JamEvent::ScheduledPartyAdded(ScheduledWatchPartyDesktop {
                                party_id: sched.party_id,
                                host_name: friend_name,
                                video_title: sched.video_title,
                                scheduled_start_epoch_ms: sched.scheduled_start_epoch_ms,
                                reminder_trigger_ms: trig,
                                reminder_fired: false,
                            }));
                    }
                }
            }
            return;
        }
        if frame.frame_type == JamFrameType::PRESENCE_HEARTBEAT {
            if let Ok(hb) = decode_cbor::<PresenceHeartbeatPayload>(&frame.payload) {
                if validate_presence_heartbeat(
                    &hb,
                    &auth_ed_hex,
                    &mut st.seen_invite_nonces,
                    now_ms,
                ) {
                    if let Some(f) = known {
                        let _ = tx.send(JamEvent::FriendPresence {
                            friend_id: f.friend_id.clone(),
                            online: hb.online,
                            seen_at_ms: now_ms,
                        });
                    }
                }
            }
            return;
        }
    }
    let Ok(payload) = decode_cbor::<SealedFriendInvitePayload>(&opened.payload) else {
        return;
    };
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
    let added_at_ms = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0);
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

fn start_guest_link_resolve(st: &mut WorkerState, meta: &StreamMetaPayload, tx: &Sender<JamEvent>) {
    let url = meta.external_url.trim().to_string();
    if url.is_empty() {
        return;
    }
    if let Some(srv) = st.stream_server.take() {
        srv.shutdown();
    }
    if let Some(prev) = st.stream_store.take() {
        prev.close();
    }
    st.external_link_url = Some(url.clone());
    st.external_link_platform = if meta.platform_label.trim().is_empty() {
        Some(crate::link_downloader::classify_url(&url).label().into())
    } else {
        Some(meta.platform_label.clone())
    };
    if !meta.title_hint.trim().is_empty() {
        st.virtual_video_title = meta.title_hint.clone();
    }
    st.resolving_link = true;
    st.status_banner = Some(format!(
        "Loading {} link…",
        st.external_link_platform.as_deref().unwrap_or("video")
    ));
    st.emit_snapshot(tx);

    let ua = st.link_user_agent.clone();
    let dname = st.local_name.clone();
    let relay_only = st.relay_only;
    if let Some(cmd_tx) = st.cmd_tx.clone() {
        thread::spawn(move || {
            let result = crate::link_downloader::resolve_link_for_jam(&url, &ua);
            let _ = cmd_tx.send(JamCmd::InternalLinkResolved {
                for_host_start: false,
                for_switch: false,
                display_name: dname,
                relay_only,
                canonical_url: url,
                result,
            });
        });
    } else {
        let result = crate::link_downloader::resolve_link_for_jam(&url, &ua);
        handle_cmd(
            st,
            JamCmd::InternalLinkResolved {
                for_host_start: false,
                for_switch: false,
                display_name: dname,
                relay_only,
                canonical_url: url,
                result,
            },
            tx,
        );
    }
}

fn start_progressive_stream(st: &mut WorkerState, tx: &Sender<JamEvent>) {
    let Some(meta) = st.remote_stream_meta.clone() else {
        return;
    };
    if meta.stream_limit_reached {
        st.phase = JamPhaseView::Error("Host stream limit reached (4 guests max).".into());
        st.emit_snapshot(tx);
        return;
    }
    if meta.stream_id.trim().is_empty() {
        st.phase = JamPhaseView::NeedsVideo;
        st.emit_snapshot(tx);
        return;
    }
    let target = st.mode_b_target_peer();
    if (st.relay_only || st.is_host_path_aead_relay_only()) && !st.has_direct_connection_to(&target)
    {
        if let Some(srv) = st.stream_server.take() {
            srv.shutdown();
        }
        if let Some(prev) = st.stream_store.take() {
            prev.close();
        }
        st.auto_stream_started = false;
        if matches!(st.phase, JamPhaseView::Connecting) && st.local_video_path.is_none() {
            st.phase = JamPhaseView::NeedsVideo;
        }
        let _ = tx.send(JamEvent::Toast(AEAD_RELAY_STREAM_BLOCKED_MSG.into()));
        st.emit_snapshot(tx);
        return;
    }
    if let Some(srv) = st.stream_server.take() {
        srv.shutdown();
    }
    if let Some(prev) = st.stream_store.take() {
        prev.close();
    }
    let ext = Path::new(&meta.title_hint)
        .extension()
        .and_then(|e| e.to_str())
        .map(|e| {
            e.chars()
                .filter(|c| c.is_ascii_alphanumeric())
                .collect::<String>()
        })
        .filter(|e| !e.is_empty())
        .unwrap_or_else(|| "mp4".to_string());
    let chunk_sz = meta.chunk_size_bytes.clamp(16 * 1024, 256 * 1024) as usize;
    let store = DesktopStreamStore::new(
        meta.stream_id.clone(),
        meta.file_size_bytes.max(0) as u64,
        chunk_sz,
    );
    let req_tx = st.stream_req_tx.clone();
    let sid_req = meta.stream_id.clone();
    let Ok(srv) =
        LocalLoopbackStreamServer::start(store.clone(), &ext, &meta.mime_type, move |off, len| {
            let _ = req_tx.send((sid_req.clone(), off, len));
        })
    else {
        st.phase = JamPhaseView::Error("Could not start local stream server.".into());
        st.emit_snapshot(tx);
        return;
    };
    let stream_url = srv.url.clone();
    st.stream_store = Some(store);
    st.stream_server = Some(srv);
    st.stream_written_bytes = 0;
    st.stream_ready_emitted = false;
    st.auto_stream_started = true;
    st.phase = JamPhaseView::InSession;

    // Warm up the first 4 MiB AND tail edge chunks (MP4 moov / MKV Cues) immediately
    // so demuxer probing and seeking start without waiting an extra RTT.
    let total = meta.file_size_bytes.max(0) as u64;
    let warm_chunks = if total > 0 {
        ((4 * 1024 * 1024) / chunk_sz).max(16) as u64
    } else {
        16
    };
    let mut warmed_end = 0u64;
    for i in 0..warm_chunks {
        let off = i * (chunk_sz as u64);
        if total > 0 && off >= total {
            break;
        }
        send_stream_chunk_request(st, &meta.stream_id, off, chunk_sz);
        warmed_end = off.saturating_add(chunk_sz as u64);
    }
    if total > warmed_end {
        let total_chunks = total.div_ceil(chunk_sz as u64);
        let tail_start = total_chunks
            .saturating_sub(2)
            .max(warmed_end / (chunk_sz as u64));
        for idx in tail_start..total_chunks {
            let tail_off = idx * (chunk_sz as u64);
            if tail_off >= warmed_end && tail_off < total {
                send_stream_chunk_request(st, &meta.stream_id, tail_off, chunk_sz);
            }
        }
    }

    let title = if meta.title_hint.trim().is_empty() {
        "Host Stream".to_string()
    } else {
        meta.title_hint
    };
    let _ = tx.send(JamEvent::ModeBStreamReady(stream_url, title));
    st.emit_snapshot(tx);
}

fn send_stream_chunk_request(
    st: &mut WorkerState,
    stream_id: &str,
    offset_bytes: u64,
    length_bytes: usize,
) {
    let target = if st.is_host
        && !st.active_source_peer_id.is_empty()
        && st.active_source_peer_id != st.local_uid
    {
        st.active_source_peer_id.clone()
    } else {
        st.host_uid.clone()
    };
    if let Ok(p) = encode_cbor(&StreamChunkReqPayload {
        stream_id: stream_id.to_string(),
        offset_bytes: offset_bytes as i64,
        length_bytes: length_bytes as i32,
    }) {
        let f = st.make_frame(JamFrameType::STREAM_REQ, p);
        st.send_encrypted_to(&target, &f);
    }
}

fn pump_direct_and_stream_reqs(st: &mut WorkerState, tx: &Sender<JamEvent>) -> bool {
    let mut did_work = false;
    let mut direct_msgs = Vec::new();
    if let Some(rx) = &st.direct_rx {
        while let Ok(m) = rx.try_recv() {
            direct_msgs.push(m);
        }
    }
    if !direct_msgs.is_empty() {
        did_work = true;
    }
    let mut updated_tcp = false;
    let mut updated_udp = false;
    let mut need_snap = false;
    for msg in direct_msgs {
        match msg {
            DirectTransportMsg::Connected { peer_id, label } => {
                st.direct_labels.insert(peer_id, label);
                need_snap = true;
            }
            DirectTransportMsg::Frame { peer_id, cbor } => {
                handle_decrypted_frame(st, &peer_id, &cbor, tx);
            }
            DirectTransportMsg::UpdatedTcpOffer => updated_tcp = true,
            DirectTransportMsg::UpdatedUdpOffer => updated_udp = true,
        }
    }
    if updated_tcp {
        if let Some(offer) = st
            .direct_transport
            .as_ref()
            .and_then(|d| d.build_tcp_offer())
        {
            if let Ok(p) = encode_cbor(&offer) {
                let f = st.make_frame(JamFrameType::DIRECT_OFFER, p);
                st.broadcast_encrypted(&f);
            }
        }
    }
    if updated_udp {
        if let Some(offer) = st
            .direct_transport
            .as_ref()
            .and_then(|d| d.build_udp_offer())
        {
            if let Ok(p) = encode_cbor(&offer) {
                let f = st.make_frame(JamFrameType::UDP_OFFER, p);
                st.broadcast_encrypted(&f);
            }
        }
    }
    if need_snap {
        st.emit_snapshot(tx);
    }

    let mut reqs = Vec::new();
    while let Ok(r) = st.stream_req_rx.try_recv() {
        reqs.push(r);
    }
    if !reqs.is_empty() {
        did_work = true;
    }
    for (sid, off, len) in reqs {
        send_stream_chunk_request(st, &sid, off, len);
    }

    let mut host_results = Vec::new();
    if let Some(rx) = &st.host_read_rx {
        while let Ok(r) = rx.try_recv() {
            host_results.push(r);
        }
    }
    if !host_results.is_empty() {
        did_work = true;
    }
    let expected_sid = if st.active_stream_id.is_empty() {
        st.nameplate.clone()
    } else {
        st.active_stream_id.clone()
    };
    for res in host_results {
        if res.stream_id != expected_sid || st.local_video_path.is_none() {
            continue;
        }
        if let Ok(p) = encode_cbor(&StreamChunkDataPayload {
            stream_id: res.stream_id,
            offset_bytes: res.offset_bytes,
            data: res.data,
            eof: res.eof,
        }) {
            let f = st.make_frame(JamFrameType::STREAM_DATA, p);
            st.send_encrypted_to(&res.peer_id, &f);
        }
    }

    if let Some(wrtc) = st.webrtc_transport.as_mut() {
        let evs = wrtc.pump();
        if !evs.is_empty() {
            did_work = true;
        }
        for ev in evs {
            match ev {
                DesktopWebRtcEvent::SendSignal {
                    peer_id,
                    aead_bytes,
                } => {
                    let pkt = SignalingPacket {
                        kind: "AEAD_SIGNAL".into(),
                        from_uid: st.local_uid.clone(),
                        to_uid: peer_id.clone(),
                        data_b64: B64.encode(&aead_bytes),
                    };
                    let np = st
                        .peer_topics
                        .get(&peer_id)
                        .cloned()
                        .unwrap_or_else(|| st.nameplate.clone());
                    st.broadcast_sig(&np, &pkt);
                }
                DesktopWebRtcEvent::Connected { peer_id, kind } => {
                    let lbl = if kind == JamConnectionKind::WebRtcTurn {
                        "E2EE WebRTC TURN"
                    } else {
                        "E2EE WebRTC P2P"
                    };
                    st.direct_labels
                        .entry(peer_id)
                        .or_insert_with(|| lbl.into());
                    st.emit_snapshot(tx);
                }
                DesktopWebRtcEvent::Disconnected { peer_id } => {
                    st.direct_labels.remove(&peer_id);
                    if !st.is_host && peer_id == st.host_uid {
                        st.host_disconnected_at.get_or_insert_with(Instant::now);
                    }
                    st.emit_snapshot(tx);
                }
                DesktopWebRtcEvent::Frame { peer_id, cbor } => {
                    handle_decrypted_frame(st, &peer_id, &cbor, tx);
                }
                DesktopWebRtcEvent::AudioFrame { .. } => {}
            }
        }
    }
    did_work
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
    let mut ws_dropped = false;
    if let Some(ws) = st.ws.as_mut() {
        loop {
            match ws.read() {
                Ok(WsMessage::Text(txt)) => incoming_texts.push(txt.to_string()),
                Ok(WsMessage::Ping(p)) => {
                    let _ = ws.send(WsMessage::Pong(p));
                }
                Ok(_) => {}
                Err(tungstenite::Error::Io(ref e))
                    if e.kind() == std::io::ErrorKind::WouldBlock =>
                {
                    break
                }
                Err(_) => {
                    ws_dropped = true;
                    break;
                }
            }
        }
    }
    if ws_dropped {
        st.ws = None;
        if st.active {
            st.ws_disconnected_since.get_or_insert_with(Instant::now);
            st.ws_last_reconnect_try = None;
            st.status_banner = Some(RECONNECTING_STATUS_MSG.into());
            st.emit_snapshot(tx);
        }
    }

    for txt in incoming_texts {
        let Ok(val) = serde_json::from_str::<serde_json::Value>(&txt) else {
            continue;
        };
        let event_name = val.get("event").and_then(|e| e.as_str()).unwrap_or("");
        let topic = val.get("topic").and_then(|t| t.as_str()).unwrap_or("");
        if event_name == "phx_reply" && topic.starts_with("realtime:jam:") {
            if val
                .get("payload")
                .and_then(|p| p.get("status"))
                .and_then(|s| s.as_str())
                == Some("ok")
            {
                st.confirmed_topics.insert(topic.to_string());
                if let Some(queued) = st.pending_sig_by_topic.remove(topic) {
                    for pkt in queued {
                        st.broadcast_sig_raw(topic, &pkt);
                    }
                }
            }
            continue;
        }
        if event_name != "broadcast" {
            continue;
        }
        let topic_np = topic
            .strip_prefix("realtime:jam:")
            .unwrap_or(&st.nameplate)
            .to_string();
        let Some(pkt_val) = val.get("payload").and_then(|p| p.get("payload")) else {
            continue;
        };
        let Ok(pkt) = serde_json::from_value::<SignalingPacket>(pkt_val.clone()) else {
            continue;
        };
        if pkt.from_uid == st.local_uid {
            continue;
        }
        handle_signaling_packet(st, &topic_np, pkt, tx);
    }
}

fn handle_signaling_packet(
    st: &mut WorkerState,
    np: &str,
    pkt: SignalingPacket,
    tx: &Sender<JamEvent>,
) {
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
                let sec = st
                    .channel_secrets
                    .get(np)
                    .cloned()
                    .unwrap_or_else(|| st.secret.clone());
                let Ok(pake) = Spake2Session::new(np.to_string(), sec, JamRole::Host) else {
                    return;
                };
                let Ok(out_msg) = pake.outbound_message() else {
                    return;
                };
                let Ok(peer_bytes) = B64.decode(&pkt.data_b64) else {
                    return;
                };
                let Ok(mac) = pake.process_peer_message(peer_bytes) else {
                    return;
                };
                st.pending_host_pakes
                    .insert(pkt.from_uid.clone(), (np.to_string(), pake));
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
                let Some((_, pake)) = st.pending_host_pakes.remove(&pkt.from_uid) else {
                    return;
                };
                let Ok(mac) = B64.decode(&pkt.data_b64) else {
                    return;
                };
                match pake.verify_peer_confirmation(mac) {
                    Ok(crypto) => {
                        st.peer_cryptos.insert(pkt.from_uid.clone(), crypto.clone());
                        st.peer_topics.insert(pkt.from_uid.clone(), np.to_string());
                        st.register_webrtc_peer(&pkt.from_uid, crypto);
                        st.refresh_safety_words();
                        st.send_hello_and_fp(&pkt.from_uid);
                        st.emit_snapshot(tx);
                    }
                    Err(_) => {
                        let _ = st.invoke_fn_raw(
                            "report-failure",
                            serde_json::json!({ "nameplate": np }),
                        );
                        let _ = tx.send(JamEvent::Toast("Someone tried a wrong Jam code".into()));
                    }
                }
            }
            "NOISE_KK_1" if pkt.to_uid == st.local_uid => {
                let Some(friend) = st.expected_noise_friends.get(np).cloned() else {
                    return;
                };
                if friend.blocked {
                    return;
                }
                let Ok(kp) = st.identity.to_keypair() else {
                    return;
                };
                let Ok(friend_x) = hex_decode(&friend.x_pub_hex) else {
                    return;
                };
                let Ok(noise) = NoiseKkSession::new_responder(
                    kp.x_priv,
                    friend_x,
                    np.to_string(),
                    JamRole::Host,
                ) else {
                    return;
                };
                let Ok(msg1) = B64.decode(&pkt.data_b64) else {
                    return;
                };
                if noise.read_handshake_message(msg1).is_err() {
                    return;
                }
                let Ok(msg2) = noise.write_handshake_message() else {
                    return;
                };
                let Ok(crypto) = noise.finish() else { return };
                st.peer_cryptos.insert(pkt.from_uid.clone(), crypto.clone());
                st.peer_topics.insert(pkt.from_uid.clone(), np.to_string());
                st.register_webrtc_peer(&pkt.from_uid, crypto);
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
                let Ok(raw) = B64.decode(&pkt.data_b64) else {
                    return;
                };
                if raw.len() > MAX_AEAD_FRAME_BYTES {
                    return;
                }
                let Some(crypto) = st.peer_cryptos.get(&pkt.from_uid).cloned() else {
                    return;
                };
                if let Ok(dec) = crypto.decrypt_frame(raw) {
                    handle_decrypted_frame_with_origin(st, &pkt.from_uid, &dec.plaintext, true, tx);
                }
            }
            "AEAD_SIGNAL" if pkt.to_uid == st.local_uid => {
                if let Ok(raw) = B64.decode(&pkt.data_b64) {
                    st.ensure_webrtc_transport();
                    if let Some(wrtc) = &mut st.webrtc_transport {
                        wrtc.on_encrypted_signal(&pkt.from_uid, raw);
                    }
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
                let Some(pake) = st.guest_pake.as_ref() else {
                    return;
                };
                let Ok(bytes) = B64.decode(&pkt.data_b64) else {
                    return;
                };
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
                let Some(pake) = st.guest_pake.take() else {
                    return;
                };
                let Ok(mac) = B64.decode(&pkt.data_b64) else {
                    return;
                };
                match pake.verify_peer_confirmation(mac) {
                    Ok(crypto) => {
                        let h = st.host_uid.clone();
                        st.peer_cryptos.insert(h.clone(), crypto.clone());
                        st.peer_topics.insert(h.clone(), np.to_string());
                        st.direct_grace_deadline = if st.relay_only {
                            None
                        } else {
                            Some(Instant::now() + Duration::from_millis(4_500))
                        };
                        st.register_webrtc_peer(&h, crypto);
                        st.refresh_safety_words();
                        st.phase = JamPhaseView::Connecting;
                        st.send_hello_and_fp(&h);
                        st.emit_snapshot(tx);
                    }
                    Err(_) => {
                        let _ = st.invoke_fn_raw(
                            "report-failure",
                            serde_json::json!({ "nameplate": np }),
                        );
                        st.reset_session(false);
                        st.phase = JamPhaseView::Error(
                            "Wrong Jam code. Check with the host and try again.".into(),
                        );
                        st.emit_snapshot(tx);
                    }
                }
            }
            "NOISE_KK_2" if pkt.to_uid == st.local_uid => {
                let Some(noise) = st.guest_noise.take() else {
                    return;
                };
                let Ok(msg2) = B64.decode(&pkt.data_b64) else {
                    return;
                };
                if noise.read_handshake_message(msg2).is_err() {
                    st.reset_session(false);
                    st.phase = JamPhaseView::Error("Friend authentication failed.".into());
                    st.emit_snapshot(tx);
                    return;
                }
                if let Ok(crypto) = noise.finish() {
                    let h = st.host_uid.clone();
                    st.peer_cryptos.insert(h.clone(), crypto.clone());
                    st.peer_topics.insert(h.clone(), np.to_string());
                    st.direct_grace_deadline = if st.relay_only {
                        None
                    } else {
                        Some(Instant::now() + Duration::from_millis(4_500))
                    };
                    st.register_webrtc_peer(&h, crypto);
                    st.refresh_safety_words();
                    st.phase = JamPhaseView::Connecting;
                    st.send_hello_and_fp(&h);
                    st.emit_snapshot(tx);
                }
            }
            "AEAD_RELAY" if pkt.to_uid == st.local_uid => {
                let Ok(raw) = B64.decode(&pkt.data_b64) else {
                    return;
                };
                if raw.len() > MAX_AEAD_FRAME_BYTES {
                    return;
                }
                let Some(crypto) = st.peer_cryptos.get(&pkt.from_uid).cloned() else {
                    return;
                };
                if let Ok(dec) = crypto.decrypt_frame(raw) {
                    handle_decrypted_frame_with_origin(st, &pkt.from_uid, &dec.plaintext, true, tx);
                }
            }
            "AEAD_SIGNAL" if pkt.to_uid == st.local_uid => {
                if let Ok(raw) = B64.decode(&pkt.data_b64) {
                    st.ensure_webrtc_transport();
                    if let Some(wrtc) = &mut st.webrtc_transport {
                        wrtc.on_encrypted_signal(&pkt.from_uid, raw);
                    }
                }
            }
            "HOST_BYE" => {
                st.handle_host_handoff(&pkt.from_uid, tx);
            }
            _ => {}
        }
    }
}

fn handle_decrypted_frame(
    st: &mut WorkerState,
    peer_id: &str,
    cbor_bytes: &[u8],
    tx: &Sender<JamEvent>,
) {
    handle_decrypted_frame_with_origin(st, peer_id, cbor_bytes, false, tx);
}

fn handle_decrypted_frame_with_origin(
    st: &mut WorkerState,
    peer_id: &str,
    cbor_bytes: &[u8],
    from_aead_relay: bool,
    tx: &Sender<JamEvent>,
) {
    st.bytes_in = st.bytes_in.saturating_add(cbor_bytes.len() as u64);
    let Ok(frame) = decode_cbor::<JamFrame>(cbor_bytes) else {
        return;
    };
    if from_aead_relay && !frame_allowed_over_aead_relay(frame.frame_type) {
        return;
    }
    if !st.is_host && peer_id == st.host_uid {
        st.host_disconnected_at = None;
    }
    match frame.frame_type {
        JamFrameType::HELLO => {
            if let Ok(hello) = decode_cbor::<HelloPayload>(&frame.payload) {
                if hello
                    .protocol_major
                    .is_some_and(|major| major != PROTOCOL_VERSION_MAJOR)
                {
                    st.reset_session(false);
                    st.phase = JamPhaseView::Error(VERSION_MISMATCH_MESSAGE.into());
                    st.emit_snapshot(tx);
                    return;
                }
                let ed_key = hello.ed_pub_hex.to_ascii_lowercase();
                let known = st
                    .known_friends
                    .get(&ed_key)
                    .filter(|f| !f.blocked)
                    .cloned();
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
                    if p.friend_save == FriendSaveStatus::None
                        || resolved_friend_save == FriendSaveStatus::MutualSaved
                    {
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
                        can_control: false,
                        catching_up: false,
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
                        if matches!(
                            st.phase,
                            JamPhaseView::FileCheckReady(_, _) | JamPhaseView::NeedsVideo
                        ) {
                            st.phase = JamPhaseView::FileCheckReady(res, diff);
                        }
                    }
                } else {
                    let matched = st.local_fp.as_ref().is_some_and(|l| {
                        compare_fingerprints(l, &fp) != FileMatchResult::MismatchBlocked
                    });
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
                st.allow_viewer_video_change = state.allow_viewer_video_change;
                if !state.active_source_peer_id.is_empty() {
                    st.active_source_peer_id = state.active_source_peer_id.clone();
                }
                st.waiting_for = state.waiting_for_name.clone();
                if state.playing && state.waiting_for_name.is_none() {
                    st.draw_strokes.clear();
                }
                if !state.participants.is_empty() {
                    let prev_map: HashMap<String, JamParticipantView> = st
                        .participants
                        .drain(..)
                        .map(|p| (p.id.clone(), p))
                        .collect();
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
                            friend_save: old
                                .map(|o| o.friend_save)
                                .unwrap_or(FriendSaveStatus::None),
                            can_control: s.can_control,
                            catching_up: s.catching_up,
                        });
                        if s.is_host {
                            st.host_uid = s.id.clone();
                        }
                    }
                }
                if let Some(sched) = state.scheduled_start_host_ms {
                    if state.playing && state.waiting_for_name.is_none() {
                        if (st.follower_pos_ms - state.position_ms).abs() > 350 {
                            st.emit_apply_seek(tx, state.position_ms, true);
                        }
                        let delta = if st.clock_sync.is_synced {
                            st.clock_sync.host_to_local_ms(sched) - st.now_ms()
                        } else {
                            (sched - state.host_time_ms).clamp(0, READY_CHECK_COUNTDOWN_MS + 500)
                        };
                        if delta > 20 {
                            st.follower_scheduled_play_at =
                                Some(Instant::now() + Duration::from_millis(delta as u64));
                            st.emit_apply_playing(tx, false);
                        } else {
                            st.follower_scheduled_play_at = None;
                            st.emit_apply_playing(tx, true);
                        }
                    }
                } else if !state.playing || state.waiting_for_name.is_some() {
                    st.follower_scheduled_play_at = None;
                    st.emit_apply_playing(tx, false);
                    let expected = state.position_ms.max(0);
                    if (st.follower_pos_ms - expected).abs() > 250 {
                        st.emit_apply_seek(tx, expected, false);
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
        JamFrameType::REQ_PLAY if st.is_host && st.can_peer_control(peer_id) => {
            let live_pos = st.live_host_pos_ms();
            let sched_ms = st.now_ms() + 180;
            st.scheduled_play_at = Some(Instant::now() + Duration::from_millis(180));
            st.scheduled_play_pos = live_pos;
            st.host_pos_ms = live_pos;
            st.host_pos_updated_at = Some(Instant::now());
            st.host_playing = true;
            st.paused_by_buffering = false;
            st.resume_after_buffer = false;
            st.waiting_for = None;
            st.host_override_until = Some(Instant::now() + Duration::from_millis(600));
            st.broadcast_host_state(Some(sched_ms), live_pos, true);
            st.emit_snapshot(tx);
        }
        JamFrameType::REQ_PAUSE if st.is_host && st.can_peer_control(peer_id) => {
            let live_pos = st.live_host_pos_ms();
            st.scheduled_play_at = None;
            st.host_playing = false;
            st.host_pos_ms = live_pos;
            st.host_pos_updated_at = Some(Instant::now());
            st.paused_by_buffering = false;
            st.resume_after_buffer = false;
            st.waiting_for = None;
            st.host_override_until = Some(Instant::now() + Duration::from_millis(500));
            let _ = tx.send(JamEvent::ApplyPause);
            st.broadcast_host_state(None, live_pos, false);
            st.emit_snapshot(tx);
        }
        JamFrameType::REQ_SEEK if st.is_host && st.can_peer_control(peer_id) => {
            if let Ok(req) = decode_cbor::<ReqSeekPayload>(&frame.payload) {
                let p = req.position_ms.max(0);
                st.host_pos_ms = p;
                st.host_pos_updated_at = Some(Instant::now());
                if st.scheduled_play_at.is_some() {
                    st.scheduled_play_pos = p;
                }
                st.host_override_until = Some(Instant::now() + Duration::from_millis(600));
                let _ = tx.send(JamEvent::ApplySeek(p));
                st.broadcast_host_state(None, p, st.host_playing && !st.paused_by_buffering);
                st.emit_snapshot(tx);
            }
        }
        JamFrameType::REQ_RATE if st.is_host && st.can_peer_control(peer_id) => {
            if let Ok(req) = decode_cbor::<ReqRatePayload>(&frame.payload) {
                let r = req.rate.clamp(0.25, 4.0);
                let live_pos = st.live_host_pos_ms();
                st.host_pos_ms = live_pos;
                st.host_pos_updated_at = Some(Instant::now());
                st.host_rate = r;
                st.host_override_until = Some(Instant::now() + Duration::from_millis(500));
                let _ = tx.send(JamEvent::ApplyRate(r));
                st.broadcast_host_state(None, live_pos, st.host_playing && !st.paused_by_buffering);
                st.emit_snapshot(tx);
            }
        }
        JamFrameType::REQ_CHANGE_VIDEO
            if st.is_host && st.is_peer_authorized_video_change(peer_id) =>
        {
            if let Ok(mut meta) = decode_cbor::<StreamMetaPayload>(&frame.payload) {
                let is_link = !meta.external_url.trim().is_empty();
                if meta.stream_id.trim().is_empty() && !is_link {
                    return;
                }
                meta.source_peer_id = peer_id.to_string();
                st.host_stream_enabled = false;
                st.host_stream_cache.reset();
                st.local_stream_meta = None;
                st.active_stream_id.clear();
                st.pinned_reactions.clear();
                st.streaming_guests.clear();
                st.proxied_stream_waiters.clear();
                st.active_source_peer_id = peer_id.to_string();
                st.scheduled_play_at = None;
                st.host_playing = false;
                st.host_pos_ms = 0;
                st.waiting_for = None;
                st.paused_by_buffering = false;
                st.resume_after_buffer = false;
                st.buffering_peers.clear();
                st.remote_stream_meta = Some(meta.clone());
                st.broadcast_host_state(None, 0, false);
                if let Ok(meta_bytes) = encode_cbor(&meta) {
                    let others: Vec<String> = st
                        .peer_cryptos
                        .keys()
                        .filter(|k| k.as_str() != peer_id)
                        .cloned()
                        .collect();
                    let out = st.make_frame(JamFrameType::STREAM_META, meta_bytes);
                    for o in others {
                        st.send_encrypted_to(&o, &out);
                    }
                }
                if is_link {
                    start_guest_link_resolve(st, &meta, tx);
                } else {
                    start_progressive_stream(st, tx);
                }
            }
        }
        JamFrameType::BUFFERING if st.is_host => {
            let now = Instant::now();
            let win = Duration::from_millis(SLOW_GUEST_WINDOW_MS as u64);
            if !st.buffering_peers.contains_key(peer_id) {
                let hist = st.stall_history.entry(peer_id.to_string()).or_default();
                while let Some(front) = hist.front() {
                    if now.saturating_duration_since(*front) >= win {
                        hist.pop_front();
                    } else {
                        break;
                    }
                }
                hist.push_back(now);
                let is_slow = hist.len() >= SLOW_GUEST_STALL_LIMIT;
                if let Some(p) = st.participants.iter_mut().find(|x| x.id == peer_id) {
                    p.is_buffering = true;
                    if is_slow && !p.is_host {
                        p.catching_up = true;
                    }
                }
                if !is_slow {
                    st.buffering_peers.insert(peer_id.to_string(), now);
                }
            }
            st.emit_snapshot(tx);
        }
        JamFrameType::READY if st.is_host => {
            st.buffering_peers.remove(peer_id);
            let now = Instant::now();
            let win = Duration::from_millis(SLOW_GUEST_WINDOW_MS as u64);
            let recent = st.stall_history.get(peer_id).map_or(0, |h| {
                h.iter()
                    .filter(|ts| now.saturating_duration_since(**ts) < win)
                    .count()
            });
            if let Some(p) = st.participants.iter_mut().find(|x| x.id == peer_id) {
                p.is_buffering = false;
                if recent < SLOW_GUEST_STALL_LIMIT {
                    p.catching_up = false;
                }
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
                    let sender_id = if chat.sender_id.is_empty() {
                        peer_id.to_string()
                    } else {
                        chat.sender_id.clone()
                    };
                    let _ = tx.send(JamEvent::Chat(JamChatItem {
                        id,
                        sender_id,
                        sender_name: chat.sender_name.clone(),
                        text: chat.text.chars().take(500).collect(),
                        sent_at_ms: epoch_now_ms(),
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
                let rid = if react.reaction_id == 0 {
                    frame.sent_at
                } else {
                    react.reaction_id
                };
                if st.seen_reactions.insert(rid) {
                    let sym: String = react.symbol.chars().take(4).collect();
                    let pos_ms = react.position_ms.map(|p| p.max(0));
                    if let Some(pos) = pos_ms {
                        if !st.pinned_reactions.iter().any(|r| r.id == rid) {
                            st.pinned_reactions.push(JamPinnedReactionItem {
                                id: rid,
                                sender_name: react.sender_name.clone(),
                                symbol: sym.clone(),
                                position_ms: pos,
                            });
                            if st.pinned_reactions.len() > 64 {
                                let excess = st.pinned_reactions.len() - 64;
                                st.pinned_reactions.drain(..excess);
                            }
                        }
                    }
                    let _ = tx.send(JamEvent::Reaction(JamFloatingReactionItem {
                        id: rid,
                        sender_name: react.sender_name.clone(),
                        symbol: sym,
                        position_ms: pos_ms,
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
                    if pos_ms.is_some() {
                        st.emit_snapshot(tx);
                    }
                }
            }
        }
        JamFrameType::FRIEND_SAVE => {
            if let Ok(req) = decode_cbor::<FriendSavePayload>(&frame.payload) {
                st.peer_friend_saves
                    .insert(peer_id.to_string(), req.clone());
                if st.local_friend_saves.contains(peer_id) {
                    if let Some(f) = make_desktop_friend(&req) {
                        let _ = tx.send(JamEvent::FriendSaved(f));
                        update_participant_friend_status(
                            st,
                            peer_id,
                            FriendSaveStatus::MutualSaved,
                        );
                    }
                } else {
                    update_participant_friend_status(st, peer_id, FriendSaveStatus::PeerRequested);
                }
                st.emit_snapshot(tx);
            }
        }
        JamFrameType::DIRECT_OFFER => {
            if !is_direct_transport_allowed(st.relay_only) {
                return;
            }
            if let Ok(offer) = decode_cbor::<DirectOfferPayload>(&frame.payload) {
                st.ensure_direct_transport();
                if let Some(dt) = &st.direct_transport {
                    dt.on_tcp_offer(peer_id, offer, st.is_host);
                }
            }
        }
        JamFrameType::UDP_OFFER => {
            if !is_direct_transport_allowed(st.relay_only) {
                return;
            }
            if let Ok(offer) = decode_cbor::<UdpOfferPayload>(&frame.payload) {
                st.ensure_direct_transport();
                if let Some(dt) = &st.direct_transport {
                    dt.on_udp_offer(peer_id, offer);
                }
            }
        }
        JamFrameType::STREAM_META => {
            if let Ok(meta) = decode_cbor::<StreamMetaPayload>(&frame.payload) {
                let src = if meta.source_peer_id.is_empty() {
                    st.host_uid.clone()
                } else {
                    meta.source_peer_id.clone()
                };
                if st.is_host && (src.is_empty() || src == st.local_uid) {
                    return;
                }
                if !st.local_uid.is_empty() && src == st.local_uid {
                    return;
                }
                let prev_sid = st.remote_stream_meta.as_ref().map(|m| m.stream_id.clone());
                let prev_link = st
                    .remote_stream_meta
                    .as_ref()
                    .map(|m| m.external_url.clone())
                    .unwrap_or_default();
                let new_sid = meta.stream_id.clone();
                let new_link = meta.external_url.trim().to_string();
                let can_auto = !new_sid.trim().is_empty() && !meta.stream_limit_reached;
                let already_watching = st.auto_stream_started
                    || matches!(
                        st.phase,
                        JamPhaseView::InSession | JamPhaseView::FileCheckReady(..)
                    );
                st.host_stream_enabled = false;
                st.host_stream_cache.reset();
                st.streaming_guests.clear();
                st.proxied_stream_waiters.clear();
                st.active_source_peer_id = src;
                st.remote_stream_meta = Some(meta.clone());
                if !new_link.is_empty() {
                    if prev_link != new_link || st.local_fp.is_none() {
                        if let Some(srv) = st.stream_server.take() {
                            srv.shutdown();
                        }
                        if let Some(store) = st.stream_store.take() {
                            store.close();
                        }
                        st.drift_ctrl = DriftController::default();
                        st.follower_scheduled_play_at = None;
                        st.local_video_path = None;
                        st.auto_stream_started = false;
                        start_guest_link_resolve(st, &meta, tx);
                    } else {
                        st.emit_snapshot(tx);
                    }
                } else if already_watching
                    && can_auto
                    && prev_sid.as_deref() != Some(new_sid.as_str())
                {
                    st.external_link_url = None;
                    st.external_link_platform = None;
                    st.drift_ctrl = DriftController::default();
                    st.follower_scheduled_play_at = None;
                    st.local_video_path = None;
                    start_progressive_stream(st, tx);
                } else if can_auto && !st.auto_stream_started && st.local_video_path.is_none() {
                    st.external_link_url = None;
                    st.external_link_platform = None;
                    start_progressive_stream(st, tx);
                } else if !can_auto
                    && st.local_video_path.is_none()
                    && matches!(st.phase, JamPhaseView::Connecting)
                {
                    st.phase = JamPhaseView::NeedsVideo;
                    st.emit_snapshot(tx);
                } else {
                    st.emit_snapshot(tx);
                }
            }
        }
        JamFrameType::STREAM_REQ => {
            if let Ok(req) = decode_cbor::<StreamChunkReqPayload>(&frame.payload) {
                if st.is_host
                    && !st.active_source_peer_id.is_empty()
                    && st.active_source_peer_id != st.local_uid
                {
                    if let Some(meta) = &st.remote_stream_meta {
                        if req.stream_id == meta.stream_id && req.offset_bytes >= 0 {
                            if let Some(cached) = st
                                .stream_store
                                .as_ref()
                                .and_then(|s| s.get_cached_chunk(req.offset_bytes as u64))
                            {
                                let end_off = req.offset_bytes + cached.len() as i64;
                                let eof =
                                    meta.file_size_bytes > 0 && end_off >= meta.file_size_bytes;
                                if let Ok(p) = encode_cbor(&StreamChunkDataPayload {
                                    stream_id: req.stream_id,
                                    offset_bytes: req.offset_bytes,
                                    data: cached,
                                    eof,
                                }) {
                                    let out = st.make_frame(JamFrameType::STREAM_DATA, p);
                                    st.send_encrypted_to(peer_id, &out);
                                }
                            } else {
                                st.proxied_stream_waiters
                                    .entry(req.offset_bytes)
                                    .or_default()
                                    .insert(peer_id.to_string());
                                let src = st.active_source_peer_id.clone();
                                let out =
                                    st.make_frame(JamFrameType::STREAM_REQ, frame.payload.clone());
                                st.send_encrypted_to(&src, &out);
                            }
                        }
                    }
                    return;
                }
                if !st.host_stream_enabled && st.active_source_peer_id != st.local_uid {
                    return;
                }
                let expected_sid = if st.active_stream_id.is_empty() {
                    st.nameplate.as_str()
                } else {
                    st.active_stream_id.as_str()
                };
                if req.stream_id != expected_sid || req.offset_bytes < 0 || req.length_bytes <= 0 {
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
                if let Some(path) = st.local_video_path.clone() {
                    let req_len = (req.length_bytes as usize).min(256 * 1024);
                    if let Some(ref read_tx) = st.host_read_tx {
                        let _ = read_tx.send(HostReadReq {
                            peer_id: peer_id.to_string(),
                            path,
                            stream_id: req.stream_id,
                            offset_bytes: req.offset_bytes as u64,
                            req_len,
                        });
                    } else if let Some((data, eof)) =
                        st.host_stream_cache
                            .read_chunk(&path, req.offset_bytes as u64, req_len)
                    {
                        if let Ok(p) = encode_cbor(&StreamChunkDataPayload {
                            stream_id: req.stream_id,
                            offset_bytes: req.offset_bytes,
                            data,
                            eof,
                        }) {
                            let f = st.make_frame(JamFrameType::STREAM_DATA, p);
                            st.send_encrypted_to(peer_id, &f);
                        }
                    }
                }
            }
        }
        JamFrameType::SUBTITLE_SHARE => {
            if let Ok(sub) = decode_cbor::<SubtitleSharePayload>(&frame.payload) {
                if !sub.file_name.trim().is_empty()
                    && !sub.content.is_empty()
                    && sub.content.len() <= MAX_SUBTITLE_SHARE_BYTES
                {
                    let _ = tx.send(JamEvent::SubtitleReceived {
                        file_name: sub.file_name,
                        content: sub.content,
                    });
                    if st.is_host {
                        let others: Vec<String> = st
                            .peer_cryptos
                            .keys()
                            .filter(|k| k.as_str() != peer_id)
                            .cloned()
                            .collect();
                        let f = st.make_frame(JamFrameType::SUBTITLE_SHARE, frame.payload.clone());
                        for o in others {
                            st.send_encrypted_to(&o, &f);
                        }
                    }
                }
            }
        }
        JamFrameType::STREAM_READY => {
            if !st.is_host {
                if let Ok(ready) = decode_cbor::<StreamReadyPayload>(&frame.payload) {
                    if !ready.ready && st.stream_store.is_some() {
                        st.reset_session(false);
                        st.phase =
                            JamPhaseView::Error("Host stream limit reached (4 guests max).".into());
                        st.emit_snapshot(tx);
                    }
                }
            }
        }
        JamFrameType::STREAM_DATA => {
            if let Ok(chunk) = decode_cbor::<StreamChunkDataPayload>(&frame.payload) {
                if st.is_host {
                    if let Some(waiters) = st.proxied_stream_waiters.remove(&chunk.offset_bytes) {
                        for waiter_id in waiters {
                            let fwd =
                                st.make_frame(JamFrameType::STREAM_DATA, frame.payload.clone());
                            st.send_encrypted_to(&waiter_id, &fwd);
                        }
                    }
                }
                if let Some(store) = &st.stream_store {
                    let off = chunk.offset_bytes.max(0) as u64;
                    store.on_chunk_received(&chunk.stream_id, off, chunk.data, chunk.eof);
                    let buffered = store.buffered_bytes();
                    st.stream_written_bytes = buffered;
                    if !st.is_host
                        && !st.stream_ready_emitted
                        && (buffered >= 512 * 1024 || chunk.eof)
                    {
                        st.stream_ready_emitted = true;
                        if let Ok(p) = encode_cbor(&StreamReadyPayload {
                            stream_id: chunk.stream_id,
                            buffered_bytes: buffered as i64,
                            buffered_ms: 10_000,
                            ready: true,
                        }) {
                            let f = st.make_frame(JamFrameType::STREAM_READY, p);
                            let host = st.host_uid.clone();
                            st.send_encrypted_to(&host, &f);
                        }
                    }
                    st.emit_snapshot(tx);
                }
            }
        }
        JamFrameType::READY_CHECK if !st.is_host => {
            if let Ok(rc) = decode_cbor::<ReadyCheckPayload>(&frame.payload) {
                if rc.active {
                    st.ready_check = Some(rc);
                    st.countdown_start_host_ms = None;
                } else {
                    st.ready_check = None;
                    if let Some(sched) = rc.countdown_start_host_ms {
                        st.countdown_start_host_ms = Some(sched);
                        let delta = if st.clock_sync.is_synced {
                            st.clock_sync.host_to_local_ms(sched) - st.now_ms()
                        } else {
                            (sched - frame.sent_at).clamp(0, READY_CHECK_COUNTDOWN_MS + 500)
                        };
                        if delta > 20 {
                            st.follower_scheduled_play_at =
                                Some(Instant::now() + Duration::from_millis(delta as u64));
                        }
                    }
                }
                st.emit_snapshot(tx);
            }
        }
        JamFrameType::READY_ACK if st.is_host => {
            if let Ok(ack) = decode_cbor::<ReadyAckPayload>(&frame.payload) {
                if let Some(mut rc) = st.ready_check.clone() {
                    if rc.active && rc.check_id == ack.check_id {
                        let pid = if ack.participant_id.is_empty() {
                            peer_id.to_string()
                        } else {
                            ack.participant_id
                        };
                        if ack.ready {
                            if !rc.ready_peer_ids.contains(&pid) {
                                rc.ready_peer_ids.push(pid);
                            }
                        } else {
                            rc.ready_peer_ids.retain(|id| id != &pid);
                        }
                        st.ready_check = Some(rc.clone());
                        if st.all_ready_for_check(&rc) {
                            st.begin_ready_countdown_host();
                        } else if let Ok(p) = encode_cbor(&rc) {
                            let f = st.make_frame(JamFrameType::READY_CHECK, p);
                            st.broadcast_encrypted(&f);
                        }
                        st.emit_snapshot(tx);
                    }
                }
            }
        }
        JamFrameType::QUEUE_STATE if !st.is_host => {
            if let Ok(qs) = decode_cbor::<QueueStatePayload>(&frame.payload) {
                if qs.queue_seq >= st.queue_seq {
                    st.queue_seq = qs.queue_seq;
                    st.queue_items = qs.items;
                    st.queue_allow_members = qs.can_members_add;
                    st.sort_queue_items();
                    st.emit_snapshot(tx);
                }
            }
        }
        JamFrameType::QUEUE_OP if st.is_host => {
            if let Ok(op) = decode_cbor::<QueueOpPayload>(&frame.payload) {
                let actor_name = st
                    .participants
                    .iter()
                    .find(|p| p.id == peer_id)
                    .map(|p| p.display_name.clone())
                    .unwrap_or_else(|| peer_id.to_string());
                st.apply_host_queue_op(peer_id, &actor_name, op, tx);
            }
        }
        JamFrameType::DRAW_STROKE if !st.is_host => {
            if let Ok(raw) = decode_cbor::<DrawStrokePayload>(&frame.payload) {
                let paused_now = !st
                    .last_known_host_state
                    .as_ref()
                    .is_some_and(|s| s.playing && s.waiting_for_name.is_none());
                if paused_now {
                    if let Some(clean) = sanitize_draw_stroke(raw, peer_id) {
                        upsert_draw_stroke(&mut st.draw_strokes, clean);
                        st.emit_snapshot(tx);
                    }
                }
            }
        }
        JamFrameType::DRAW_CLEAR if !st.is_host => {
            if !st.draw_strokes.is_empty() {
                st.draw_strokes.clear();
                st.emit_snapshot(tx);
            }
        }
        JamFrameType::VOICE_STATE => {
            if let Ok(vs) = decode_cbor::<VoiceStatePayload>(&frame.payload) {
                let actor_id = if st.is_host || vs.participant_id.trim().is_empty() {
                    peer_id.to_string()
                } else {
                    vs.participant_id.clone()
                };
                if vs.speaking {
                    st.speaking_peer_ids.insert(actor_id.clone());
                } else {
                    st.speaking_peer_ids.remove(&actor_id);
                }
                if st.is_host {
                    if let Ok(payload) = encode_cbor(&VoiceStatePayload {
                        participant_id: actor_id,
                        speaking: vs.speaking,
                        open_mic: vs.open_mic,
                    }) {
                        let relay = st.make_frame(JamFrameType::VOICE_STATE, payload);
                        let peers: Vec<String> = st
                            .peer_cryptos
                            .keys()
                            .filter(|k| k.as_str() != peer_id)
                            .cloned()
                            .collect();
                        for target in peers {
                            st.send_encrypted_to(&target, &relay);
                        }
                    }
                }
                st.emit_snapshot(tx);
            }
        }
        JamFrameType::BYE => {
            if !st.is_host {
                st.handle_host_handoff(peer_id, tx);
            } else {
                if let Some(dt) = &st.direct_transport {
                    dt.remove_peer(peer_id);
                }
                if let Some(wrtc) = &mut st.webrtc_transport {
                    wrtc.remove_peer(peer_id);
                }
                st.direct_labels.remove(peer_id);
                st.peer_cryptos.remove(peer_id);
                st.streaming_guests.remove(peer_id);
                st.speaking_peer_ids.remove(peer_id);
                st.muted_voice_peer_ids.remove(peer_id);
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
    if let Some(since) = st.ws_disconnected_since {
        if since.elapsed().as_millis() as i64 > SESSION_RESUME_WINDOW_MS {
            st.reset_session(false);
            st.phase = JamPhaseView::Error("Session expired after 60 s disconnect.".into());
            st.emit_snapshot(tx);
            return;
        }
        let should_try = st
            .ws_last_reconnect_try
            .is_none_or(|t| t.elapsed() >= Duration::from_millis(1500));
        if should_try && !st.nameplate.is_empty() && !st.base_url.is_empty() {
            st.ws_last_reconnect_try = Some(Instant::now());
            let np = st.nameplate.clone();
            if st.join_realtime_topic(&np).is_ok() {
                st.ws_disconnected_since = None;
                st.status_banner = None;
                st.clock_sync.reset_burst_keep_synced();
                let peers: Vec<String> = st.peer_cryptos.keys().cloned().collect();
                for p in peers {
                    st.send_hello_and_fp(&p);
                }
                st.emit_snapshot(tx);
            }
        }
    }
    if !st.is_host {
        if let Some(hd) = st.host_disconnected_at {
            if hd.elapsed().as_millis() as i64 >= HOST_HANDOFF_GRACE_MS {
                let h = st.host_uid.clone();
                st.handle_host_handoff(&h, tx);
            }
        }
    }
    if st.is_host {
        if let Some(at) = st.scheduled_play_at {
            if Instant::now() >= at {
                st.scheduled_play_at = None;
                if !st.paused_by_buffering {
                    if (st.host_pos_ms - st.scheduled_play_pos).abs() > 250 {
                        let _ = tx.send(JamEvent::ApplySeek(st.scheduled_play_pos));
                    }
                    let _ = tx.send(JamEvent::ApplyPlay);
                    st.host_override_until = Some(Instant::now() + Duration::from_millis(350));
                }
            }
        }
        if st.pause_on_buffer {
            let stalled = st
                .buffering_peers
                .iter()
                .filter(|(id, since)| {
                    since.elapsed() >= Duration::from_millis(500)
                        && !st
                            .participants
                            .iter()
                            .find(|p| p.id == **id)
                            .is_some_and(|p| p.catching_up)
                })
                .map(|(id, _)| id.clone())
                .next();
            if let Some(stalled_id) = stalled {
                let name = st
                    .participants
                    .iter()
                    .find(|p| p.id == stalled_id)
                    .map(|p| p.display_name.clone())
                    .unwrap_or_else(|| "peer".into());
                let can_pause = {
                    let now = Instant::now();
                    while let Some(front) = st.buffer_toggle_times.front() {
                        if now.saturating_duration_since(*front) >= Duration::from_secs(10) {
                            st.buffer_toggle_times.pop_front();
                        } else {
                            break;
                        }
                    }
                    st.buffer_toggle_times.is_empty()
                };
                if !st.paused_by_buffering && st.host_playing && can_pause {
                    let now = Instant::now();
                    st.buffer_toggle_times.push_back(now);
                    st.paused_by_buffering = true;
                    st.resume_after_buffer = true;
                    st.waiting_for = Some(name);
                    st.host_override_until = Some(now + Duration::from_millis(450));
                    let _ = tx.send(JamEvent::ApplyPause);
                    st.broadcast_host_state(None, st.host_pos_ms, false);
                    st.emit_snapshot(tx);
                }
            } else if st.paused_by_buffering && st.buffering_peers.is_empty() {
                let now = Instant::now();
                while let Some(front) = st.buffer_toggle_times.front() {
                    if now.saturating_duration_since(*front) >= Duration::from_secs(10) {
                        st.buffer_toggle_times.pop_front();
                    } else {
                        break;
                    }
                }
                st.buffer_toggle_times.push_back(now);
                st.paused_by_buffering = false;
                st.waiting_for = None;
                if st.resume_after_buffer {
                    st.resume_after_buffer = false;
                    let sched_ms = st.now_ms() + 180;
                    st.scheduled_play_at = Some(Instant::now() + Duration::from_millis(180));
                    st.scheduled_play_pos = st.host_pos_ms;
                    st.host_override_until = Some(Instant::now() + Duration::from_millis(500));
                    st.broadcast_host_state(Some(sched_ms), st.host_pos_ms, true);
                }
                st.emit_snapshot(tx);
            }
        }

        if st.last_heartbeat.elapsed() >= Duration::from_millis(500) && !st.peer_cryptos.is_empty()
        {
            let live_pos = st.live_host_pos_ms();
            st.broadcast_host_state(
                None,
                live_pos,
                st.host_playing && !st.paused_by_buffering && st.scheduled_play_at.is_none(),
            );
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
            if st.clock_sync.is_synced
                && st.follower_scheduled_play_at.is_none()
                && !st.local_buffering
            {
                let host_now = st.clock_sync.local_to_host_ms(st.now_ms());
                match st.drift_ctrl.evaluate(&state, host_now, st.follower_pos_ms) {
                    DriftCorrection::None {
                        drift_ms,
                        nominal_rate,
                    } => {
                        st.follower_drift_ms = drift_ms;
                        st.emit_apply_rate(tx, nominal_rate);
                    }
                    DriftCorrection::RateNudge {
                        drift_ms,
                        target_rate,
                    } => {
                        st.follower_drift_ms = drift_ms;
                        st.emit_apply_rate_nudge(tx, target_rate);
                    }
                    DriftCorrection::HardSeek {
                        drift_ms,
                        target_position_ms,
                        nominal_rate,
                    } => {
                        st.follower_drift_ms = drift_ms;
                        st.emit_apply_seek(tx, target_position_ms, false);
                        st.emit_apply_rate(tx, nominal_rate);
                    }
                }
            }
        }
    }
    if !st.is_host
        && st.is_host_path_aead_relay_only()
        && st.stream_store.is_some()
        && st.stream_written_bytes == 0
    {
        if let Some(srv) = st.stream_server.take() {
            srv.shutdown();
        }
        if let Some(prev) = st.stream_store.take() {
            prev.close();
        }
        st.auto_stream_started = false;
        if st.local_video_path.is_none() {
            st.phase = JamPhaseView::NeedsVideo;
        }
        let _ = tx.send(JamEvent::Toast(AEAD_RELAY_STREAM_BLOCKED_MSG.into()));
        st.emit_snapshot(tx);
    }
    if st.last_snapshot_at.elapsed() >= Duration::from_millis(250) {
        st.last_snapshot_at = Instant::now();
        st.emit_snapshot(tx);
    } else {
        let mut emit_rc_tick = false;
        if let Some(ref rc) = st.ready_check {
            if rc.active {
                let host_now = if st.is_host || !st.clock_sync.is_synced {
                    st.now_ms()
                } else {
                    st.clock_sync.local_to_host_ms(st.now_ms())
                };
                let rem_s = (((rc.deadline_host_ms - host_now).max(0) + 999) / 1000) as i32;
                let key = if st.is_host && host_now >= rc.deadline_host_ms {
                    -1
                } else {
                    rem_s
                };
                if st.last_ready_check_key != Some(key) {
                    st.last_ready_check_key = Some(key);
                    emit_rc_tick = true;
                }
            }
        } else if st.last_ready_check_key.is_some() {
            st.last_ready_check_key = None;
            emit_rc_tick = true;
        }
        let cur_cd = st.current_countdown_sec();
        if cur_cd.is_none() {
            st.countdown_start_host_ms = None;
        }
        if st.last_countdown_sec != cur_cd {
            st.last_countdown_sec = cur_cd;
            emit_rc_tick = true;
        }
        if emit_rc_tick {
            st.emit_snapshot(tx);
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
                can_control: true,
                catching_up: false,
            }],
            active_source_peer_id: "u1".into(),
            allow_viewer_video_change: false,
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
            active_source_peer_id: String::new(),
            allow_viewer_video_change: false,
        };
        assert!(matches!(
            dc.evaluate(&state, 1000, 10_030),
            DriftCorrection::None { .. }
        ));
        assert!(matches!(
            dc.evaluate(&state, 1000, 10_250),
            DriftCorrection::RateNudge { .. }
        ));
        assert!(matches!(
            dc.evaluate(&state, 1000, 11_500),
            DriftCorrection::HardSeek { .. }
        ));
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
        assert_eq!(
            compare_fingerprints(&fp1, &fp2),
            FileMatchResult::MatchExact
        );

        let redacted = sanitize_log("SDP candidate a=fingerprint secret=ABC");
        assert!(!redacted.contains("ABC"));
        assert!(!redacted.contains("SDP"));
    }

    fn make_test_worker(is_host: bool) -> WorkerState {
        let (stream_req_tx, stream_req_rx) = mpsc::channel();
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
            local_uid: if is_host {
                "host-1".into()
            } else {
                "guest-1".into()
            },
            active: true,
            is_host,
            phase: if is_host {
                JamPhaseView::HostingLobby
            } else {
                JamPhaseView::Connecting
            },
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
            host_stream_enabled: true,
            remote_stream_meta: None,
            stream_store: None,
            stream_server: None,
            stream_req_tx,
            stream_req_rx,
            stream_written_bytes: 0,
            stream_ready_emitted: false,
            auto_stream_started: false,
            host_stream_cache: HostBlockCache::default(),
            host_read_tx: None,
            host_read_rx: None,
            allow_viewer_video_change: false,
            active_source_peer_id: String::new(),
            active_stream_id: String::new(),
            stream_gen: 0,
            local_stream_meta: None,
            proxied_stream_waiters: HashMap::new(),
            cmd_tx: None,
            external_link_url: None,
            external_link_platform: None,
            resolving_link: false,
            link_user_agent: "GXPlayer (Windows)".into(),
            ws: None,
            ws_ref: 0,
            last_ws_hb: Instant::now(),
            joined_topics: Vec::new(),
            confirmed_topics: HashSet::new(),
            pending_sig_by_topic: HashMap::new(),
            direct_transport: None,
            direct_rx: None,
            direct_labels: HashMap::new(),
            direct_grace_deadline: None,
            webrtc_transport: None,
            ice_servers: Vec::new(),
            ws_disconnected_since: None,
            ws_last_reconnect_try: None,
            status_banner: None,
            host_disconnected_at: None,
            stall_history: HashMap::new(),
            bytes_in: 0,
            bytes_out: 0,
            last_corrections: VecDeque::with_capacity(MAX_DIAGNOSTIC_CORRECTIONS),
            local_resume_token_hex: "00112233445566778899aabbccddeeff".into(),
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
            host_pos_updated_at: None,
            host_rate: 1.0,
            state_seq: 0,
            out_seq: 0,
            last_heartbeat: Instant::now(),
            last_ping_tick: Instant::now(),
            scheduled_play_at: None,
            scheduled_play_pos: 0,
            follower_scheduled_play_at: None,
            ready_check: None,
            countdown_start_host_ms: None,
            last_countdown_sec: None,
            last_ready_check_key: None,
            follower_pos_ms: 0,
            follower_drift_ms: 0,
            last_applied_playing: None,
            last_applied_rate: None,
            local_buffering: false,
            buffering_peers: HashMap::new(),
            buffer_toggle_times: VecDeque::new(),
            paused_by_buffering: false,
            resume_after_buffer: false,
            pause_on_buffer: true,
            host_override_until: None,
            last_seek_at: None,
            last_seek_target_ms: 0,
            last_snapshot_at: Instant::now(),
            virtual_video_title: String::new(),
            seen_chats: HashSet::new(),
            seen_reactions: HashSet::new(),
            pinned_reactions: Vec::new(),
            replay_counter: 0,
            queue_items: Vec::new(),
            queue_seq: 0,
            queue_add_seq: 0,
            queue_allow_members: false,
            queue_local_paths: HashMap::new(),
            draw_strokes: Vec::new(),
            voice_open_mic: false,
            local_voice_speaking: false,
            speaking_peer_ids: HashSet::new(),
            muted_voice_peer_ids: HashSet::new(),
            streaming_guests: HashSet::new(),
            seen_invite_nonces: HashMap::new(),
            presence_enabled: false,
            last_presence_heartbeat: None,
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

        assert!(matches!(
            st.phase,
            JamPhaseView::FileCheckReady(FileMatchResult::Unset, 0)
        ));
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
            (
                h.verify_peer_confirmation(g_mac).unwrap(),
                g.verify_peer_confirmation(h_mac).unwrap(),
            )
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
            active_source_peer_id: String::new(),
            allow_viewer_video_change: false,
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
        let pause_count = evs
            .iter()
            .filter(|e| matches!(e, JamEvent::ApplyPause))
            .count();
        let rate_count = evs
            .iter()
            .filter(|e| matches!(e, JamEvent::ApplyRate(_)))
            .count();
        assert_eq!(
            pause_count, 1,
            "Expected deduplicated ApplyPause, got {pause_count}"
        );
        assert_eq!(
            rate_count, 1,
            "Expected deduplicated ApplyRate, got {rate_count}"
        );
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
        assert!(
            DesktopJamController::is_configured(),
            "Supabase URL/anonKey must be configured"
        );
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
            if matches!(host.snap.phase, JamPhaseView::HostingLobby)
                && !host.snap.formatted_code.is_empty()
            {
                code = host.snap.formatted_code.clone();
                break;
            }
            if let JamPhaseView::Error(e) = &host.snap.phase {
                panic!("Host failed: {e}");
            }
            thread::sleep(Duration::from_millis(50));
        }
        assert!(
            !code.is_empty(),
            "Host did not receive invite code from Supabase"
        );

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
                JamPhaseView::NeedsVideo
                    | JamPhaseView::FileCheckReady(_, _)
                    | JamPhaseView::InSession
            ) && !guest.snap.safety_words.is_empty()
                && !host.snap.safety_words.is_empty()
            {
                connected = true;
                break;
            }
            thread::sleep(Duration::from_millis(50));
        }
        assert!(
            connected,
            "Guest failed SPAKE2/E2EE handshake: {:?}",
            guest.snap.phase
        );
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
        assert!(
            got_chat,
            "Host did not receive encrypted CBOR chat from guest"
        );

        host.send(JamCmd::Leave);
        guest.send(JamCmd::Leave);
        let _ = std::fs::remove_file(&tmp);
    }

    #[test]
    #[ignore = "Requires live room code in GX_LIVE_JAM_CODE"]
    fn live_supabase_join_external_code() {
        let code = std::env::var("GX_LIVE_JAM_CODE").expect("GX_LIVE_JAM_CODE env var required");
        assert!(
            DesktopJamController::is_configured(),
            "Supabase URL/anonKey must be configured"
        );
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
                    JamPhaseView::NeedsVideo
                        | JamPhaseView::FileCheckReady(_, _)
                        | JamPhaseView::InSession
                )
                && !guest.snap.participants.is_empty()
            {
                joined = true;
                break;
            }
            thread::sleep(Duration::from_millis(50));
        }
        assert!(
            joined,
            "Timed out waiting for SPAKE2/E2EE handshake with external host: {:?}",
            guest.snap.phase
        );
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
            source_peer_id: "host-1".into(),
            external_url: String::new(),
            platform_label: String::new(),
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
        let sub_dec: SubtitleSharePayload = decode_cbor(
            &decode_cbor::<JamFrame>(&encode_cbor(&sub_frame).unwrap())
                .unwrap()
                .payload,
        )
        .unwrap();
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
        assert!(!validate_sealed_friend_invite(
            &rt,
            &ed_hex,
            &mut seen,
            now + 1_000
        ));
        // Stale invite rejected
        let mut stale = fresh.clone();
        stale.ts_ms = now - MAX_INVITE_AGE_MS - 1_000;
        stale.nonce_hex = generate_nonce_hex();
        assert!(!validate_sealed_friend_invite(
            &stale, &ed_hex, &mut seen, now
        ));
        // Wrong Ed25519 key rejected
        let mut spoofed = fresh;
        spoofed.nonce_hex = generate_nonce_hex();
        assert!(!validate_sealed_friend_invite(
            &spoofed,
            &"cc".repeat(32),
            &mut seen,
            now
        ));
    }

    #[test]
    fn extracts_code_from_deep_link_and_share_text() {
        assert_eq!(extract_jam_code_input("6286-RZRA-1KNK"), "6286RZRA1KNK");
        assert_eq!(
            extract_jam_code_input("gxplayer://jam#6286-RZRA-1KNK"),
            "6286RZRA1KNK"
        );
        assert_eq!(
            extract_jam_code_input(
                "Join my GX Jam: 6286 · RZRA · 1KNK\ngxplayer://jam#6286-RZRA-1KNK"
            ),
            "6286RZRA1KNK"
        );
        let parsed =
            normalize_code(extract_jam_code_input("gxplayer://jam#6286-rzra-1knk")).unwrap();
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

        // Guest progressive HTTP stream auto-starts on STREAM_META without waiting for EOF
        let mut guest = make_test_worker(false);
        guest.nameplate = "7744".into();
        let meta = StreamMetaPayload {
            stream_id: "7744".into(),
            file_size_bytes: payload.len() as i64,
            chunk_size_bytes: STREAM_CHUNK_BYTES as i32,
            mime_type: "video/x-matroska".into(),
            duration_ms: 5_000,
            title_hint: "Sample.mkv".into(),
            resolution_label: "4K".into(),
            bitrate_bps: 1_000_000,
            poster_webp_b64: String::new(),
            stream_limit_reached: false,
            source_peer_id: "host-1".into(),
            external_url: String::new(),
            platform_label: String::new(),
        };
        let meta_frame = JamFrame {
            v: 1,
            seq: 1,
            frame_type: JamFrameType::STREAM_META,
            sent_at: 10,
            payload: encode_cbor(&meta).unwrap(),
        };
        handle_decrypted_frame(
            &mut guest,
            "host-1",
            &encode_cbor(&meta_frame).unwrap(),
            &tx,
        );

        let evs_start: Vec<JamEvent> = rx.try_iter().collect();
        let ready_ev = evs_start.iter().find_map(|e| match e {
            JamEvent::ModeBStreamReady(u, t) => Some((u.clone(), t.clone())),
            _ => None,
        });
        let (stream_url, title) =
            ready_ev.expect("ModeBStreamReady emitted immediately on STREAM_META");
        assert!(stream_url.starts_with("http://127.0.0.1:"));
        assert!(stream_url.ends_with(".mkv"));
        assert_eq!(title, "Sample.mkv");

        // Deliver chunk 1 + chunk 2 out of order into the store and fetch via HTTP Range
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
        handle_decrypted_frame(&mut guest, "host-1", &encode_cbor(&cf1).unwrap(), &tx);
        handle_decrypted_frame(&mut guest, "host-1", &encode_cbor(&cf2).unwrap(), &tx);

        let resp = ureq::get(&stream_url).call().unwrap();
        let mut fetched = Vec::new();
        resp.into_reader().read_to_end(&mut fetched).unwrap();
        assert_eq!(fetched, payload);

        guest.reset_session(false);
        assert!(guest.stream_server.is_none());
        assert!(guest.stream_store.is_none());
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
            active_source_peer_id: String::new(),
            allow_viewer_video_change: false,
        });
        handle_cmd(&mut guest, JamCmd::EnterPlayer, &tx);
        let evs: Vec<JamEvent> = rx.try_iter().collect();
        assert!(evs
            .iter()
            .any(|e| matches!(e, JamEvent::ApplySeek(125_000))));
        assert!(evs.iter().any(|e| matches!(e, JamEvent::ApplyPause)));
        assert!(evs
            .iter()
            .any(|e| matches!(e, JamEvent::ApplyRate(r) if (*r - 1.5).abs() < 0.01)));
    }

    #[test]
    fn per_viewer_access_and_change_video_authorization() {
        let mut host = make_test_worker(true);
        host.local_uid = "host-1".into();
        host.nameplate = "5511".into();
        host.control_mode = JamControlMode::HOST_ONLY;
        host.participants = vec![
            JamParticipantView {
                id: "host-1".into(),
                display_name: "Host".into(),
                is_host: true,
                file_matched: true,
                is_buffering: false,
                ed_pub_hex: String::new(),
                x_pub_hex: String::new(),
                friend_save: FriendSaveStatus::None,
                can_control: true,
                catching_up: false,
            },
            JamParticipantView {
                id: "v-1".into(),
                display_name: "Viewer 1".into(),
                is_host: false,
                file_matched: false,
                is_buffering: false,
                ed_pub_hex: String::new(),
                x_pub_hex: String::new(),
                friend_save: FriendSaveStatus::None,
                can_control: false,
                catching_up: false,
            },
        ];

        let (tx, _rx) = mpsc::channel();
        assert!(!host.can_peer_control("v-1"));
        assert!(!host.is_peer_authorized_video_change("v-1"));

        handle_cmd(
            &mut host,
            JamCmd::SetPeerControl {
                peer_id: "v-1".into(),
                allowed: true,
            },
            &tx,
        );
        assert!(host.can_peer_control("v-1"));
        assert!(!host.is_peer_authorized_video_change("v-1"));

        handle_cmd(&mut host, JamCmd::SetAllowViewerVideoChange(true), &tx);
        assert!(host.is_peer_authorized_video_change("v-1"));
    }

    #[test]
    fn clock_sync_marks_synced_on_first_pong_even_at_high_rtt() {
        let mut sync = ClockSync::default();
        sync.on_pong(
            &ClockPongPayload {
                ping_id: 1,
                t0_ms: 1000,
                host_recv_ms: 6160,
                host_send_ms: 6160,
            },
            1320,
        );
        assert!(sync.is_synced);
        assert_eq!(sync.best_rtt_ms, 320);
        // Burst still continues sending up to 8 samples to lock onto tighter RTTs.
        assert!(sync.next_ping_if_due(1500).is_some());
    }

    #[test]
    fn host_controls_emit_apply_events_and_resist_stale_poll() {
        let mut host = make_test_worker(true);
        let (tx, rx) = mpsc::channel();
        host.host_pos_ms = 5_000;

        // ReqRate
        handle_cmd(&mut host, JamCmd::ReqRate(1.5), &tx);
        assert!((host.host_rate - 1.5).abs() < 0.001);
        // ReqSeek
        handle_cmd(&mut host, JamCmd::ReqSeek(12_000), &tx);
        assert_eq!(host.host_pos_ms, 12_000);
        // ReqPlay + immediate stale poll claiming still paused at old pos
        handle_cmd(&mut host, JamCmd::ReqPlay(12_000), &tx);
        handle_cmd(
            &mut host,
            JamCmd::UpdateHostPlayback {
                playing: false,
                pos_ms: 5_000,
                rate: 1.0,
            },
            &tx,
        );
        assert!(host.host_playing);
        assert_eq!(host.host_pos_ms, 12_000);
        assert!((host.host_rate - 1.5).abs() < 0.001);

        // Expire scheduled_play_at and tick
        host.scheduled_play_at = Some(Instant::now() - Duration::from_millis(5));
        tick_engine(&mut host, &tx);

        // ReqPause
        handle_cmd(&mut host, JamCmd::ReqPause(12_300), &tx);
        assert!(!host.host_playing);

        let evs: Vec<JamEvent> = rx.try_iter().collect();
        assert!(evs
            .iter()
            .any(|e| matches!(e, JamEvent::ApplyRate(r) if (*r - 1.5).abs() < 0.01)));
        assert!(evs.iter().any(|e| matches!(e, JamEvent::ApplySeek(12_000))));
        assert!(evs.iter().any(|e| matches!(e, JamEvent::ApplyPlay)));
        assert!(evs.iter().any(|e| matches!(e, JamEvent::ApplyPause)));
    }

    #[test]
    fn follower_hard_seek_respects_cooldown() {
        let mut guest = make_test_worker(false);
        let (tx, rx) = mpsc::channel();
        let h = Spake2Session::new("1234".into(), "ABCD1234".into(), JamRole::Host).unwrap();
        let g = Spake2Session::new("1234".into(), "ABCD1234".into(), JamRole::Guest).unwrap();
        let h_msg = h.outbound_message().unwrap();
        let g_msg = g.outbound_message().unwrap();
        let h_mac = h.process_peer_message(g_msg).unwrap();
        let _ = g.process_peer_message(h_msg).unwrap();
        let crypto = g.verify_peer_confirmation(h_mac).unwrap();
        guest.peer_cryptos.insert("host-1".into(), crypto);
        guest.clock_sync.is_synced = true;
        guest.follower_pos_ms = 1_000;
        guest.last_known_host_state = Some(RoomStatePayload {
            playing: true,
            position_ms: 25_000,
            rate: 1.0,
            host_time_ms: guest.now_ms(),
            scheduled_start_host_ms: None,
            control_mode: JamControlMode::EVERYONE,
            waiting_for_name: None,
            state_seq: 1,
            participants: Vec::new(),
            active_source_peer_id: String::new(),
            allow_viewer_video_change: false,
        });

        for _ in 0..10 {
            tick_engine(&mut guest, &tx);
            // Simulate FFmpeg still starting up at seek target without having reported back
            guest.follower_pos_ms = 1_000;
        }
        let seeks = rx
            .try_iter()
            .filter(|e| matches!(e, JamEvent::ApplySeek(_)))
            .count();
        assert_eq!(seeks, 1, "Expected 1 HardSeek within cooldown, got {seeks}");
    }

    #[test]
    fn kick_peer_removes_guest_cleanly() {
        let mut host = make_test_worker(true);
        let (tx, _rx) = mpsc::channel();
        host.participants = vec![
            JamParticipantView {
                id: "host-1".into(),
                display_name: "Host".into(),
                is_host: true,
                file_matched: true,
                is_buffering: false,
                ed_pub_hex: String::new(),
                x_pub_hex: String::new(),
                friend_save: FriendSaveStatus::None,
                can_control: true,
                catching_up: false,
            },
            JamParticipantView {
                id: "g-1".into(),
                display_name: "Guest".into(),
                is_host: false,
                file_matched: true,
                is_buffering: false,
                ed_pub_hex: String::new(),
                x_pub_hex: String::new(),
                friend_save: FriendSaveStatus::None,
                can_control: true,
                catching_up: false,
            },
        ];
        handle_cmd(&mut host, JamCmd::KickPeer("g-1".into()), &tx);
        assert_eq!(host.participants.len(), 1);
        assert_eq!(host.participants[0].id, "host-1");
    }

    #[test]
    fn cbor_bounds_enforce_size_and_nesting_depth() {
        // Oversized CBOR plaintext > MAX_CBOR_FRAME_BYTES is rejected before decoding
        let oversized = vec![0x40u8; MAX_CBOR_FRAME_BYTES + 1];
        assert!(validate_cbor_limits(&oversized).is_err());

        // Oversized AEAD wire frame > MAX_AEAD_FRAME_BYTES is rejected before decrypt_frame
        let cipher =
            gx_crypto::channel::create_stream_cipher(JamRole::Guest, vec![0x42u8; 32]).unwrap();
        let oversized_aead = vec![0u8; MAX_AEAD_FRAME_BYTES + 1];
        assert!(decrypt_aead_and_decode_jam(&cipher, &oversized_aead).is_err());

        // Nesting depth 16 succeeds; depth 17 is rejected (arrays, maps, tags)
        let mut depth16 = vec![0x81u8; MAX_CBOR_DEPTH];
        depth16.push(0x01);
        assert!(validate_cbor_limits(&depth16).is_ok());

        let mut depth17 = vec![0x81u8; MAX_CBOR_DEPTH + 1];
        depth17.push(0x01);
        assert!(validate_cbor_limits(&depth17).is_err());

        let mut indef17 = vec![0x9fu8; MAX_CBOR_DEPTH + 1];
        indef17.push(0x01);
        indef17.extend(std::iter::repeat_n(0xffu8, MAX_CBOR_DEPTH + 1));
        assert!(validate_cbor_limits(&indef17).is_err());

        let mut tags17 = vec![0xc0u8; MAX_CBOR_DEPTH + 1];
        tags17.push(0x01);
        assert!(validate_cbor_limits(&tags17).is_err());

        // Huge declared container length without matching bytes fails in O(1)
        assert!(validate_cbor_limits(&[0x9a, 0xff, 0xff, 0xff, 0xff, 0x01]).is_err());
        assert!(validate_cbor_limits(&[0xba, 0x7f, 0xff, 0xff, 0xff, 0x01]).is_err());

        // Fuzz harness entry point never panics on edge cases
        fuzz_frame_decrypt_and_decode(&[]);
        fuzz_frame_decrypt_and_decode(&depth17);
        fuzz_frame_decrypt_and_decode(&[0xbf, 0x61, 0x76, 0x01, 0xff]);
    }

    #[test]
    fn host_buffer_pause_toggles_at_most_twice_in_10s() {
        let mut host = make_test_worker(true);
        let (tx, _rx) = mpsc::channel();
        host.host_playing = true;
        host.pause_on_buffer = true;
        host.participants.push(JamParticipantView {
            id: "g-1".into(),
            display_name: "Guest".into(),
            is_host: false,
            file_matched: true,
            is_buffering: true,
            ed_pub_hex: String::new(),
            x_pub_hex: String::new(),
            friend_save: FriendSaveStatus::None,
            can_control: true,
            catching_up: false,
        });

        // Simulate peer having buffered >= 500ms -> pause (toggle #1)
        host.buffering_peers
            .insert("g-1".into(), Instant::now() - Duration::from_millis(600));
        tick_engine(&mut host, &tx);
        assert!(host.paused_by_buffering);
        assert_eq!(host.buffer_toggle_times.len(), 1);

        // Peer recovers -> resume (toggle #2)
        host.buffering_peers.clear();
        tick_engine(&mut host, &tx);
        assert!(!host.paused_by_buffering);
        assert_eq!(host.buffer_toggle_times.len(), 2);

        // Second buffer stall within the same 10s window must NOT trigger a 3rd toggle
        host.host_playing = true;
        host.buffering_peers
            .insert("g-1".into(), Instant::now() - Duration::from_millis(600));
        tick_engine(&mut host, &tx);
        assert!(
            !host.paused_by_buffering,
            "must suppress re-pausing within 10s after pause+resume"
        );
        assert_eq!(host.buffer_toggle_times.len(), 2);
    }

    #[test]
    fn aead_relay_refuses_mode_b_video_and_allows_chat_control_sync() {
        assert!(!is_direct_transport_allowed(true));
        assert!(is_direct_transport_allowed(false));

        assert!(!frame_allowed_over_aead_relay(JamFrameType::STREAM_REQ));
        assert!(!frame_allowed_over_aead_relay(JamFrameType::STREAM_DATA));
        assert!(frame_allowed_over_aead_relay(JamFrameType::CHAT));
        assert!(frame_allowed_over_aead_relay(JamFrameType::REQ_PLAY));
        assert!(frame_allowed_over_aead_relay(JamFrameType::STATE));
        assert!(frame_allowed_over_aead_relay(JamFrameType::CLOCK_PING));
        assert!(frame_allowed_over_aead_relay(JamFrameType::SUBTITLE_SHARE));

        // Peer with AEAD_RELAY only (no direct_transport, active crypto): Mode B must not emit over AEAD_RELAY
        let listener = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
        let addr = listener.local_addr().unwrap();
        let srv_handle = std::thread::spawn(move || {
            let (tcp, _) = listener.accept().unwrap();
            let mut ws = tungstenite::accept(tcp).unwrap();
            let mut texts = Vec::new();
            while let Ok(msg) = ws.read() {
                if let WsMessage::Text(t) = msg {
                    texts.push(t.to_string());
                } else if matches!(msg, WsMessage::Close(_)) {
                    break;
                }
            }
            texts
        });
        let (cli_ws, _) = tungstenite::connect(format!("ws://{addr}")).unwrap();

        let mut guest = make_test_worker(false);
        guest.relay_only = true;
        guest.nameplate = "8899".into();
        guest.ws = Some(cli_ws);
        let host_crypto =
            gx_crypto::channel::create_stream_cipher(JamRole::Guest, vec![0x55u8; 32]).unwrap();
        guest.peer_cryptos.insert("host-1".into(), host_crypto);
        guest.peer_topics.insert("host-1".into(), "8899".into());

        let req_frame = guest.make_frame(
            JamFrameType::STREAM_REQ,
            encode_cbor(&StreamChunkReqPayload {
                stream_id: "8899".into(),
                offset_bytes: 0,
                length_bytes: 64,
            })
            .unwrap(),
        );
        guest.send_encrypted_to("host-1", &req_frame);
        let data_frame = guest.make_frame(
            JamFrameType::STREAM_DATA,
            encode_cbor(&StreamChunkDataPayload {
                stream_id: "8899".into(),
                offset_bytes: 0,
                data: vec![1, 2, 3],
                eof: true,
            })
            .unwrap(),
        );
        guest.send_encrypted_to("host-1", &data_frame);
        assert_eq!(
            guest.ws_ref, 0,
            "STREAM_REQ / STREAM_DATA must never transmit over AEAD_RELAY WebSocket"
        );

        // Chat, control and sync still transmit over AEAD_RELAY
        let chat_frame = guest.make_frame(
            JamFrameType::CHAT,
            encode_cbor(&ChatPayload {
                message_id: "m1".into(),
                sender_id: "guest-1".into(),
                sender_name: "Guest".into(),
                text: "hello over relay".into(),
            })
            .unwrap(),
        );
        guest.send_encrypted_to("host-1", &chat_frame);
        let ping_frame = guest.make_frame(
            JamFrameType::CLOCK_PING,
            encode_cbor(&ClockPingPayload {
                ping_id: 1,
                t0_ms: 42,
            })
            .unwrap(),
        );
        guest.send_encrypted_to("host-1", &ping_frame);
        assert_eq!(
            guest.ws_ref, 2,
            "chat and clock sync must continue transmitting over AEAD_RELAY"
        );
        if let Some(mut ws) = guest.ws.take() {
            let _ = ws.close(None);
        }
        let sent_ws = srv_handle.join().unwrap();
        assert_eq!(sent_ws.len(), 2);
        assert!(sent_ws.iter().all(|s| s.contains("\"AEAD_RELAY\"")));

        // Incoming STREAM_REQ over AEAD_RELAY must be ignored by host; incoming chat still succeeds
        let mut host = make_test_worker(true);
        host.host_stream_enabled = true;
        host.nameplate = "8899".into();
        let (tx, rx) = mpsc::channel();
        handle_decrypted_frame_with_origin(
            &mut host,
            "guest-1",
            &encode_cbor(&req_frame).unwrap(),
            true,
            &tx,
        );
        assert!(!host.streaming_guests.contains("guest-1"));
        handle_decrypted_frame_with_origin(
            &mut host,
            "guest-1",
            &encode_cbor(&chat_frame).unwrap(),
            true,
            &tx,
        );
        assert!(rx.try_iter().any(|ev| matches!(ev, JamEvent::Chat(_))));

        // AEAD_RELAY-only guest refuses STREAM_META & StartModeBStream with exact message
        let meta = StreamMetaPayload {
            stream_id: "8899".into(),
            file_size_bytes: 1_000_000,
            chunk_size_bytes: 65536,
            mime_type: "video/mp4".into(),
            duration_ms: 60_000,
            title_hint: "Movie.mp4".into(),
            resolution_label: "1080p".into(),
            bitrate_bps: 2_000_000,
            poster_webp_b64: String::new(),
            stream_limit_reached: false,
            source_peer_id: "host-1".into(),
            external_url: String::new(),
            platform_label: String::new(),
        };
        let meta_frame = JamFrame {
            v: 1,
            seq: 1,
            frame_type: JamFrameType::STREAM_META,
            sent_at: 100,
            payload: encode_cbor(&meta).unwrap(),
        };
        let (gtx, grx) = mpsc::channel();
        handle_decrypted_frame_with_origin(
            &mut guest,
            "host-1",
            &encode_cbor(&meta_frame).unwrap(),
            true,
            &gtx,
        );
        assert!(guest.stream_store.is_none());
        assert_eq!(
            guest.current_stream_blocked_reason().as_deref(),
            Some(AEAD_RELAY_STREAM_BLOCKED_MSG)
        );
        handle_cmd(&mut guest, JamCmd::StartModeBStream, &gtx);
        assert!(guest.stream_store.is_none());
        assert!(grx
            .try_iter()
            .any(|ev| matches!(ev, JamEvent::Toast(msg) if msg == AEAD_RELAY_STREAM_BLOCKED_MSG)));
    }

    #[test]
    fn phase5_desktop_version_mismatch_handoff_resume_and_slow_guest() {
        // 1. Major version mismatch triggers user-friendly update prompt; v1.0.8 None succeeds
        let mut host = make_test_worker(true);
        let (htx, _hrx) = mpsc::channel();
        let bad_hello = JamFrame {
            v: 1,
            seq: 1,
            frame_type: JamFrameType::HELLO,
            sent_at: 100,
            payload: encode_cbor(&HelloPayload {
                participant_id: "g-bad".into(),
                display_name: "Newer".into(),
                avatar_color: 0,
                ed_pub_hex: "11".repeat(32),
                x_pub_hex: "22".repeat(32),
                protocol_major: Some(PROTOCOL_VERSION_MAJOR + 1),
                protocol_minor: Some(0),
                resume_token_hex: None,
            })
            .unwrap(),
        };
        handle_decrypted_frame_with_origin(
            &mut host,
            "g-bad",
            &encode_cbor(&bad_hello).unwrap(),
            false,
            &htx,
        );
        assert!(matches!(&host.phase, JamPhaseView::Error(msg) if msg == VERSION_MISMATCH_MESSAGE));

        // 2. Host handoff: longest Mode A guest becomes host; Mode B guest pauses with waiting banner
        let mut guest_mode_a = make_test_worker(false);
        guest_mode_a.local_uid = "guest-a".into();
        guest_mode_a.host_uid = "host-1".into();
        guest_mode_a.participants = vec![
            JamParticipantView {
                id: "host-1".into(),
                display_name: "OldHost".into(),
                is_host: true,
                file_matched: true,
                is_buffering: false,
                ed_pub_hex: String::new(),
                x_pub_hex: String::new(),
                friend_save: FriendSaveStatus::None,
                can_control: true,
                catching_up: false,
            },
            JamParticipantView {
                id: "guest-a".into(),
                display_name: "Alice".into(),
                is_host: false,
                file_matched: true,
                is_buffering: false,
                ed_pub_hex: String::new(),
                x_pub_hex: String::new(),
                friend_save: FriendSaveStatus::None,
                can_control: true,
                catching_up: false,
            },
        ];
        guest_mode_a.local_fp = Some(FileFingerprintPayload {
            sha256_hex: "aa".repeat(32),
            size_bytes: 1000,
            duration_ms: 60_000,
        });
        let (atx, _arx) = mpsc::channel();
        guest_mode_a.handle_host_handoff("host-1", &atx);
        assert!(guest_mode_a.is_host);
        assert_eq!(guest_mode_a.host_uid, "guest-a");

        let mut guest_mode_b = make_test_worker(false);
        guest_mode_b.local_uid = "guest-b".into();
        guest_mode_b.host_uid = "host-1".into();
        guest_mode_b.participants = vec![JamParticipantView {
            id: "guest-b".into(),
            display_name: "Bob".into(),
            is_host: false,
            file_matched: false,
            is_buffering: false,
            ed_pub_hex: String::new(),
            x_pub_hex: String::new(),
            friend_save: FriendSaveStatus::None,
            can_control: false,
            catching_up: false,
        }];
        let (btx, brx) = mpsc::channel();
        guest_mode_b.handle_host_handoff("host-1", &btx);
        assert!(!guest_mode_b.is_host);
        assert_eq!(
            guest_mode_b.status_banner.as_deref(),
            Some(HOST_LEFT_WAITING_MSG)
        );
        assert!(brx.try_iter().any(|e| matches!(e, JamEvent::ApplyPause)));

        // 3. Slow guest after 3 stalls in 120s gets catching_up=true and stops pausing room
        let mut slow_host = make_test_worker(true);
        slow_host.host_playing = true;
        slow_host.participants = vec![JamParticipantView {
            id: "g-slow".into(),
            display_name: "Slow".into(),
            is_host: false,
            file_matched: true,
            is_buffering: false,
            ed_pub_hex: String::new(),
            x_pub_hex: String::new(),
            friend_save: FriendSaveStatus::None,
            can_control: true,
            catching_up: false,
        }];
        let (stx, _srx) = mpsc::channel();
        for _ in 0..3 {
            let buf_frame = encode_cbor(&JamFrame {
                v: 1,
                seq: 1,
                frame_type: JamFrameType::BUFFERING,
                sent_at: 10,
                payload: Vec::new(),
            })
            .unwrap();
            handle_decrypted_frame_with_origin(&mut slow_host, "g-slow", &buf_frame, false, &stx);
            let rdy_frame = encode_cbor(&JamFrame {
                v: 1,
                seq: 2,
                frame_type: JamFrameType::READY,
                sent_at: 20,
                payload: Vec::new(),
            })
            .unwrap();
            handle_decrypted_frame_with_origin(&mut slow_host, "g-slow", &rdy_frame, false, &stx);
        }
        assert!(slow_host.participants[0].catching_up);

        // 4. Expired 60s WS resume window closes session cleanly
        let mut resumer = make_test_worker(false);
        resumer.ws_disconnected_since =
            Some(Instant::now() - Duration::from_millis((SESSION_RESUME_WINDOW_MS + 500) as u64));
        let (rtx, _rrx) = mpsc::channel();
        tick_engine(&mut resumer, &rtx);
        assert!(matches!(resumer.phase, JamPhaseView::Error(_)));
    }

    #[test]
    fn desktop_ready_check_starts_synced_countdown_when_peers_ready() {
        let mut host = make_test_worker(true);
        let mut guest = make_test_worker(false);
        let (tx, _rx) = mpsc::channel();
        let (gtx, _grx) = mpsc::channel();
        host.participants = vec![
            JamParticipantView {
                id: "host-1".into(),
                display_name: "Host".into(),
                is_host: true,
                file_matched: true,
                is_buffering: false,
                ed_pub_hex: String::new(),
                x_pub_hex: String::new(),
                friend_save: FriendSaveStatus::None,
                can_control: true,
                catching_up: false,
            },
            JamParticipantView {
                id: "guest-1".into(),
                display_name: "Guest".into(),
                is_host: false,
                file_matched: true,
                is_buffering: false,
                ed_pub_hex: String::new(),
                x_pub_hex: String::new(),
                friend_save: FriendSaveStatus::None,
                can_control: true,
                catching_up: false,
            },
        ];

        handle_cmd(&mut host, JamCmd::ReqPlay(0), &tx);
        let rc = host
            .ready_check
            .clone()
            .expect("ready check should be active");
        assert!(rc.active);
        assert_eq!(rc.ready_peer_ids, vec!["host-1".to_string()]);
        assert!(host.scheduled_play_at.is_none());

        let rc_frame = encode_cbor(&JamFrame {
            v: 1,
            seq: 1,
            frame_type: JamFrameType::READY_CHECK,
            sent_at: 100,
            payload: encode_cbor(&rc).unwrap(),
        })
        .unwrap();
        handle_decrypted_frame(&mut guest, "host-1", &rc_frame, &gtx);
        assert!(guest.ready_check.is_some());

        let ack_frame = encode_cbor(&JamFrame {
            v: 1,
            seq: 2,
            frame_type: JamFrameType::READY_ACK,
            sent_at: 110,
            payload: encode_cbor(&ReadyAckPayload {
                check_id: rc.check_id,
                participant_id: "guest-1".into(),
                ready: true,
            })
            .unwrap(),
        })
        .unwrap();
        handle_decrypted_frame(&mut host, "guest-1", &ack_frame, &tx);
        assert!(host.ready_check.is_none());
        assert!(host.countdown_start_host_ms.is_some());
        assert!(host.scheduled_play_at.is_some());
    }

    #[test]
    fn timestamped_reaction_pins_and_replays_at_position() {
        let (tx, rx) = mpsc::channel();
        let (gtx, _grx) = mpsc::channel();
        let mut host = make_test_worker(true);
        let mut guest = make_test_worker(false);
        host.local_uid = "host-1".into();
        guest.local_uid = "guest-1".into();
        host.active = true;
        guest.active = true;
        host.host_pos_ms = 55_000;
        host.host_playing = false;

        handle_cmd(&mut host, JamCmd::SendReaction("🔥".into()), &tx);
        assert_eq!(host.pinned_reactions.len(), 1);
        let pin = host.pinned_reactions[0].clone();
        assert_eq!(pin.position_ms, 55_000);
        assert_eq!(pin.symbol, "🔥");

        let react_frame = encode_cbor(&JamFrame {
            v: 1,
            seq: 1,
            frame_type: JamFrameType::REACT,
            sent_at: 200,
            payload: encode_cbor(&ReactPayload {
                reaction_id: pin.id,
                sender_id: "host-1".into(),
                sender_name: "Desktop".into(),
                symbol: "🔥".into(),
                position_ms: Some(55_000),
            })
            .unwrap(),
        })
        .unwrap();
        handle_decrypted_frame(&mut guest, "host-1", &react_frame, &gtx);
        assert_eq!(guest.pinned_reactions.len(), 1);
        assert_eq!(guest.pinned_reactions[0].position_ms, 55_000);

        while rx.try_recv().is_ok() {}
        handle_cmd(&mut host, JamCmd::ReplayPinnedReaction(pin.id), &tx);
        let mut replayed = false;
        while let Ok(ev) = rx.try_recv() {
            if let JamEvent::Reaction(r) = ev {
                assert_eq!(r.symbol, "🔥");
                assert_eq!(r.position_ms, Some(55_000));
                replayed = true;
            }
        }
        assert!(replayed);
    }

    #[test]
    fn shared_queue_permissions_upvotes_and_advance_work() {
        let (tx, rx) = mpsc::channel();
        let (gtx, _grx) = mpsc::channel();
        let mut host = make_test_worker(true);
        let mut guest = make_test_worker(false);
        host.local_uid = "host-1".into();
        guest.local_uid = "guest-1".into();
        host.active = true;
        guest.active = true;
        host.participants.push(JamParticipantView {
            id: "guest-1".into(),
            display_name: "Guest".into(),
            is_host: false,
            file_matched: true,
            is_buffering: false,
            ed_pub_hex: String::new(),
            x_pub_hex: String::new(),
            friend_save: FriendSaveStatus::None,
            can_control: false,
            catching_up: false,
        });

        // Host adds first item; guest cannot add without permission, but can upvote second item above first.
        handle_cmd(
            &mut host,
            JamCmd::AddQueueItem {
                item_id: "q-1".into(),
                path: None,
                title: "First.mkv".into(),
                duration_ms: 120_000,
                playback_mode: JamQueuePlaybackMode::MODE_A,
            },
            &tx,
        );
        handle_cmd(
            &mut host,
            JamCmd::AddQueueItem {
                item_id: "q-2".into(),
                path: None,
                title: "Second.mkv".into(),
                duration_ms: 150_000,
                playback_mode: JamQueuePlaybackMode::MODE_B,
            },
            &tx,
        );
        assert_eq!(host.queue_items.len(), 2);

        // Unauthorized add from guest is ignored.
        let bad_add = encode_cbor(&JamFrame {
            v: 1,
            seq: 1,
            frame_type: JamFrameType::QUEUE_OP,
            sent_at: 100,
            payload: encode_cbor(&QueueOpPayload {
                op: JamQueueOpKind::ADD,
                item_id: "q-bad".into(),
                title: "Unauthorized.mkv".into(),
                duration_ms: 10_000,
                playback_mode: JamQueuePlaybackMode::MODE_A,
                can_members_add: false,
                external_url: String::new(),
            })
            .unwrap(),
        })
        .unwrap();
        handle_decrypted_frame(&mut host, "guest-1", &bad_add, &tx);
        assert_eq!(host.queue_items.len(), 2);

        // Guest upvotes q-2 -> q-2 rises to top with 2 votes.
        let upvote = encode_cbor(&JamFrame {
            v: 1,
            seq: 2,
            frame_type: JamFrameType::QUEUE_OP,
            sent_at: 110,
            payload: encode_cbor(&QueueOpPayload {
                op: JamQueueOpKind::UPVOTE,
                item_id: "q-2".into(),
                title: String::new(),
                duration_ms: 0,
                playback_mode: JamQueuePlaybackMode::MODE_A,
                can_members_add: false,
                external_url: String::new(),
            })
            .unwrap(),
        })
        .unwrap();
        handle_decrypted_frame(&mut host, "guest-1", &upvote, &tx);
        assert_eq!(host.queue_items[0].item_id, "q-2");
        assert_eq!(host.queue_items[0].voter_ids.len(), 2);

        // Sync state to guest, then advance -> q-2 starts with MODE_B.
        let sync_frame = encode_cbor(&JamFrame {
            v: 1,
            seq: 3,
            frame_type: JamFrameType::QUEUE_STATE,
            sent_at: 120,
            payload: encode_cbor(&QueueStatePayload {
                queue_seq: host.queue_seq,
                items: host.queue_items.clone(),
                can_members_add: false,
                external_url: String::new(),
            })
            .unwrap(),
        })
        .unwrap();
        handle_decrypted_frame(&mut guest, "host-1", &sync_frame, &gtx);
        assert_eq!(guest.queue_items[0].item_id, "q-2");

        while rx.try_recv().is_ok() {}
        handle_cmd(&mut host, JamCmd::AdvanceQueue(None), &tx);
        assert!(rx.try_iter().any(|ev| matches!(
            ev,
            JamEvent::QueueItemStarted { item, .. }
                if item.item_id == "q-2" && item.playback_mode == JamQueuePlaybackMode::MODE_B
        )));
    }

    #[test]
    fn watch_history_is_encrypted_on_disk_and_supports_watch_again() {
        let tmp = std::env::temp_dir().join("gx_jam_watch_history_test.enc");
        let _ = std::fs::remove_file(&tmp);

        let kp = generate_identity();
        let identity = StoredIdentity {
            ed_pub_hex: hex_encode(&kp.ed_pub),
            ed_priv_hex: hex_encode(&kp.ed_priv),
            x_pub_hex: hex_encode(&kp.x_pub),
            x_priv_hex: hex_encode(&kp.x_priv),
        };
        let entries = vec![FriendWatchHistoryEntry {
            entry_id: "friend-1:secret movie title".into(),
            friend_id: "friend-1".into(),
            video_title: "Secret Movie Title".into(),
            video_path: "D:\\Videos\\SecretMovie.mkv".into(),
            duration_ms: 5_400_000,
            watched_at_ms: 1_760_000_000_000,
        }];
        save_encrypted_watch_history_at(&tmp, &identity, &entries);

        let raw_bytes = std::fs::read(&tmp).expect("encrypted watch history should exist");
        let raw_text = String::from_utf8_lossy(&raw_bytes);
        assert!(!raw_text.contains("Secret Movie Title"));
        assert!(!raw_text.contains("SecretMovie.mkv"));

        let loaded = load_encrypted_watch_history_at(&tmp, &identity);
        assert_eq!(loaded, entries);

        let wrong_kp = generate_identity();
        let wrong_id = StoredIdentity {
            ed_pub_hex: hex_encode(&wrong_kp.ed_pub),
            ed_priv_hex: hex_encode(&wrong_kp.ed_priv),
            x_pub_hex: hex_encode(&wrong_kp.x_pub),
            x_priv_hex: hex_encode(&wrong_kp.x_priv),
        };
        assert!(load_encrypted_watch_history_at(&tmp, &wrong_id).is_empty());
        let _ = std::fs::remove_file(&tmp);
    }

    #[test]
    fn scheduled_party_invite_seals_opens_and_computes_10min_reminder() {
        let host_kp = generate_identity();
        let friend_kp = generate_identity();
        let host_ed_hex = hex_encode(&host_kp.ed_pub);
        let host_x_hex = hex_encode(&host_kp.x_pub);
        let now_ms = 1_760_000_000_000i64;
        let start_ms = now_ms + 3_600_000;

        assert_eq!(
            scheduled_reminder_trigger_ms(start_ms, now_ms),
            Some(start_ms - SCHEDULED_REMINDER_LEAD_MS)
        );
        assert_eq!(scheduled_reminder_trigger_ms(now_ms - 1, now_ms), None);

        let sched = ScheduledPartyPayload {
            party_id: "sp-1".into(),
            host_uid: "host-1".into(),
            host_ed_pub_hex: host_ed_hex.clone(),
            host_x_pub_hex: host_x_hex,
            host_name: "Alice".into(),
            video_title: "Arrival.mkv".into(),
            scheduled_start_epoch_ms: start_ms,
            ts_ms: now_ms,
            nonce_hex: "aa".repeat(16),
        };
        let frame_bytes = encode_cbor(&JamFrame {
            v: 1,
            seq: 1,
            frame_type: JamFrameType::SCHEDULED_INVITE,
            sent_at: now_ms,
            payload: encode_cbor(&sched).unwrap(),
        })
        .unwrap();
        let sealed = seal_invite(host_kp.ed_priv, friend_kp.x_pub, frame_bytes).unwrap();
        let opened = open_invite(friend_kp.x_priv, sealed).unwrap();
        let dec_frame: JamFrame = decode_cbor(&opened.payload).unwrap();
        assert_eq!(dec_frame.frame_type, JamFrameType::SCHEDULED_INVITE);
        let dec_sched: ScheduledPartyPayload = decode_cbor(&dec_frame.payload).unwrap();
        assert_eq!(dec_sched, sched);

        let mut seen = HashMap::new();
        assert!(validate_scheduled_party_invite(
            &dec_sched,
            &host_ed_hex,
            &mut seen,
            now_ms + 1_000
        ));
        assert!(!validate_scheduled_party_invite(
            &dec_sched,
            &host_ed_hex,
            &mut seen,
            now_ms + 2_000
        ));
    }

    #[test]
    fn presence_heartbeat_is_opt_in_and_tracks_online_window() {
        let sender_kp = generate_identity();
        let sender_id = StoredIdentity {
            ed_priv_hex: hex_encode(&sender_kp.ed_priv),
            ed_pub_hex: hex_encode(&sender_kp.ed_pub),
            x_priv_hex: hex_encode(&sender_kp.x_priv),
            x_pub_hex: hex_encode(&sender_kp.x_pub),
        };
        let peer_kp = generate_identity();
        let friend = DesktopFriend {
            friend_id: compute_friend_id(peer_kp.ed_pub.clone()).unwrap(),
            display_name: "Bob".into(),
            ed_pub_hex: hex_encode(&peer_kp.ed_pub),
            x_pub_hex: hex_encode(&peer_kp.x_pub),
            mailbox_id: compute_mailbox_id(peer_kp.ed_pub.clone()).unwrap(),
            verified: false,
            blocked: false,
            added_at_ms: 1_000,
        };
        let now_ms = 1_760_000_000_000i64;
        // Opt-in disabled by default: emits zero heartbeats
        assert!(build_sealed_presence_heartbeats(
            &sender_id,
            std::slice::from_ref(&friend),
            false,
            now_ms
        )
        .is_empty());

        let packets = build_sealed_presence_heartbeats(&sender_id, &[friend], true, now_ms);
        assert_eq!(packets.len(), 1);
        let opened = open_invite(peer_kp.x_priv, packets[0].1.clone()).unwrap();
        let auth_ed = hex_encode(&opened.inviter_ed_pub);
        let frame: JamFrame = decode_cbor(&opened.payload).unwrap();
        assert_eq!(frame.frame_type, JamFrameType::PRESENCE_HEARTBEAT);
        let hb: PresenceHeartbeatPayload = decode_cbor(&frame.payload).unwrap();

        let mut seen = HashMap::new();
        assert!(validate_presence_heartbeat(
            &hb,
            &auth_ed,
            &mut seen,
            now_ms + 500
        ));
        // Replay rejected
        assert!(!validate_presence_heartbeat(
            &hb,
            &auth_ed,
            &mut seen,
            now_ms + 600
        ));
        // Online window holds until PRESENCE_STALE_AFTER_MS (95s) and drops afterward
        assert!(is_friend_presence_online(
            now_ms,
            now_ms + PRESENCE_STALE_AFTER_MS
        ));
        assert!(!is_friend_presence_online(
            now_ms,
            now_ms + PRESENCE_STALE_AFTER_MS + 1
        ));
    }

    #[test]
    fn desktop_draw_on_pause_syncs_and_clears_on_play() {
        let (tx, _rx) = mpsc::channel();
        let mut host = make_test_worker(true);
        let mut guest = make_test_worker(false);

        host.host_playing = false;
        handle_cmd(
            &mut host,
            JamCmd::SendDrawStroke {
                stroke_id: "d-1".into(),
                color_idx: 1,
                points: vec![DrawPoint { x: 0.1, y: 0.2 }, DrawPoint { x: 0.9, y: 0.8 }],
            },
            &tx,
        );
        assert_eq!(host.draw_strokes.len(), 1);
        assert_eq!(host.draw_strokes[0].stroke_dp, DRAW_STROKE_DP);

        let payload = encode_cbor(&host.draw_strokes[0]).unwrap();
        let frame_bytes = encode_cbor(&JamFrame {
            v: 1,
            seq: 1,
            frame_type: JamFrameType::DRAW_STROKE,
            sent_at: 100,
            payload,
        })
        .unwrap();
        handle_decrypted_frame(&mut guest, "host-1", &frame_bytes, &tx);
        assert_eq!(guest.draw_strokes.len(), 1);
        assert_eq!(guest.draw_strokes[0].color_idx, 1);

        // Resuming playback clears strokes cleanly on host and guest
        handle_cmd(
            &mut host,
            JamCmd::UpdateHostPlayback {
                playing: true,
                pos_ms: 1_000,
                rate: 1.0,
            },
            &tx,
        );
        assert!(host.draw_strokes.is_empty());

        let clear_bytes = encode_cbor(&JamFrame {
            v: 1,
            seq: 2,
            frame_type: JamFrameType::DRAW_CLEAR,
            sent_at: 200,
            payload: Vec::new(),
        })
        .unwrap();
        handle_decrypted_frame(&mut guest, "host-1", &clear_bytes, &tx);
        assert!(guest.draw_strokes.is_empty());
    }

    #[test]
    fn desktop_voice_push_to_talk_ducking_and_per_person_mute() {
        let mut host = make_test_worker(true);
        let mut guest = make_test_worker(false);
        let (tx, _rx) = mpsc::channel();
        guest.local_uid = "guest-1".into();
        guest.host_uid = "host-1".into();

        // Push-to-talk default & unducked volume
        assert!(!guest.voice_open_mic);
        assert_eq!(host.current_video_duck_factor(), 1.0);

        // Guest enables open mic -> starts speaking -> emits VOICE_STATE to host -> 40% duck
        handle_cmd(&mut guest, JamCmd::SetVoiceOpenMic(true), &tx);
        assert!(guest.voice_open_mic);
        assert!(guest.local_voice_speaking);
        let payload = encode_cbor(&VoiceStatePayload {
            participant_id: "guest-1".into(),
            speaking: true,
            open_mic: true,
        })
        .unwrap();
        let frame_bytes = encode_cbor(&JamFrame {
            v: 1,
            seq: 1,
            frame_type: JamFrameType::VOICE_STATE,
            sent_at: 100,
            payload,
        })
        .unwrap();
        handle_decrypted_frame(&mut host, "guest-1", &frame_bytes, &tx);
        assert!(host.speaking_peer_ids.contains("guest-1"));
        assert!((host.current_video_duck_factor() - VOICE_DUCK_FACTOR).abs() < 0.001);

        // Muting guest-1 restores 1.0 video factor on host
        handle_cmd(
            &mut host,
            JamCmd::SetPeerVoiceMuted {
                peer_id: "guest-1".into(),
                muted: true,
            },
            &tx,
        );
        assert!((host.current_video_duck_factor() - 1.0).abs() < 0.001);

        // Turning off open mic on guest stops speaking automatically
        handle_cmd(&mut guest, JamCmd::SetVoiceOpenMic(false), &tx);
        assert!(!guest.voice_open_mic);
        assert!(!guest.local_voice_speaking);
    }

    #[test]
    fn cross_device_resume_sync_is_e2ee_opaque_and_keyed_by_fingerprint() {
        let sender_kp = generate_identity();
        let receiver_kp = generate_identity();
        let sender_id = StoredIdentity {
            ed_priv_hex: hex_encode(&sender_kp.ed_priv),
            ed_pub_hex: hex_encode(&sender_kp.ed_pub),
            x_priv_hex: hex_encode(&sender_kp.x_priv),
            x_pub_hex: hex_encode(&sender_kp.x_pub),
        };
        let receiver_friend = DesktopFriend {
            friend_id: compute_friend_id(receiver_kp.ed_pub.clone()).unwrap(),
            display_name: "My Phone".into(),
            ed_pub_hex: hex_encode(&receiver_kp.ed_pub),
            x_pub_hex: hex_encode(&receiver_kp.x_pub),
            mailbox_id: compute_mailbox_id(receiver_kp.ed_pub.clone()).unwrap(),
            verified: true,
            blocked: false,
            added_at_ms: 1_000,
        };
        let fp = "b".repeat(64);
        let now_ms = 1_760_000_000_000i64;
        let packets = build_sealed_resume_sync_packets(
            &sender_id,
            std::slice::from_ref(&receiver_friend),
            &fp,
            98_765_432,
            125_000,
            2_400_000,
            now_ms,
        );
        assert_eq!(packets.len(), 2); // friend + own mailbox
        let (_, sealed_to_phone) = packets
            .iter()
            .find(|(mb, _)| *mb == receiver_friend.mailbox_id)
            .expect("packet targeted to paired device mailbox");
        let ciphertext_lossy = String::from_utf8_lossy(sealed_to_phone);
        assert!(!ciphertext_lossy.contains(&fp));
        assert!(!ciphertext_lossy.contains("125000"));
        assert!(!ciphertext_lossy.contains(RESUME_SYNC_KIND_V1));

        let opened = open_invite(receiver_kp.x_priv, sealed_to_phone.clone()).unwrap();
        let auth_ed: String = opened
            .inviter_ed_pub
            .iter()
            .map(|b| format!("{b:02x}"))
            .collect();
        let mut nonces = HashMap::new();
        let parsed = try_parse_and_verify_resume_sync_envelope(
            &opened.payload,
            &auth_ed,
            &mut nonces,
            now_ms + 500,
        )
        .expect("valid resume sync envelope");
        assert_eq!(parsed.fp, fp);
        assert_eq!(parsed.pos_ms, 125_000);
        // Replay blocked
        assert!(try_parse_and_verify_resume_sync_envelope(
            &opened.payload,
            &auth_ed,
            &mut nonces,
            now_ms + 600,
        )
        .is_none());
    }

    #[test]
    fn link_based_streaming_works_even_over_aead_relay_and_syncs_queue_links() {
        // 1. Deterministic link fingerprint & queue link encoding roundtrip
        let yt = "https://www.youtube.com/watch?v=dQw4w9WgXcQ";
        let fp_host = link_fingerprint(yt, 212_000);
        let fp_guest = link_fingerprint(yt, 212_000);
        assert_eq!(
            compare_fingerprints(&fp_host, &fp_guest),
            FileMatchResult::MatchExact
        );
        let qid = encode_queue_link_item_id(yt);
        assert_eq!(decode_queue_link_item_id(&qid).as_deref(), Some(yt));
        assert_eq!(decode_queue_link_item_id("regular-item-id"), None);

        // 2. Guest with relay_only=true (Hide My IP) receives STREAM_META with external_url
        //    and resolves cleanly without being blocked by AEAD_RELAY_STREAM_BLOCKED_MSG.
        let mut guest = make_test_worker(false);
        guest.relay_only = true;
        guest.nameplate = "5511".into();
        let meta = StreamMetaPayload {
            stream_id: String::new(),
            file_size_bytes: 0,
            chunk_size_bytes: FAST_STREAM_CHUNK_BYTES as i32,
            mime_type: "video/mp4".into(),
            duration_ms: 45_000,
            title_hint: "Shared Direct Clip".into(),
            resolution_label: "Direct Video".into(),
            bitrate_bps: 0,
            poster_webp_b64: String::new(),
            stream_limit_reached: false,
            source_peer_id: "host-1".into(),
            external_url: "https://127.0.0.1:9/shared_clip.mp4".into(),
            platform_label: "Direct Video".into(),
        };
        let meta_frame = JamFrame {
            v: 1,
            seq: 1,
            frame_type: JamFrameType::STREAM_META,
            sent_at: 100,
            payload: encode_cbor(&meta).unwrap(),
        };
        let (gtx, grx) = mpsc::channel();
        handle_decrypted_frame_with_origin(
            &mut guest,
            "host-1",
            &encode_cbor(&meta_frame).unwrap(),
            true,
            &gtx,
        );
        let evs: Vec<JamEvent> = grx.try_iter().collect();
        assert!(
            !evs.iter()
                .any(|e| matches!(e, JamEvent::Toast(m) if m == AEAD_RELAY_STREAM_BLOCKED_MSG)),
            "Link-based streaming must not be blocked over AEAD relay"
        );
        assert!(
            evs.iter().any(|e| matches!(
                e,
                JamEvent::LinkStreamReady(r)
                    if r.canonical_url == "https://127.0.0.1:9/shared_clip.mp4"
                        && r.stream_url == "https://127.0.0.1:9/shared_clip.mp4"
            )),
            "Guest should emit LinkStreamReady for incoming external link"
        );
        assert_eq!(
            guest.external_link_url.as_deref(),
            Some("https://127.0.0.1:9/shared_clip.mp4")
        );
        assert_eq!(guest.current_stream_blocked_reason(), None);
        assert!(matches!(guest.phase, JamPhaseView::InSession));

        // 3. Host accepts REQ_CHANGE_VIDEO carrying external_url from authorized guest
        let mut host = make_test_worker(true);
        host.allow_viewer_video_change = true;
        host.participants.push(JamParticipantView {
            id: "guest-1".into(),
            display_name: "Guest".into(),
            is_host: false,
            file_matched: true,
            is_buffering: false,
            ed_pub_hex: String::new(),
            x_pub_hex: String::new(),
            friend_save: FriendSaveStatus::None,
            can_control: true,
            catching_up: false,
        });
        let (htx, hrx) = mpsc::channel();
        let req_change = JamFrame {
            v: 1,
            seq: 2,
            frame_type: JamFrameType::REQ_CHANGE_VIDEO,
            sent_at: 200,
            payload: encode_cbor(&StreamMetaPayload {
                source_peer_id: "guest-1".into(),
                external_url: "https://127.0.0.1:9/next_clip.mp4".into(),
                platform_label: "Direct Video".into(),
                title_hint: "Next Clip".into(),
                ..meta
            })
            .unwrap(),
        };
        handle_decrypted_frame(
            &mut host,
            "guest-1",
            &encode_cbor(&req_change).unwrap(),
            &htx,
        );
        assert_eq!(
            host.external_link_url.as_deref(),
            Some("https://127.0.0.1:9/next_clip.mp4")
        );
        assert!(hrx.try_iter().any(|e| matches!(
            e,
            JamEvent::LinkStreamReady(r) if r.stream_url == "https://127.0.0.1:9/next_clip.mp4"
        )));
    }

    #[test]
    fn host_block_cache_serves_sequential_chunks_from_readahead_and_handles_eof() {
        let tmp = std::env::temp_dir().join("gx_jam_block_cache_test.bin");
        let payload: Vec<u8> = (0..(600 * 1024 + 37)).map(|i| (i % 251) as u8).collect();
        std::fs::write(&tmp, &payload).unwrap();

        let mut cache = HostBlockCache::default();
        let (c0, eof0) = cache.read_chunk(&tmp, 0, FAST_STREAM_CHUNK_BYTES).unwrap();
        assert_eq!(c0.len(), FAST_STREAM_CHUNK_BYTES);
        assert_eq!(c0, payload[..FAST_STREAM_CHUNK_BYTES]);
        assert!(!eof0);
        // Entire file fit within one 2 MiB read-ahead block.
        assert_eq!(cache.block_data.len(), payload.len());

        let (c1, eof1) = cache
            .read_chunk(
                &tmp,
                FAST_STREAM_CHUNK_BYTES as u64,
                FAST_STREAM_CHUNK_BYTES,
            )
            .unwrap();
        assert_eq!(
            c1,
            payload[FAST_STREAM_CHUNK_BYTES..FAST_STREAM_CHUNK_BYTES * 2]
        );
        assert!(!eof1);

        let tail_off = (FAST_STREAM_CHUNK_BYTES * 2) as u64;
        let (c2, eof2) = cache
            .read_chunk(&tmp, tail_off, FAST_STREAM_CHUNK_BYTES)
            .unwrap();
        assert_eq!(c2, payload[tail_off as usize..]);
        assert!(eof2);

        cache.reset();
        let _ = std::fs::remove_file(&tmp);
    }
}
