use std::collections::{HashMap, HashSet};
use std::net::{Ipv4Addr, SocketAddr, SocketAddrV4};

use gx_crypto::channel::JamSessionCrypto;

use crate::error::JamError;
use crate::protocol::{
    decode_cbor, encode_cbor, JamFrame, JamFrameType, StreamChunkDataPayload,
    UdpChunkFragmentPayload, MAX_AEAD_FRAME_BYTES,
};

pub const DEFAULT_ICE_FALLBACK_TIMEOUT_MS: i64 = 4_500;
pub const TCP_CONNECT_TIMEOUT_MS: u64 = 1_800;
pub const UDP_FRAG_BYTES: usize = 1_100;
pub const UDP_MAX_FRAG_COUNT: usize = 2_048;
pub const UDP_PUNCH_BURST_COUNT: usize = 10;
pub const UDP_PUNCH_INTERVAL_MS: u64 = 180;
pub const UDP_HOST_STAGGER_MS: u64 = 350;
pub const UDP_FRAG_EXPIRE_MS: i64 = 4_000;

pub const UDP_MAGIC_AUTH: u8 = 0x01;
pub const UDP_MAGIC_DATA: u8 = 0x02;
pub const UDP_MAGIC_FRAG: u8 = 0x03;

#[derive(Clone, Copy, PartialEq, Eq, Debug, Default, uniffi::Enum)]
pub enum JamConnectionKind {
    #[default]
    Unknown,
    DirectTcp,
    DirectUdp,
    WebRtcP2p,
    WebRtcTurn,
    AeadRelay,
}

impl JamConnectionKind {
    pub fn is_direct(self) -> bool {
        matches!(
            self,
            Self::DirectTcp | Self::DirectUdp | Self::WebRtcP2p | Self::WebRtcTurn
        )
    }

    pub fn label(self) -> &'static str {
        match self {
            Self::Unknown => "Connecting...",
            Self::DirectTcp => "Direct E2EE · TCP P2P",
            Self::DirectUdp => "Direct E2EE · UDP P2P",
            Self::WebRtcP2p => "Direct E2EE · WebRTC",
            Self::WebRtcTurn => "Relayed E2EE · TURN",
            Self::AeadRelay => "E2EE Relay",
        }
    }
}

/// Sans-IO per-peer transport mode tracker (Direct TCP/UDP, WebRTC P2P/TURN, and AEAD_RELAY fallback).
#[derive(Clone, Debug, Default)]
pub struct RelayFallbackTracker {
    peer_modes: HashMap<String, JamConnectionKind>,
    pending_since_ms: HashMap<String, i64>,
    fallback_timeout_ms: i64,
}

impl RelayFallbackTracker {
    pub fn new(fallback_timeout_ms: i64) -> Self {
        Self {
            peer_modes: HashMap::new(),
            pending_since_ms: HashMap::new(),
            fallback_timeout_ms: fallback_timeout_ms.max(500),
        }
    }

    pub fn register_pending_peer(&mut self, peer_id: &str, now_ms: i64, relay_only: bool) {
        if relay_only {
            self.peer_modes
                .insert(peer_id.to_string(), JamConnectionKind::AeadRelay);
            self.pending_since_ms.remove(peer_id);
        } else {
            self.peer_modes
                .entry(peer_id.to_string())
                .or_insert(JamConnectionKind::Unknown);
            self.pending_since_ms.insert(peer_id.to_string(), now_ms);
        }
    }

    pub fn mark_connected(&mut self, peer_id: &str, kind: JamConnectionKind) {
        self.pending_since_ms.remove(peer_id);
        self.peer_modes.insert(peer_id.to_string(), kind);
    }

    pub fn force_relay_fallback(&mut self, peer_id: &str) {
        self.pending_since_ms.remove(peer_id);
        self.peer_modes
            .insert(peer_id.to_string(), JamConnectionKind::AeadRelay);
    }

    /// Evaluates pending grace timers and returns peer IDs that fell back to `AEAD_RELAY`.
    pub fn poll_timeouts(&mut self, now_ms: i64) -> Vec<String> {
        let mut fell_back = Vec::new();
        let expired: Vec<String> = self
            .pending_since_ms
            .iter()
            .filter_map(|(id, since)| {
                let connected = self
                    .peer_modes
                    .get(id)
                    .is_some_and(|k| k.is_direct() && *k != JamConnectionKind::Unknown);
                if !connected && now_ms.saturating_sub(*since) >= self.fallback_timeout_ms {
                    Some(id.clone())
                } else {
                    None
                }
            })
            .collect();
        for id in expired {
            self.pending_since_ms.remove(&id);
            self.peer_modes
                .insert(id.clone(), JamConnectionKind::AeadRelay);
            fell_back.push(id);
        }
        fell_back
    }

    pub fn peer_kind(&self, peer_id: &str) -> JamConnectionKind {
        self.peer_modes
            .get(peer_id)
            .copied()
            .unwrap_or(JamConnectionKind::Unknown)
    }

    pub fn is_peer_relayed(&self, peer_id: &str) -> bool {
        self.peer_modes.get(peer_id) == Some(&JamConnectionKind::AeadRelay)
    }

    pub fn remove_peer(&mut self, peer_id: &str) {
        self.pending_since_ms.remove(peer_id);
        self.peer_modes.remove(peer_id);
    }

    pub fn overall_connection_kind(&self, relay_only_pref: bool) -> JamConnectionKind {
        if self
            .peer_modes
            .values()
            .any(|k| *k == JamConnectionKind::AeadRelay)
        {
            return JamConnectionKind::AeadRelay;
        }
        if relay_only_pref {
            if self
                .peer_modes
                .values()
                .any(|k| *k == JamConnectionKind::WebRtcTurn)
            {
                return JamConnectionKind::WebRtcTurn;
            }
            return JamConnectionKind::AeadRelay;
        }
        for k in [
            JamConnectionKind::DirectTcp,
            JamConnectionKind::DirectUdp,
            JamConnectionKind::WebRtcP2p,
            JamConnectionKind::WebRtcTurn,
        ] {
            if self.peer_modes.values().any(|p| *p == k) {
                return k;
            }
        }
        JamConnectionKind::Unknown
    }
}

/// Frames an encrypted AEAD TCP packet with a 4-byte big-endian length prefix.
pub fn frame_tcp_packet(aead_ciphertext: &[u8]) -> Result<Vec<u8>, JamError> {
    if aead_ciphertext.is_empty() || aead_ciphertext.len() > MAX_AEAD_FRAME_BYTES {
        return Err(JamError::Transport {
            msg: format!("TCP frame length out of bounds: {}", aead_ciphertext.len()),
        });
    }
    let mut out = Vec::with_capacity(4 + aead_ciphertext.len());
    out.extend_from_slice(&(aead_ciphertext.len() as u32).to_be_bytes());
    out.extend_from_slice(aead_ciphertext);
    Ok(out)
}

/// Attempts to consume a complete 4-byte BE length-prefixed AEAD packet from `rx_buf`.
pub fn try_pop_tcp_packet(rx_buf: &mut Vec<u8>) -> Result<Option<Vec<u8>>, JamError> {
    if rx_buf.len() < 4 {
        return Ok(None);
    }
    let len = u32::from_be_bytes([rx_buf[0], rx_buf[1], rx_buf[2], rx_buf[3]]) as usize;
    if len == 0 || len > MAX_AEAD_FRAME_BYTES {
        return Err(JamError::Transport {
            msg: format!("TCP packet length invalid: {len}"),
        });
    }
    if rx_buf.len() < 4 + len {
        return Ok(None);
    }
    let pkt = rx_buf[4..4 + len].to_vec();
    rx_buf.drain(..4 + len);
    Ok(Some(pkt))
}

/// Encodes an outbound CBOR frame into encrypted UDP datagrams (`UDP_MAGIC_DATA` or `UDP_MAGIC_FRAG` split at 1100B).
pub fn encode_udp_frame_datagrams(
    send_cipher: &JamSessionCrypto,
    frame: &JamFrame,
) -> Result<Vec<Vec<u8>>, JamError> {
    let cbor = encode_cbor(frame)?;
    if frame.frame_type == JamFrameType::STREAM_DATA && cbor.len() + 1 > UDP_FRAG_BYTES {
        let chunk = decode_cbor::<StreamChunkDataPayload>(&frame.payload)?;
        let total = chunk.data.len();
        let frag_count = total.div_ceil(UDP_FRAG_BYTES).max(1);
        if frag_count > UDP_MAX_FRAG_COUNT {
            return Err(JamError::Transport {
                msg: format!("Fragment count {frag_count} exceeds {UDP_MAX_FRAG_COUNT}"),
            });
        }
        let mut out = Vec::with_capacity(frag_count);
        for idx in 0..frag_count {
            let start = idx * UDP_FRAG_BYTES;
            let end = ((idx + 1) * UDP_FRAG_BYTES).min(total);
            let slice = if total == 0 {
                &[]
            } else {
                &chunk.data[start..end]
            };
            let frag = UdpChunkFragmentPayload {
                stream_id: chunk.stream_id.clone(),
                offset_bytes: chunk.offset_bytes,
                total_len: total as i32,
                frag_idx: idx as i32,
                frag_count: frag_count as i32,
                data: slice.to_vec(),
                eof: chunk.eof,
            };
            let fc = encode_cbor(&frag)?;
            let mut plain = Vec::with_capacity(1 + fc.len());
            plain.push(UDP_MAGIC_FRAG);
            plain.extend_from_slice(&fc);
            out.push(send_cipher.encrypt_frame(plain)?);
        }
        return Ok(out);
    }

    let mut plain = Vec::with_capacity(1 + cbor.len());
    plain.push(UDP_MAGIC_DATA);
    plain.extend_from_slice(&cbor);
    Ok(vec![send_cipher.encrypt_frame(plain)?])
}

#[derive(Debug)]
struct UdpFragBuf {
    total_len: usize,
    frag_count: usize,
    eof: bool,
    created_ms: i64,
    parts: Vec<Option<Vec<u8>>>,
    received: usize,
}

#[derive(Debug, PartialEq, Eq)]
pub enum DecodedUdpPlaintext {
    AuthToken(String),
    FrameCbor(Vec<u8>),
    PendingFragment,
}

/// Sans-IO UDP fragment reassembler & magic-byte dispatcher.
#[derive(Default)]
pub struct UdpFragmentAssembler {
    frags: HashMap<String, UdpFragBuf>,
}

impl UdpFragmentAssembler {
    pub fn process_plaintext(
        &mut self,
        peer_id: &str,
        plain: &[u8],
        now_ms: i64,
    ) -> Result<DecodedUdpPlaintext, JamError> {
        if plain.is_empty() {
            return Err(JamError::InvalidCbor {
                msg: "Empty UDP plaintext".into(),
            });
        }
        match plain[0] {
            UDP_MAGIC_AUTH => {
                let tok = std::str::from_utf8(&plain[1..]).map_err(|_| JamError::Transport {
                    msg: "Invalid UTF-8 auth token".into(),
                })?;
                Ok(DecodedUdpPlaintext::AuthToken(tok.to_string()))
            }
            UDP_MAGIC_DATA => Ok(DecodedUdpPlaintext::FrameCbor(plain[1..].to_vec())),
            UDP_MAGIC_FRAG => {
                let frag = decode_cbor::<UdpChunkFragmentPayload>(&plain[1..])?;
                let fc = frag.frag_count as usize;
                let fi = frag.frag_idx as usize;
                if frag.frag_count <= 0
                    || fc > UDP_MAX_FRAG_COUNT
                    || frag.frag_idx < 0
                    || fi >= fc
                    || frag.total_len < 0
                    || (frag.total_len as usize) > MAX_AEAD_FRAME_BYTES
                {
                    return Err(JamError::InvalidCbor {
                        msg: "Invalid UDP fragment bounds".into(),
                    });
                }
                if self.frags.len() > 512 {
                    self.frags
                        .retain(|_, v| now_ms - v.created_ms < UDP_FRAG_EXPIRE_MS);
                }
                let key = format!("{peer_id}|{}|{}", frag.stream_id, frag.offset_bytes);
                let entry = self.frags.entry(key.clone()).or_insert_with(|| UdpFragBuf {
                    total_len: frag.total_len as usize,
                    frag_count: fc,
                    eof: frag.eof,
                    created_ms: now_ms,
                    parts: vec![None; fc],
                    received: 0,
                });
                if fi >= entry.parts.len() {
                    return Err(JamError::InvalidCbor {
                        msg: "Mismatched fragment count".into(),
                    });
                }
                if entry.parts[fi].is_none() {
                    entry.parts[fi] = Some(frag.data);
                    entry.received += 1;
                }
                if entry.received < entry.frag_count {
                    return Ok(DecodedUdpPlaintext::PendingFragment);
                }
                let done = self.frags.remove(&key).expect("frag entry present");
                let mut assembled = Vec::with_capacity(done.total_len);
                for p in done.parts.into_iter().flatten() {
                    assembled.extend_from_slice(&p);
                }
                assembled.truncate(done.total_len);
                let cp = encode_cbor(&StreamChunkDataPayload {
                    stream_id: frag.stream_id,
                    offset_bytes: frag.offset_bytes,
                    data: assembled,
                    eof: done.eof,
                })?;
                let frame = JamFrame {
                    v: 1,
                    seq: 0,
                    frame_type: JamFrameType::STREAM_DATA,
                    sent_at: now_ms,
                    payload: cp,
                };
                Ok(DecodedUdpPlaintext::FrameCbor(encode_cbor(&frame)?))
            }
            other => Err(JamError::Transport {
                msg: format!("Unknown UDP magic byte {other:#04x}"),
            }),
        }
    }
}

pub fn build_stun_binding_request(txn_id: [u8; 12]) -> [u8; 20] {
    let mut req = [0u8; 20];
    req[0] = 0x00;
    req[1] = 0x01; // Binding Request
    req[4..8].copy_from_slice(&0x2112_A442u32.to_be_bytes());
    req[8..20].copy_from_slice(&txn_id);
    req
}

pub fn parse_stun_response(pkt: &[u8], expected_txn: &[u8; 12]) -> Option<String> {
    if pkt.len() < 20 || pkt[0] != 0x01 || pkt[1] != 0x01 || pkt[8..20] != expected_txn[..] {
        return None;
    }
    let msg_len = u16::from_be_bytes([pkt[2], pkt[3]]) as usize;
    let end = (20 + msg_len).min(pkt.len());
    let mut i = 20usize;
    let mut fallback_mapped: Option<String> = None;
    while i + 4 <= end {
        let attr_type = u16::from_be_bytes([pkt[i], pkt[i + 1]]);
        let attr_len = u16::from_be_bytes([pkt[i + 2], pkt[i + 3]]) as usize;
        i += 4;
        if i + attr_len > end {
            break;
        }
        if attr_type == 0x0020 && attr_len >= 8 && pkt[i + 1] == 0x01 {
            let xport = u16::from_be_bytes([pkt[i + 2], pkt[i + 3]]) ^ 0x2112;
            let xip =
                u32::from_be_bytes([pkt[i + 4], pkt[i + 5], pkt[i + 6], pkt[i + 7]]) ^ 0x2112_A442;
            let ip = Ipv4Addr::from(xip);
            return Some(SocketAddr::V4(SocketAddrV4::new(ip, xport)).to_string());
        } else if attr_type == 0x0001 && attr_len >= 8 && pkt[i + 1] == 0x01 {
            let port = u16::from_be_bytes([pkt[i + 2], pkt[i + 3]]);
            let ip = Ipv4Addr::new(pkt[i + 4], pkt[i + 5], pkt[i + 6], pkt[i + 7]);
            fallback_mapped = Some(SocketAddr::V4(SocketAddrV4::new(ip, port)).to_string());
        }
        let pad = (4 - (attr_len % 4)) % 4;
        i += attr_len + pad;
    }
    fallback_mapped
}

pub fn filter_relay_ice_endpoints(endpoints: &[String], relay_only: bool) -> Vec<String> {
    if relay_only {
        Vec::new()
    } else {
        let mut seen = HashSet::new();
        endpoints
            .iter()
            .filter(|e| seen.insert((*e).clone()))
            .cloned()
            .collect()
    }
}
