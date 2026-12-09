//! Pure sans-IO WebRTC ICE / TURN / DataChannel (`ctrl`) peer engine backed by `str0m`.
//! Mirrors Android's `WebRtcTransport.kt` wire signaling format (`EncryptedSignalMessage` inside `AEAD_SIGNAL`)
//! and enforces `Hide My IP` (`relay_only`) by stripping `host`/`srflx`/`prflx` candidates.

use std::net::{IpAddr, SocketAddr};
use std::time::{Duration, Instant};

use serde::{Deserialize, Serialize};
pub use str0m::change::SdpPendingOffer;
use str0m::channel::ChannelId;
use str0m::format::Codec;
use str0m::media::{Direction, MediaKind, MediaTime, Mid};
use str0m::net::{Protocol, Receive};
use str0m::{Candidate, Event, IceConnectionState, Input, Output, Rtc};

use crate::error::JamError;
use crate::transport::JamConnectionKind;

pub const CTRL_CHANNEL_LABEL: &str = "ctrl";

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct EncryptedSignalMessage {
    #[serde(rename = "type")]
    pub msg_type: String, // "OFFER", "ANSWER", "ICE"
    #[serde(default)]
    pub sdp: String,
    #[serde(default)]
    pub sdp_mid: String,
    #[serde(default)]
    pub sdp_m_line_index: i32,
    #[serde(default)]
    pub candidate: String,
}

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq, Eq)]
pub struct TurnIceServerSpec {
    #[serde(default)]
    pub urls: Vec<String>,
    #[serde(default)]
    pub username: Option<String>,
    #[serde(default)]
    pub credential: Option<String>,
}

/// Returns true iff an SDP/trickle ICE candidate line has type `relay`.
pub fn is_relay_ice_candidate(candidate_sdp: &str) -> bool {
    let tokens: Vec<&str> = candidate_sdp.split_whitespace().collect();
    let mut found_typ = false;
    for pair in tokens.windows(2) {
        if pair[0].eq_ignore_ascii_case("typ") {
            found_typ = true;
            if !pair[1].eq_ignore_ascii_case("relay") {
                return false;
            }
        }
    }
    found_typ
}

/// Strips non-`relay` candidates from SDP text when `relay_only` is enabled.
pub fn sanitize_sdp_for_relay_only(sdp: &str, relay_only: bool) -> String {
    if !relay_only || sdp.is_empty() {
        return sdp.to_string();
    }
    let sep = if sdp.contains("\r\n") { "\r\n" } else { "\n" };
    let lines: Vec<&str> = sdp
        .split(['\n'])
        .map(|l| l.trim_end_matches('\r'))
        .filter(|l| {
            let trimmed = l.trim_start();
            if trimmed.len() >= 12 && trimmed[..12].eq_ignore_ascii_case("a=candidate:") {
                is_relay_ice_candidate(trimmed)
            } else {
                true
            }
        })
        .collect();
    let mut out = lines.join(sep);
    if !out.ends_with(sep) && sdp.ends_with('\n') {
        out.push_str(sep);
    }
    out
}

/// Filters ICE servers to `turn:` / `turns:` only when `relay_only` is enabled.
pub fn filter_ice_servers(
    servers: &[TurnIceServerSpec],
    relay_only: bool,
) -> Vec<TurnIceServerSpec> {
    servers
        .iter()
        .filter_map(|s| {
            let urls: Vec<String> = if relay_only {
                s.urls
                    .iter()
                    .filter(|u| {
                        let low = u.trim().to_ascii_lowercase();
                        low.starts_with("turn:") || low.starts_with("turns:")
                    })
                    .cloned()
                    .collect()
            } else {
                s.urls
                    .iter()
                    .filter(|u| !u.trim().is_empty())
                    .cloned()
                    .collect()
            };
            if urls.is_empty() {
                None
            } else {
                Some(TurnIceServerSpec {
                    urls,
                    username: s.username.clone(),
                    credential: s.credential.clone(),
                })
            }
        })
        .collect()
}

#[derive(Debug)]
pub enum WebRtcAction {
    TransmitUdp {
        source: Option<SocketAddr>,
        destination: SocketAddr,
        contents: Vec<u8>,
    },
    SendSignalJson(String),
    Connected(JamConnectionKind),
    Disconnected(String),
    ChannelData(Vec<u8>),
    AudioFrame(Vec<u8>),
    TimeoutAt(Instant),
}

pub struct Str0mPeer {
    pub peer_id: String,
    pub is_offerer: bool,
    pub relay_only: bool,
    rtc: Rtc,
    ctrl_channel_id: Option<ChannelId>,
    audio_mid: Option<Mid>,
    voice_transmitting: bool,
    voice_muted: bool,
    ctrl_open: bool,
    connected_emitted: bool,
    last_signal_candidates: Vec<String>,
    remote_relayed_seen: bool,
}

impl Str0mPeer {
    pub fn new(peer_id: String, is_offerer: bool, relay_only: bool, now: Instant) -> Self {
        let rtc = Rtc::new(now);
        Self {
            peer_id,
            is_offerer,
            relay_only,
            rtc,
            ctrl_channel_id: None,
            audio_mid: None,
            voice_transmitting: false,
            voice_muted: false,
            ctrl_open: false,
            connected_emitted: false,
            last_signal_candidates: Vec::new(),
            remote_relayed_seen: false,
        }
    }

    pub fn is_open(&self) -> bool {
        self.ctrl_open
    }

    pub fn accepts_packet(
        &self,
        now: Instant,
        source: SocketAddr,
        destination: SocketAddr,
        contents: &[u8],
    ) -> bool {
        Receive::new(Protocol::Udp, source, destination, contents)
            .is_ok_and(|recv| self.rtc.accepts(&Input::Receive(now, recv)))
    }

    /// Adds a local host UDP candidate when `relay_only == false`. Suppressed under Hide My IP.
    pub fn add_local_host_candidate(&mut self, addr: SocketAddr) -> Option<EncryptedSignalMessage> {
        if self.relay_only {
            return None;
        }
        let cand = Candidate::host(addr, "udp").ok()?;
        let sdp_cand = format!("candidate:{}", cand.to_sdp_string());
        self.rtc.add_local_candidate(cand)?;
        self.last_signal_candidates.push(sdp_cand.clone());
        Some(EncryptedSignalMessage {
            msg_type: "ICE".into(),
            sdp: String::new(),
            sdp_mid: "0".into(),
            sdp_m_line_index: 0,
            candidate: sdp_cand,
        })
    }

    /// Adds a local STUN server-reflexive candidate when `relay_only == false`.
    pub fn add_local_srflx_candidate(
        &mut self,
        addr: SocketAddr,
        base: SocketAddr,
    ) -> Option<EncryptedSignalMessage> {
        if self.relay_only {
            return None;
        }
        let cand = Candidate::server_reflexive(addr, base, "udp").ok()?;
        let sdp_cand = format!("candidate:{}", cand.to_sdp_string());
        self.rtc.add_local_candidate(cand)?;
        self.last_signal_candidates.push(sdp_cand.clone());
        Some(EncryptedSignalMessage {
            msg_type: "ICE".into(),
            sdp: String::new(),
            sdp_mid: "0".into(),
            sdp_m_line_index: 0,
            candidate: sdp_cand,
        })
    }

    /// Adds a local TURN relayed UDP candidate (permitted under Hide My IP / `relay_only == true`).
    pub fn add_local_relayed_candidate(
        &mut self,
        relayed_addr: SocketAddr,
        base: SocketAddr,
    ) -> Option<EncryptedSignalMessage> {
        let cand = Candidate::relayed(relayed_addr, base, "udp").ok()?;
        let sdp_cand = format!("candidate:{}", cand.to_sdp_string());
        self.rtc.add_local_candidate(cand)?;
        self.last_signal_candidates.push(sdp_cand.clone());
        Some(EncryptedSignalMessage {
            msg_type: "ICE".into(),
            sdp: String::new(),
            sdp_mid: "0".into(),
            sdp_m_line_index: 0,
            candidate: sdp_cand,
        })
    }

    /// Initiates WebRTC offer creation with an ordered reliable `ctrl` DataChannel.
    pub fn create_offer(&mut self) -> Result<EncryptedSignalMessage, JamError> {
        if !self.is_offerer {
            return Err(JamError::InvalidState {
                msg: "Only offerer creates initial WebRTC offer".into(),
            });
        }
        let mut sdp = self.rtc.sdp_api();
        let cid = sdp.add_channel(CTRL_CHANNEL_LABEL.into());
        self.ctrl_channel_id = Some(cid);
        let Some((offer, _pending)) = sdp.apply() else {
            return Err(JamError::Transport {
                msg: "str0m failed to produce SDP offer".into(),
            });
        };
        let offer_str = offer.to_sdp_string();
        let clean = sanitize_sdp_for_relay_only(&offer_str, self.relay_only);
        // Save the offer line for follow-up accept_answer via serialized pending JSON if needed:
        // Note: str0m SdpPendingOffer is stored on caller or inside PendingOffer holder.
        Ok(EncryptedSignalMessage {
            msg_type: "OFFER".into(),
            sdp: clean,
            sdp_mid: String::new(),
            sdp_m_line_index: 0,
            candidate: String::new(),
        })
    }

    /// Initiates offer and keeps `SdpPendingOffer` inside a wrapper helper; see `Str0mSession`.
    pub fn create_offer_pending(
        &mut self,
    ) -> Result<(EncryptedSignalMessage, str0m::change::SdpPendingOffer), JamError> {
        let mut sdp = self.rtc.sdp_api();
        let cid = sdp.add_channel(CTRL_CHANNEL_LABEL.into());
        self.ctrl_channel_id = Some(cid);
        let Some((offer, pending)) = sdp.apply() else {
            return Err(JamError::Transport {
                msg: "str0m failed to apply channel offer".into(),
            });
        };
        let clean = sanitize_sdp_for_relay_only(&offer.to_sdp_string(), self.relay_only);
        Ok((
            EncryptedSignalMessage {
                msg_type: "OFFER".into(),
                sdp: clean,
                sdp_mid: String::new(),
                sdp_m_line_index: 0,
                candidate: String::new(),
            },
            pending,
        ))
    }

    /// Initiates WebRTC offer with both ordered `ctrl` DataChannel and bidirectional Opus audio m-line.
    pub fn create_voice_offer_pending(
        &mut self,
    ) -> Result<(EncryptedSignalMessage, str0m::change::SdpPendingOffer), JamError> {
        let mut sdp = self.rtc.sdp_api();
        let mid = sdp.add_media(
            MediaKind::Audio,
            Direction::SendRecv,
            Some("gx-voice".into()),
            Some("gx-voice-audio".into()),
            None,
        );
        self.audio_mid = Some(mid);
        let cid = sdp.add_channel(CTRL_CHANNEL_LABEL.into());
        self.ctrl_channel_id = Some(cid);
        let Some((offer, pending)) = sdp.apply() else {
            return Err(JamError::Transport {
                msg: "str0m failed to apply voice offer".into(),
            });
        };
        let clean = sanitize_sdp_for_relay_only(&offer.to_sdp_string(), self.relay_only);
        Ok((
            EncryptedSignalMessage {
                msg_type: "OFFER".into(),
                sdp: clean,
                sdp_mid: String::new(),
                sdp_m_line_index: 0,
                candidate: String::new(),
            },
            pending,
        ))
    }

    pub fn set_voice_transmitting(&mut self, transmitting: bool) {
        self.voice_transmitting = transmitting;
    }

    pub fn set_voice_muted(&mut self, muted: bool) {
        self.voice_muted = muted;
    }

    pub fn is_voice_muted(&self) -> bool {
        self.voice_muted
    }

    pub fn audio_mid(&self) -> Option<Mid> {
        self.audio_mid
    }

    pub fn write_audio_frame(
        &mut self,
        now: Instant,
        rtp_samples: u64,
        opus_bytes: &[u8],
    ) -> Result<bool, JamError> {
        if !self.voice_transmitting {
            return Ok(false);
        }
        let Some(mid) = self.audio_mid else {
            return Ok(false);
        };
        let Some(pt) = self
            .rtc
            .codec_config()
            .params()
            .iter()
            .find(|p| p.spec().codec == Codec::Opus)
            .map(|p| p.pt())
        else {
            return Ok(false);
        };
        let Some(writer) = self.rtc.writer(mid) else {
            return Ok(false);
        };
        writer
            .write(
                pt,
                now,
                MediaTime::from_90khz(rtp_samples * 90 / 48),
                opus_bytes,
            )
            .map_err(|e| JamError::Transport {
                msg: format!("str0m audio write failed: {e}"),
            })?;
        Ok(true)
    }

    pub fn accept_offer(&mut self, offer_sdp: &str) -> Result<EncryptedSignalMessage, JamError> {
        let sanitized_in = sanitize_sdp_for_relay_only(offer_sdp, self.relay_only);
        let offer = str0m::change::SdpOffer::from_sdp_string(&sanitized_in).map_err(|e| {
            JamError::Transport {
                msg: format!("Invalid remote SDP offer: {e}"),
            }
        })?;
        let answer = self
            .rtc
            .sdp_api()
            .accept_offer(offer)
            .map_err(|e| JamError::Transport {
                msg: format!("str0m accept_offer failed: {e}"),
            })?;
        let clean = sanitize_sdp_for_relay_only(&answer.to_sdp_string(), self.relay_only);
        Ok(EncryptedSignalMessage {
            msg_type: "ANSWER".into(),
            sdp: clean,
            sdp_mid: String::new(),
            sdp_m_line_index: 0,
            candidate: String::new(),
        })
    }

    pub fn accept_answer(
        &mut self,
        pending: str0m::change::SdpPendingOffer,
        answer_sdp: &str,
    ) -> Result<(), JamError> {
        let sanitized_in = sanitize_sdp_for_relay_only(answer_sdp, self.relay_only);
        let answer = str0m::change::SdpAnswer::from_sdp_string(&sanitized_in).map_err(|e| {
            JamError::Transport {
                msg: format!("Invalid remote SDP answer: {e}"),
            }
        })?;
        self.rtc
            .sdp_api()
            .accept_answer(pending, answer)
            .map_err(|e| JamError::Transport {
                msg: format!("str0m accept_answer failed: {e}"),
            })
    }

    pub fn add_remote_candidate_sdp(&mut self, cand_sdp: &str) -> Result<bool, JamError> {
        let trimmed = cand_sdp.trim().trim_start_matches("a=");
        if self.relay_only && !is_relay_ice_candidate(trimmed) {
            return Ok(false);
        }
        let parsed = Candidate::from_sdp_string(trimmed).map_err(|e| JamError::Transport {
            msg: format!("Invalid remote ICE candidate: {e}"),
        })?;
        if parsed.kind() == str0m::CandidateKind::Relayed {
            self.remote_relayed_seen = true;
        }
        self.rtc.add_remote_candidate(parsed);
        Ok(true)
    }

    pub fn send_ctrl(&mut self, data: &[u8]) -> Result<bool, JamError> {
        let Some(cid) = self.ctrl_channel_id else {
            return Err(JamError::InvalidState {
                msg: "WebRTC ctrl channel not yet allocated".into(),
            });
        };
        let Some(mut ch) = self.rtc.channel(cid) else {
            return Err(JamError::InvalidState {
                msg: "WebRTC ctrl channel not open".into(),
            });
        };
        ch.write(true, data).map_err(|e| JamError::Transport {
            msg: format!("str0m channel write failed: {e}"),
        })
    }

    pub fn handle_receive(
        &mut self,
        now: Instant,
        source: SocketAddr,
        destination: SocketAddr,
        contents: &[u8],
    ) -> Result<(), JamError> {
        let recv = Receive::new(Protocol::Udp, source, destination, contents).map_err(|e| {
            JamError::Transport {
                msg: format!("str0m Receive parse error: {e}"),
            }
        })?;
        self.rtc
            .handle_input(Input::Receive(now, recv))
            .map_err(|e| JamError::Transport {
                msg: format!("str0m handle_input failed: {e}"),
            })
    }

    pub fn handle_timeout(&mut self, now: Instant) -> Result<(), JamError> {
        self.rtc
            .handle_input(Input::Timeout(now))
            .map_err(|e| JamError::Transport {
                msg: format!("str0m timeout failed: {e}"),
            })
    }

    pub fn poll_actions(&mut self, now: Instant) -> Vec<WebRtcAction> {
        let mut actions = Vec::new();
        loop {
            match self.rtc.poll_output() {
                Ok(Output::Timeout(at)) => {
                    actions.push(WebRtcAction::TimeoutAt(if at <= now {
                        now + Duration::from_millis(10)
                    } else {
                        at
                    }));
                    break;
                }
                Ok(Output::Transmit(tx)) => {
                    actions.push(WebRtcAction::TransmitUdp {
                        source: tx.source.into(),
                        destination: tx.destination,
                        contents: tx.contents.to_vec(),
                    });
                }
                Ok(Output::Event(ev)) => match ev {
                    Event::Connected => {}
                    Event::IceConnectionStateChange(state) => {
                        if matches!(state, IceConnectionState::Disconnected)
                            && self.connected_emitted
                        {
                            self.connected_emitted = false;
                            self.ctrl_open = false;
                            actions.push(WebRtcAction::Disconnected("ICE disconnected".into()));
                        }
                    }
                    Event::ChannelOpen(cid, label) => {
                        if label == CTRL_CHANNEL_LABEL || self.ctrl_channel_id.is_none() {
                            self.ctrl_channel_id = Some(cid);
                            self.ctrl_open = true;
                            if !self.connected_emitted {
                                self.connected_emitted = true;
                                let kind = if self.relay_only || self.remote_relayed_seen {
                                    JamConnectionKind::WebRtcTurn
                                } else {
                                    JamConnectionKind::WebRtcP2p
                                };
                                actions.push(WebRtcAction::Connected(kind));
                            }
                        }
                    }
                    Event::ChannelData(cd) => {
                        actions.push(WebRtcAction::ChannelData(cd.data));
                    }
                    Event::MediaAdded(ma) => {
                        if ma.kind == MediaKind::Audio && self.audio_mid.is_none() {
                            self.audio_mid = Some(ma.mid);
                        }
                    }
                    Event::MediaData(md) => {
                        if !self.voice_muted {
                            actions.push(WebRtcAction::AudioFrame(md.data.to_vec()));
                        }
                    }
                    Event::ChannelClose(cid) => {
                        if self.ctrl_channel_id == Some(cid) {
                            self.ctrl_open = false;
                            actions.push(WebRtcAction::Disconnected("ctrl channel closed".into()));
                        }
                    }
                    Event::Closed => {
                        self.ctrl_open = false;
                        actions.push(WebRtcAction::Disconnected("WebRTC closed".into()));
                    }
                    _ => {}
                },
                Err(e) => {
                    actions.push(WebRtcAction::Disconnected(format!("str0m error: {e}")));
                    break;
                }
            }
        }
        actions
    }

    pub fn local_addr_hint(ip: IpAddr, port: u16) -> SocketAddr {
        SocketAddr::new(ip, port)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn voice_offer_negotiates_opus_audio_and_respects_relay_only_and_mute() {
        let now = Instant::now();
        let mut offerer = Str0mPeer::new("guest".into(), true, false, now);
        let (offer, _pending) = offerer.create_voice_offer_pending().unwrap();
        assert!(offer.sdp.contains("m=audio"));
        assert!(offer.sdp.contains("opus"));
        assert!(!offerer.voice_muted);

        offerer.set_voice_transmitting(true);
        assert!(offerer.voice_transmitting);
        offerer.set_voice_muted(true);
        assert!(offerer.voice_muted);

        let mut relay_peer = Str0mPeer::new("host".into(), false, true, now);
        assert!(relay_peer
            .add_local_host_candidate("192.168.1.50:5555".parse().unwrap())
            .is_none());
        assert!(!relay_peer
            .add_remote_candidate_sdp("candidate:1 1 UDP 2122260223 192.168.1.5 12345 typ host")
            .unwrap());
        assert!(relay_peer
            .add_remote_candidate_sdp("candidate:2 1 UDP 16777215 198.51.100.2 3478 typ relay")
            .unwrap());
    }
}
