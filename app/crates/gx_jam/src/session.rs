use std::collections::{HashMap, HashSet, VecDeque};

use crate::clock_sync::ClockSync;
use crate::drift::{
    DriftController, DriftCorrection, HARD_SEEK_THRESHOLD_MS, SEEK_COOLDOWN_MS,
    SEEK_LEAD_COMPENSATION_MS, SMALL_SEEK_COOLDOWN_MS,
};
use crate::error::JamError;
use crate::protocol::{
    compare_fingerprints, decode_cbor, encode_cbor, frame_allowed_over_aead_relay,
    BufferingPayload, ChatPayload, ClockPingPayload, ClockPongPayload, DrawPoint,
    DrawStrokePayload, FileFingerprintPayload, FileMatchResult, HelloPayload, JamControlMode,
    JamFrame, JamFrameType, JamQueueOpKind, JamQueuePlaybackMode, ParticipantSummary,
    QueueOpPayload, QueueStatePayload, ReactPayload, ReadyAckPayload, ReadyCheckPayload,
    ReqRatePayload, ReqSeekPayload, RoomStatePayload, SharedQueueItem, SubtitleSharePayload,
    VoiceStatePayload, DRAW_MAX_POINTS_PER_STROKE, DRAW_MAX_STROKES, DRAW_STROKE_DP,
    HOST_LEFT_WAITING_MSG, MAX_PARTICIPANTS, MAX_SUBTITLE_SHARE_BYTES, PROTOCOL_VERSION_MAJOR,
    PROTOCOL_VERSION_MINOR, RECONNECTING_STATUS_MSG, VERSION_MISMATCH_MESSAGE, VOICE_DUCK_FACTOR,
};
use crate::transport::JamConnectionKind;

pub const PLAY_SCHEDULE_DELAY_MS: i64 = 180;
pub const READY_CHECK_TIMEOUT_MS: i64 = 15_000;
pub const READY_CHECK_COUNTDOWN_MS: i64 = 3_000;
pub const HEARTBEAT_INTERVAL_MS: i64 = 500;
pub const BUFFER_PAUSE_THRESHOLD_MS: i64 = 500;
pub const BUFFER_TOGGLE_WINDOW_MS: i64 = 10_000;
pub const SNAPSHOT_TICK_MS: i64 = 250;
pub const SESSION_RESUME_WINDOW_MS: i64 = 60_000;
pub const HOST_HANDOFF_GRACE_MS: i64 = 2_000;
pub const SLOW_GUEST_STALL_LIMIT: usize = 3;
pub const SLOW_GUEST_WINDOW_MS: i64 = 120_000;
pub const MAX_DIAGNOSTIC_CORRECTIONS: usize = 10;
pub const HOST_POLL_OVERRIDE_TOLERANCE_MS: i64 = 350;

#[derive(Clone, Copy, PartialEq, Eq, Debug, uniffi::Enum)]
pub enum JamSessionPhase {
    Idle,
    Connecting,
    Reconnecting,
    NeedsVideo,
    FileCheckReady,
    HostingLobby,
    InSession,
    WaitingForNewHost,
    Error,
}

#[derive(Clone, Debug, PartialEq, Eq, uniffi::Record)]
pub struct CorrectionEntry {
    pub at_ms: i64,
    pub kind: String,
    pub drift_ms: i64,
    pub detail: String,
}

#[derive(Clone, Debug, PartialEq, Eq, uniffi::Record)]
pub struct JamDiagnostics {
    pub path_type: JamConnectionKind,
    pub rtt_ms: i64,
    pub clock_offset_ms: i64,
    pub current_drift_ms: i64,
    pub last_corrections: Vec<CorrectionEntry>,
    pub bytes_in: u64,
    pub bytes_out: u64,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct ParticipantState {
    pub id: String,
    pub display_name: String,
    pub avatar_color: i32,
    pub is_host: bool,
    pub file_matched: bool,
    pub is_buffering: bool,
    pub can_control: bool,
    pub catching_up: bool,
    pub joined_order: u64,
    pub connected: bool,
    pub disconnected_at_ms: Option<i64>,
    pub resume_token_hex: String,
}

#[derive(Clone, Debug, PartialEq, Eq, uniffi::Record)]
pub struct PinnedReaction {
    pub id: i64,
    pub sender_id: String,
    pub sender_name: String,
    pub symbol: String,
    pub position_ms: i64,
}

#[derive(Clone, Debug, PartialEq, Eq, uniffi::Record)]
pub struct ReadyCheckStatus {
    pub check_id: String,
    pub active: bool,
    pub local_ready: bool,
    pub ready_count: u32,
    pub total_count: u32,
    pub ready_peer_ids: Vec<String>,
    pub remaining_wait_sec: i32,
    pub can_force_start: bool,
}

#[derive(Clone, Debug)]
pub struct SessionConfig {
    pub is_host: bool,
    pub local_uid: String,
    pub display_name: String,
    pub avatar_color: i32,
    pub host_uid: String,
    pub tight_sync: bool,
    pub pause_on_buffer: bool,
    pub relay_only: bool,
    pub initial_control_mode: JamControlMode,
    pub manual_control_mode: bool,
    pub allow_viewer_video_change: bool,
    pub ready_check_on_play: bool,
}

#[derive(Clone, Debug)]
pub struct SessionSnapshot {
    pub phase: JamSessionPhase,
    pub is_host: bool,
    pub host_uid: String,
    pub status_banner: Option<String>,
    pub error_message: Option<String>,
    pub file_match: FileMatchResult,
    pub duration_diff_ms: i64,
    pub room_playing: bool,
    pub room_rate: f32,
    pub room_position_ms: i64,
    pub control_mode: JamControlMode,
    pub waiting_for_name: Option<String>,
    pub drift_ms: i64,
    pub rtt_ms: i64,
    pub clock_synced: bool,
    pub pause_on_buffer: bool,
    pub allow_viewer_video_change: bool,
    pub active_source_peer_id: String,
    pub local_can_control: bool,
    pub participants: Vec<ParticipantState>,
    pub diagnostics: JamDiagnostics,
    pub ready_check: Option<ReadyCheckStatus>,
    pub countdown_sec: Option<i32>,
    pub pinned_reactions: Vec<PinnedReaction>,
    pub queue: Vec<SharedQueueItem>,
    pub local_can_add_queue: bool,
    pub queue_allow_members: bool,
    pub draw_strokes: Vec<DrawStrokePayload>,
    pub voice_open_mic: bool,
    pub local_voice_speaking: bool,
    pub speaking_peer_ids: Vec<String>,
    pub muted_voice_peer_ids: Vec<String>,
    pub video_duck_factor: f32,
}

#[derive(Clone, Debug)]
#[allow(clippy::large_enum_variant)]
pub enum JamOutput {
    SendFrameToPeer {
        peer_id: String,
        frame: JamFrame,
    },
    BroadcastFrame {
        frame: JamFrame,
    },
    PlayerPlay,
    PlayerPause,
    PlayerSeek {
        position_ms: i64,
    },
    PlayerSetSpeed {
        rate: f32,
    },
    ChatReceived {
        id: String,
        sender_id: String,
        sender_name: String,
        text: String,
        sent_at_ms: i64,
        is_local: bool,
    },
    ReactionReceived {
        id: i64,
        sender_id: String,
        sender_name: String,
        symbol: String,
        sent_at_ms: i64,
        position_ms: Option<i64>,
    },
    SubtitleReceived {
        file_name: String,
        content: String,
    },
    QueueItemStarted {
        item: SharedQueueItem,
    },
    BecameHost {
        new_host_uid: String,
    },
    WaitingForHost {
        message: String,
    },
    VersionMismatch {
        message: String,
    },
    SnapshotUpdated(SessionSnapshot),
}

/// Unified sans-IO Jam protocol, sync, resume, handoff, slow-guest, and diagnostics state machine.
pub struct SansIoJamSession {
    cfg: SessionConfig,
    phase: JamSessionPhase,
    status_banner: Option<String>,
    error_message: Option<String>,
    outgoing_seq: i64,
    room_state_seq: i64,
    next_join_order: u64,

    control_mode: JamControlMode,
    control_manually_set: bool,
    pause_on_buffer: bool,
    allow_viewer_video_change: bool,
    active_source_peer_id: String,

    participants: Vec<ParticipantState>,
    local_fp: Option<FileFingerprintPayload>,
    remote_host_fp: Option<FileFingerprintPayload>,
    file_match: FileMatchResult,
    duration_diff_ms: i64,

    // Playback state (host + shared mirror)
    local_player_pos_ms: i64,
    local_player_playing: bool,
    local_player_rate: f32,
    local_player_attached: bool,
    local_buffering: bool,
    host_state: RoomStatePayload,
    last_heartbeat_at_ms: i64,
    host_scheduled_play_at_ms: Option<i64>,
    host_scheduled_play_pos_ms: i64,

    // Ready check & synced countdown
    ready_check_state: Option<ReadyCheckPayload>,
    countdown_start_host_ms: Option<i64>,
    last_emitted_countdown_sec: Option<i32>,
    last_emitted_ready_wait_sec: Option<i32>,

    // Buffering gate & slow guest isolation
    buffering_started_at: HashMap<String, i64>,
    stall_history: HashMap<String, VecDeque<i64>>,
    buffer_toggle_times: VecDeque<i64>,
    paused_by_buffering: bool,
    resume_after_buffer: bool,
    waiting_for_peer_id: Option<String>,
    waiting_for_name: Option<String>,

    // Follower sync
    pub clock_sync: ClockSync,
    pub drift_controller: DriftController,
    last_known_host_state: Option<RoomStatePayload>,
    follower_scheduled_play_at_ms: Option<i64>,
    last_applied_speed: f32,
    last_drift_ms: i64,
    last_seek_applied_at_ms: i64,
    last_seek_target_ms: i64,
    last_snapshot_at_ms: i64,

    // Session resume & host handoff
    disconnected_since_ms: Option<i64>,
    host_disconnected_at_ms: Option<i64>,
    local_resume_token_hex: String,

    // Dedup & diagnostics
    chat_counter: i64,
    reaction_counter: i64,
    seen_chats: HashSet<String>,
    seen_reactions: HashSet<i64>,
    pinned_reactions: Vec<PinnedReaction>,
    queue_items: Vec<SharedQueueItem>,
    queue_seq: i64,
    queue_add_seq: i64,
    queue_allow_members: bool,
    draw_strokes: Vec<DrawStrokePayload>,
    voice_open_mic: bool,
    local_voice_speaking: bool,
    speaking_peer_ids: HashSet<String>,
    muted_voice_peer_ids: HashSet<String>,
    path_type: JamConnectionKind,
    corrections: VecDeque<CorrectionEntry>,
    bytes_in: u64,
    bytes_out: u64,
}

impl SansIoJamSession {
    pub fn new(cfg: SessionConfig, now_ms: i64) -> Self {
        let initial_phase = if cfg.is_host {
            JamSessionPhase::HostingLobby
        } else {
            JamSessionPhase::Connecting
        };
        let active_source_peer_id = if cfg.is_host {
            cfg.local_uid.clone()
        } else {
            String::new()
        };
        let local_resume_token_hex =
            format!("{:016x}{:016x}", now_ms as u64, 0x9E37_79B9_7F4A_7C15u64);
        let participants = vec![ParticipantState {
            id: cfg.local_uid.clone(),
            display_name: cfg.display_name.clone(),
            avatar_color: cfg.avatar_color,
            is_host: cfg.is_host,
            file_matched: cfg.is_host,
            is_buffering: false,
            can_control: cfg.is_host,
            catching_up: false,
            joined_order: 0,
            connected: true,
            disconnected_at_ms: None,
            resume_token_hex: local_resume_token_hex.clone(),
        }];

        let host_state = RoomStatePayload {
            playing: false,
            position_ms: 0,
            rate: 1.0,
            host_time_ms: now_ms,
            scheduled_start_host_ms: None,
            control_mode: cfg.initial_control_mode,
            waiting_for_name: None,
            state_seq: 0,
            participants: Vec::new(),
            active_source_peer_id: active_source_peer_id.clone(),
            allow_viewer_video_change: cfg.allow_viewer_video_change,
        };

        Self {
            control_mode: cfg.initial_control_mode,
            control_manually_set: cfg.manual_control_mode,
            pause_on_buffer: cfg.pause_on_buffer,
            allow_viewer_video_change: cfg.allow_viewer_video_change,
            drift_controller: DriftController::new(cfg.tight_sync),
            path_type: if cfg.relay_only {
                JamConnectionKind::AeadRelay
            } else {
                JamConnectionKind::Unknown
            },
            cfg,
            phase: initial_phase,
            status_banner: None,
            error_message: None,
            outgoing_seq: 0,
            room_state_seq: 0,
            next_join_order: 1,
            active_source_peer_id,
            participants,
            local_fp: None,
            remote_host_fp: None,
            file_match: FileMatchResult::Unset,
            duration_diff_ms: 0,
            local_player_pos_ms: 0,
            local_player_playing: false,
            local_player_rate: 1.0,
            local_player_attached: true,
            local_buffering: false,
            host_state,
            last_heartbeat_at_ms: i64::MIN,
            host_scheduled_play_at_ms: None,
            host_scheduled_play_pos_ms: 0,
            ready_check_state: None,
            countdown_start_host_ms: None,
            last_emitted_countdown_sec: None,
            last_emitted_ready_wait_sec: None,
            buffering_started_at: HashMap::new(),
            stall_history: HashMap::new(),
            buffer_toggle_times: VecDeque::new(),
            paused_by_buffering: false,
            resume_after_buffer: false,
            waiting_for_peer_id: None,
            waiting_for_name: None,
            clock_sync: ClockSync::new(),
            last_known_host_state: None,
            follower_scheduled_play_at_ms: None,
            last_applied_speed: 1.0,
            last_drift_ms: 0,
            last_seek_applied_at_ms: i64::MIN,
            last_seek_target_ms: 0,
            last_snapshot_at_ms: i64::MIN,
            disconnected_since_ms: None,
            host_disconnected_at_ms: None,
            local_resume_token_hex,
            chat_counter: 0,
            reaction_counter: 0,
            seen_chats: HashSet::new(),
            seen_reactions: HashSet::new(),
            pinned_reactions: Vec::new(),
            queue_items: Vec::new(),
            queue_seq: 0,
            queue_add_seq: 0,
            queue_allow_members: false,
            draw_strokes: Vec::new(),
            voice_open_mic: false,
            local_voice_speaking: false,
            speaking_peer_ids: HashSet::new(),
            muted_voice_peer_ids: HashSet::new(),
            corrections: VecDeque::with_capacity(MAX_DIAGNOSTIC_CORRECTIONS),
            bytes_in: 0,
            bytes_out: 0,
        }
    }

    pub fn phase(&self) -> JamSessionPhase {
        self.phase
    }

    pub fn is_host(&self) -> bool {
        self.cfg.is_host
    }

    pub fn host_uid(&self) -> &str {
        &self.cfg.host_uid
    }

    pub fn build_hello_frame(&mut self, now_ms: i64) -> JamFrame {
        let hello = HelloPayload {
            participant_id: self.cfg.local_uid.clone(),
            display_name: self.cfg.display_name.clone(),
            avatar_color: self.cfg.avatar_color,
            ed_pub_hex: String::new(),
            x_pub_hex: String::new(),
            protocol_major: Some(PROTOCOL_VERSION_MAJOR),
            protocol_minor: Some(PROTOCOL_VERSION_MINOR),
            resume_token_hex: Some(self.local_resume_token_hex.clone()),
        };
        let payload = encode_cbor(&hello).unwrap_or_default();
        self.next_frame(JamFrameType::HELLO, payload, now_ms)
    }

    pub fn set_tight_sync(&mut self, tight: bool) {
        self.cfg.tight_sync = tight;
        self.drift_controller.tight_sync = tight;
    }

    pub fn set_ready_check_on_play(&mut self, enabled: bool) {
        self.cfg.ready_check_on_play = enabled;
    }

    pub fn start_ready_check(&mut self, now_ms: i64) -> Vec<JamOutput> {
        let mut out = Vec::new();
        if !self.cfg.is_host {
            return out;
        }
        let check_id = format!("rc-{now_ms}-{}", self.room_state_seq + 1);
        let rc = ReadyCheckPayload {
            check_id,
            initiated_by: self.cfg.local_uid.clone(),
            active: true,
            deadline_host_ms: now_ms + READY_CHECK_TIMEOUT_MS,
            ready_peer_ids: vec![self.cfg.local_uid.clone()],
            countdown_start_host_ms: None,
        };
        self.ready_check_state = Some(rc.clone());
        self.countdown_start_host_ms = None;
        self.last_emitted_ready_wait_sec = None;
        self.last_emitted_countdown_sec = None;
        if let Ok(payload) = encode_cbor(&rc) {
            let frame = self.next_frame(JamFrameType::READY_CHECK, payload, now_ms);
            out.push(JamOutput::BroadcastFrame { frame });
        }
        if self.all_participants_ready(&rc) && self.participants.len() <= 1 {
            self.begin_ready_check_countdown(now_ms, &mut out);
        }
        out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
        out
    }

    pub fn respond_ready_check(&mut self, ready: bool, now_ms: i64) -> Vec<JamOutput> {
        let mut out = Vec::new();
        let Some(ref mut rc) = self.ready_check_state else {
            return out;
        };
        if !rc.active {
            return out;
        }
        let local_uid = self.cfg.local_uid.clone();
        if ready {
            if !rc.ready_peer_ids.contains(&local_uid) {
                rc.ready_peer_ids.push(local_uid.clone());
            }
        } else {
            rc.ready_peer_ids.retain(|id| id != &local_uid);
        }
        let check_id = rc.check_id.clone();

        if self.cfg.is_host {
            let snapshot_rc = rc.clone();
            if self.all_participants_ready(&snapshot_rc) {
                self.begin_ready_check_countdown(now_ms, &mut out);
            } else {
                if let Ok(payload) = encode_cbor(&snapshot_rc) {
                    let frame = self.next_frame(JamFrameType::READY_CHECK, payload, now_ms);
                    out.push(JamOutput::BroadcastFrame { frame });
                }
                out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
            }
        } else {
            let ack = ReadyAckPayload {
                check_id,
                participant_id: local_uid,
                ready,
            };
            if let Ok(payload) = encode_cbor(&ack) {
                let frame = self.next_frame(JamFrameType::READY_ACK, payload, now_ms);
                let host = self.cfg.host_uid.clone();
                out.push(JamOutput::SendFrameToPeer {
                    peer_id: host,
                    frame,
                });
            }
            out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
        }
        out
    }

    pub fn force_ready_check_start(&mut self, now_ms: i64) -> Vec<JamOutput> {
        let mut out = Vec::new();
        if !self.cfg.is_host {
            return out;
        }
        let Some(ref rc) = self.ready_check_state else {
            return out;
        };
        if !rc.active || now_ms < rc.deadline_host_ms {
            return out;
        }
        self.begin_ready_check_countdown(now_ms, &mut out);
        out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
        out
    }

    pub fn set_control_mode(&mut self, mode: JamControlMode, now_ms: i64) -> Vec<JamOutput> {
        if !self.cfg.is_host {
            return Vec::new();
        }
        self.control_mode = mode;
        self.control_manually_set = true;
        let mut out = Vec::new();
        self.broadcast_current_host_state(true, now_ms, &mut out);
        out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
        out
    }

    pub fn set_pause_on_buffer(&mut self, enabled: bool, now_ms: i64) -> Vec<JamOutput> {
        if !self.cfg.is_host || self.pause_on_buffer == enabled {
            return Vec::new();
        }
        self.pause_on_buffer = enabled;
        let mut out = Vec::new();
        if !enabled && self.paused_by_buffering {
            self.paused_by_buffering = false;
            self.waiting_for_peer_id = None;
            self.waiting_for_name = None;
            if self.resume_after_buffer {
                self.resume_after_buffer = false;
                self.schedule_host_play(self.local_player_pos_ms.max(0), now_ms, &mut out);
                return out;
            }
            self.broadcast_current_host_state(true, now_ms, &mut out);
        }
        out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
        out
    }

    pub fn set_local_video_fingerprint(
        &mut self,
        fp: FileFingerprintPayload,
        now_ms: i64,
    ) -> Vec<JamOutput> {
        self.local_fp = Some(fp.clone());
        if let Some(p) = self
            .participants
            .iter_mut()
            .find(|p| p.id == self.cfg.local_uid)
        {
            p.file_matched = true;
        }
        let mut out = Vec::new();
        if !self.cfg.is_host {
            if let Some(host_fp) = &self.remote_host_fp {
                let res = compare_fingerprints(&fp, host_fp);
                self.file_match = res;
                self.duration_diff_ms = (fp.duration_ms - host_fp.duration_ms).abs();
                if let Some(p) = self
                    .participants
                    .iter_mut()
                    .find(|p| p.id == self.cfg.local_uid)
                {
                    p.file_matched = res != FileMatchResult::MismatchBlocked;
                }
                if !matches!(self.phase, JamSessionPhase::InSession) {
                    self.phase = JamSessionPhase::FileCheckReady;
                }
            }
        } else {
            self.file_match = FileMatchResult::MatchExact;
        }
        let payload = encode_cbor(&fp).unwrap_or_default();
        let frame = self.next_frame(JamFrameType::FILE_FP, payload, now_ms);
        out.push(JamOutput::BroadcastFrame { frame });
        out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
        out
    }

    pub fn set_transport_path(&mut self, kind: JamConnectionKind, now_ms: i64) -> Vec<JamOutput> {
        self.path_type = kind;
        let mut out = Vec::new();
        if self.phase == JamSessionPhase::Reconnecting {
            self.phase = if self.cfg.is_host {
                JamSessionPhase::HostingLobby
            } else {
                JamSessionPhase::InSession
            };
            self.status_banner = None;
            self.disconnected_since_ms = None;
            self.clock_sync.reset_burst_keep_synced();
        }
        out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
        out
    }

    /// Handles transient network loss / switch: keeps session keys & resume tokens alive for 60 s.
    pub fn on_network_disconnected(&mut self, now_ms: i64) -> Vec<JamOutput> {
        let mut out = Vec::new();
        self.disconnected_since_ms.get_or_insert(now_ms);
        self.phase = JamSessionPhase::Reconnecting;
        self.status_banner = Some(RECONNECTING_STATUS_MSG.into());
        self.clock_sync.reset_burst_keep_synced();
        for p in &mut self.participants {
            if p.id != self.cfg.local_uid {
                p.connected = false;
                p.disconnected_at_ms.get_or_insert(now_ms);
            }
        }
        out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
        out
    }

    /// Completes reconnect within 60 s over any available transport path without a new room code.
    pub fn on_network_reconnected(
        &mut self,
        new_path: JamConnectionKind,
        now_ms: i64,
    ) -> Vec<JamOutput> {
        let mut out = Vec::new();
        let expired = self
            .disconnected_since_ms
            .is_some_and(|since| now_ms.saturating_sub(since) > SESSION_RESUME_WINDOW_MS);
        if expired {
            self.phase = JamSessionPhase::Error;
            self.error_message = Some("Session expired after 60 s disconnect.".into());
            self.status_banner = None;
            out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
            return out;
        }
        self.disconnected_since_ms = None;
        self.path_type = new_path;
        self.status_banner = None;
        self.phase = if self.cfg.is_host {
            JamSessionPhase::HostingLobby
        } else {
            JamSessionPhase::InSession
        };
        for p in &mut self.participants {
            p.connected = true;
            p.disconnected_at_ms = None;
        }
        self.clock_sync.reset_burst_keep_synced();
        let hello = self.build_hello_frame(now_ms);
        out.push(JamOutput::BroadcastFrame { frame: hello });
        if self.cfg.is_host {
            self.broadcast_current_host_state(true, now_ms, &mut out);
        }
        out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
        out
    }

    /// Marks incoming host loss (`BYE` / `HOST_BYE` / connection close) and runs automatic handoff.
    pub fn on_host_left(&mut self, now_ms: i64) -> Vec<JamOutput> {
        let mut out = Vec::new();
        let old_host = self.cfg.host_uid.clone();
        self.participants.retain(|p| p.id != old_host);
        self.buffering_started_at.remove(&old_host);

        // Elect longest-connected guest (lowest joined_order) with a local copy (Mode A: file_matched == true).
        let candidate = self
            .participants
            .iter()
            .filter(|p| p.file_matched)
            .min_by_key(|p| p.joined_order)
            .map(|p| p.id.clone());

        if let Some(new_host_id) = candidate {
            self.cfg.host_uid = new_host_id.clone();
            self.host_disconnected_at_ms = None;
            for p in &mut self.participants {
                p.is_host = p.id == new_host_id;
            }
            if new_host_id == self.cfg.local_uid {
                self.cfg.is_host = true;
                self.active_source_peer_id = new_host_id.clone();
                self.phase = JamSessionPhase::InSession;
                self.status_banner = None;
                self.host_state = RoomStatePayload {
                    playing: self.local_player_playing,
                    position_ms: self.local_player_pos_ms.max(0),
                    rate: self.local_player_rate.clamp(0.25, 4.0),
                    host_time_ms: now_ms,
                    scheduled_start_host_ms: None,
                    control_mode: self.control_mode,
                    waiting_for_name: None,
                    state_seq: self.room_state_seq + 1,
                    participants: Vec::new(),
                    active_source_peer_id: new_host_id.clone(),
                    allow_viewer_video_change: self.allow_viewer_video_change,
                };
                self.broadcast_current_host_state(true, now_ms, &mut out);
                out.push(JamOutput::BecameHost {
                    new_host_uid: new_host_id,
                });
            } else {
                self.cfg.is_host = false;
                if self.file_match == FileMatchResult::MatchExact
                    || self.file_match == FileMatchResult::MismatchSimilarDuration
                {
                    self.phase = JamSessionPhase::InSession;
                    self.status_banner = None;
                } else {
                    self.phase = JamSessionPhase::WaitingForNewHost;
                    self.status_banner = Some(HOST_LEFT_WAITING_MSG.into());
                    out.push(JamOutput::PlayerPause);
                    out.push(JamOutput::WaitingForHost {
                        message: HOST_LEFT_WAITING_MSG.into(),
                    });
                }
                self.clock_sync.reset_burst_keep_synced();
                out.push(JamOutput::BecameHost {
                    new_host_uid: new_host_id,
                });
            }
        } else {
            // Everyone left is Mode B without a local copy: pause and wait cleanly.
            self.phase = JamSessionPhase::WaitingForNewHost;
            self.status_banner = Some(HOST_LEFT_WAITING_MSG.into());
            out.push(JamOutput::PlayerPause);
            out.push(JamOutput::WaitingForHost {
                message: HOST_LEFT_WAITING_MSG.into(),
            });
        }
        out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
        out
    }

    pub fn update_local_player(
        &mut self,
        position_ms: i64,
        playing: bool,
        rate: f32,
        attached: bool,
    ) {
        self.local_player_pos_ms = position_ms.max(0);
        self.local_player_playing = playing;
        if playing && self.cfg.is_host {
            self.draw_strokes.clear();
        }
        self.local_player_rate = rate.clamp(0.25, 4.0);
        self.local_player_attached = attached;
    }

    pub fn initialize_host_from_playback(
        &mut self,
        position_ms: i64,
        playing: bool,
        rate: f32,
        now_ms: i64,
    ) -> Vec<JamOutput> {
        if !self.cfg.is_host {
            return Vec::new();
        }
        self.update_local_player(position_ms, playing, rate, true);
        self.phase = JamSessionPhase::InSession;
        self.host_scheduled_play_at_ms = None;
        self.room_state_seq += 1;
        self.host_state.playing = playing;
        self.host_state.position_ms = position_ms.max(0);
        self.host_state.rate = rate.clamp(0.25, 4.0);
        self.host_state.host_time_ms = now_ms;
        self.host_state.scheduled_start_host_ms = None;
        self.host_state.state_seq = self.room_state_seq;
        let mut out = Vec::new();
        self.broadcast_state_frame(now_ms, &mut out);
        out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
        out
    }

    pub fn on_local_buffering_changed(&mut self, buffering: bool, now_ms: i64) -> Vec<JamOutput> {
        if self.local_buffering == buffering {
            return Vec::new();
        }
        self.local_buffering = buffering;
        let mut out = Vec::new();
        if self.cfg.is_host {
            let local_id = self.cfg.local_uid.clone();
            self.handle_peer_buffering(&local_id, buffering, now_ms, &mut out);
        } else {
            let frame_type = if buffering {
                JamFrameType::BUFFERING
            } else {
                JamFrameType::READY
            };
            let payload = encode_cbor(&BufferingPayload { buffering }).unwrap_or_default();
            let frame = self.next_frame(frame_type, payload, now_ms);
            let host = self.cfg.host_uid.clone();
            out.push(JamOutput::SendFrameToPeer {
                peer_id: host,
                frame,
            });
        }
        out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
        out
    }

    pub fn on_local_play_request(&mut self, now_ms: i64) -> Vec<JamOutput> {
        let mut out = Vec::new();
        if self.cfg.is_host {
            if self.cfg.ready_check_on_play
                && !self.host_state.playing
                && !self.paused_by_buffering
                && self.host_scheduled_play_at_ms.is_none()
                && self.participants.len() > 1
                && self.ready_check_state.is_none()
            {
                return self.start_ready_check(now_ms);
            }
            self.schedule_host_play(self.local_player_pos_ms.max(0), now_ms, &mut out);
        } else if self.can_local_control() {
            let frame = self.next_frame(JamFrameType::REQ_PLAY, Vec::new(), now_ms);
            let host = self.cfg.host_uid.clone();
            out.push(JamOutput::SendFrameToPeer {
                peer_id: host,
                frame,
            });
        }
        out
    }

    pub fn on_local_pause_request(&mut self, now_ms: i64) -> Vec<JamOutput> {
        let mut out = Vec::new();
        if self.cfg.is_host {
            self.apply_host_pause(self.local_player_pos_ms.max(0), now_ms, &mut out);
        } else if self.can_local_control() {
            let frame = self.next_frame(JamFrameType::REQ_PAUSE, Vec::new(), now_ms);
            let host = self.cfg.host_uid.clone();
            out.push(JamOutput::SendFrameToPeer {
                peer_id: host,
                frame,
            });
        }
        out
    }

    pub fn on_local_seek_request(&mut self, position_ms: i64, now_ms: i64) -> Vec<JamOutput> {
        let pos = position_ms.max(0);
        let mut out = Vec::new();
        if self.cfg.is_host {
            self.apply_host_seek(pos, now_ms, &mut out);
        } else if self.can_local_control() {
            let payload = encode_cbor(&ReqSeekPayload { position_ms: pos }).unwrap_or_default();
            let frame = self.next_frame(JamFrameType::REQ_SEEK, payload, now_ms);
            let host = self.cfg.host_uid.clone();
            out.push(JamOutput::SendFrameToPeer {
                peer_id: host,
                frame,
            });
        }
        out
    }

    pub fn on_local_rate_request(&mut self, rate: f32, now_ms: i64) -> Vec<JamOutput> {
        let clamped = rate.clamp(0.25, 4.0);
        let mut out = Vec::new();
        if self.cfg.is_host {
            self.apply_host_rate(clamped, now_ms, &mut out);
        } else if self.can_local_control() {
            let payload = encode_cbor(&ReqRatePayload { rate: clamped }).unwrap_or_default();
            let frame = self.next_frame(JamFrameType::REQ_RATE, payload, now_ms);
            let host = self.cfg.host_uid.clone();
            out.push(JamOutput::SendFrameToPeer {
                peer_id: host,
                frame,
            });
        }
        out
    }

    pub fn force_resync(&mut self, now_ms: i64) -> Vec<JamOutput> {
        let mut out = Vec::new();
        if self.cfg.is_host {
            self.broadcast_current_host_state(true, now_ms, &mut out);
            out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
            return out;
        }
        self.clock_sync.reset_burst_keep_synced();
        self.drift_controller.reset();
        self.last_seek_applied_at_ms = i64::MIN;
        if let Some(state) = self.last_known_host_state.clone() {
            let expected = if self.clock_sync.is_synced {
                DriftController::expected_position_ms(
                    &state,
                    self.clock_sync.local_to_host_ms(now_ms),
                )
            } else {
                state.position_ms.max(0)
            };
            self.emit_follower_seek(now_ms, expected, true, 0, &mut out);
            out.push(JamOutput::PlayerSetSpeed { rate: state.rate });
            self.last_applied_speed = state.rate;
            if state.playing && state.waiting_for_name.is_none() {
                if !self.local_player_playing {
                    out.push(JamOutput::PlayerPlay);
                }
            } else if self.local_player_playing {
                out.push(JamOutput::PlayerPause);
            }
        }
        out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
        out
    }

    pub fn send_chat(&mut self, raw_text: &str, now_ms: i64) -> Vec<JamOutput> {
        let clean: String = raw_text.trim().chars().take(500).collect();
        if clean.is_empty() {
            return Vec::new();
        }
        self.chat_counter += 1;
        let msg_id = format!("{}-{}-{}", self.cfg.local_uid, now_ms, self.chat_counter);
        self.seen_chats.insert(msg_id.clone());
        let payload = encode_cbor(&ChatPayload {
            message_id: msg_id.clone(),
            sender_id: self.cfg.local_uid.clone(),
            sender_name: self.cfg.display_name.clone(),
            text: clean.clone(),
        })
        .unwrap_or_default();
        let frame = self.next_frame(JamFrameType::CHAT, payload, now_ms);
        let mut out = vec![JamOutput::ChatReceived {
            id: msg_id,
            sender_id: self.cfg.local_uid.clone(),
            sender_name: self.cfg.display_name.clone(),
            text: clean,
            sent_at_ms: now_ms,
            is_local: true,
        }];
        if self.cfg.is_host {
            out.push(JamOutput::BroadcastFrame { frame });
        } else {
            let host = self.cfg.host_uid.clone();
            out.push(JamOutput::SendFrameToPeer {
                peer_id: host,
                frame,
            });
        }
        out
    }

    pub fn send_reaction(&mut self, symbol: &str, now_ms: i64) -> Vec<JamOutput> {
        let pos_ms = Some(self.current_room_position_ms(now_ms).max(0));
        self.send_reaction_at(symbol, pos_ms, now_ms)
    }

    pub fn send_reaction_at(
        &mut self,
        symbol: &str,
        position_ms: Option<i64>,
        now_ms: i64,
    ) -> Vec<JamOutput> {
        let clean: String = symbol.trim().chars().take(8).collect();
        if clean.is_empty() {
            return Vec::new();
        }
        self.reaction_counter += 1;
        let rid = (now_ms << 12) ^ self.reaction_counter;
        self.seen_reactions.insert(rid);
        let clamped_pos = position_ms.map(|p| p.max(0));
        if let Some(pos) = clamped_pos {
            self.record_pinned_reaction(PinnedReaction {
                id: rid,
                sender_id: self.cfg.local_uid.clone(),
                sender_name: self.cfg.display_name.clone(),
                symbol: clean.clone(),
                position_ms: pos,
            });
        }
        let payload = encode_cbor(&ReactPayload {
            reaction_id: rid,
            sender_id: self.cfg.local_uid.clone(),
            sender_name: self.cfg.display_name.clone(),
            symbol: clean.clone(),
            position_ms: clamped_pos,
        })
        .unwrap_or_default();
        let frame = self.next_frame(JamFrameType::REACT, payload, now_ms);
        let mut out = vec![JamOutput::ReactionReceived {
            id: rid,
            sender_id: self.cfg.local_uid.clone(),
            sender_name: self.cfg.display_name.clone(),
            symbol: clean,
            sent_at_ms: now_ms,
            position_ms: clamped_pos,
        }];
        if self.cfg.is_host {
            out.push(JamOutput::BroadcastFrame { frame });
        } else {
            let host = self.cfg.host_uid.clone();
            out.push(JamOutput::SendFrameToPeer {
                peer_id: host,
                frame,
            });
        }
        if clamped_pos.is_some() {
            out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
        }
        out
    }

    pub fn replay_pinned_reaction(&mut self, reaction_id: i64, now_ms: i64) -> Vec<JamOutput> {
        let Some(pin) = self
            .pinned_reactions
            .iter()
            .find(|r| r.id == reaction_id)
            .cloned()
        else {
            return Vec::new();
        };
        self.reaction_counter += 1;
        let replay_id = -(((now_ms & 0x7FFF_FFFF) << 12) | (self.reaction_counter & 0xFFF));
        vec![JamOutput::ReactionReceived {
            id: replay_id,
            sender_id: pin.sender_id,
            sender_name: pin.sender_name,
            symbol: pin.symbol,
            sent_at_ms: now_ms,
            position_ms: Some(pin.position_ms),
        }]
    }

    fn record_pinned_reaction(&mut self, pin: PinnedReaction) {
        if self.pinned_reactions.iter().any(|r| r.id == pin.id) {
            return;
        }
        self.pinned_reactions.push(pin);
        if self.pinned_reactions.len() > 64 {
            let excess = self.pinned_reactions.len() - 64;
            self.pinned_reactions.drain(..excess);
        }
    }

    fn current_room_position_ms(&self, now_ms: i64) -> i64 {
        let state = if self.cfg.is_host {
            Some(&self.host_state)
        } else {
            self.last_known_host_state.as_ref()
        };
        if self.cfg.is_host {
            if self.host_scheduled_play_at_ms.is_some() {
                self.host_scheduled_play_pos_ms.max(0)
            } else {
                self.local_player_pos_ms.max(0)
            }
        } else if let Some(st) = state {
            if self.clock_sync.is_synced {
                DriftController::expected_position_ms(st, self.clock_sync.local_to_host_ms(now_ms))
                    .max(0)
            } else {
                st.position_ms.max(0)
            }
        } else {
            self.local_player_pos_ms.max(0)
        }
    }

    /// Periodic tick (`~10–50 ms` cadence on platform side) driving scheduled starts, pings, drift, & heartbeats.
    pub fn on_tick(&mut self, now_ms: i64) -> Vec<JamOutput> {
        let mut out = Vec::new();
        if self.phase == JamSessionPhase::Idle || self.phase == JamSessionPhase::Error {
            return out;
        }

        // Expire stale 60s resume sessions and trigger host handoff if host dropped without BYE.
        if let Some(since) = self.disconnected_since_ms {
            if now_ms.saturating_sub(since) > SESSION_RESUME_WINDOW_MS {
                self.phase = JamSessionPhase::Error;
                self.error_message = Some("Session expired after 60 s disconnect.".into());
                self.status_banner = None;
                out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
                return out;
            }
        }
        if !self.cfg.is_host {
            if let Some(hd) = self.host_disconnected_at_ms {
                if now_ms.saturating_sub(hd) >= HOST_HANDOFF_GRACE_MS {
                    return self.on_host_left(now_ms);
                }
            }
        }

        if self.cfg.is_host {
            if let Some(sched) = self.host_scheduled_play_at_ms {
                if now_ms >= sched {
                    self.host_scheduled_play_at_ms = None;
                    if !self.paused_by_buffering {
                        self.clear_draw_strokes_internal(now_ms, true, &mut out);
                        if (self.local_player_pos_ms - self.host_scheduled_play_pos_ms).abs() > 250
                        {
                            out.push(JamOutput::PlayerSeek {
                                position_ms: self.host_scheduled_play_pos_ms,
                            });
                        }
                        out.push(JamOutput::PlayerSetSpeed {
                            rate: self.host_state.rate,
                        });
                        out.push(JamOutput::PlayerPlay);
                        self.local_player_playing = true;
                        self.broadcast_current_host_state(true, now_ms, &mut out);
                    }
                }
            }
            if self.pause_on_buffer {
                self.evaluate_buffering_gate(now_ms, &mut out);
            }
            if self.last_heartbeat_at_ms == i64::MIN
                || now_ms.saturating_sub(self.last_heartbeat_at_ms) >= HEARTBEAT_INTERVAL_MS
            {
                self.broadcast_current_host_state(true, now_ms, &mut out);
            }
        } else {
            if let Some((ping_id, t0)) = self.clock_sync.next_ping_if_due(now_ms) {
                let payload =
                    encode_cbor(&ClockPingPayload { ping_id, t0_ms: t0 }).unwrap_or_default();
                let frame = self.next_frame(JamFrameType::CLOCK_PING, payload, now_ms);
                let host = self.cfg.host_uid.clone();
                out.push(JamOutput::SendFrameToPeer {
                    peer_id: host,
                    frame,
                });
            }

            if let Some(sched_local) = self.follower_scheduled_play_at_ms {
                if now_ms >= sched_local {
                    self.follower_scheduled_play_at_ms = None;
                    if let Some(state) = self.last_known_host_state.clone() {
                        if state.playing && state.waiting_for_name.is_none() {
                            if (self.local_player_pos_ms - state.position_ms).abs() > 250 {
                                self.emit_follower_seek(
                                    now_ms,
                                    state.position_ms,
                                    true,
                                    0,
                                    &mut out,
                                );
                            }
                            out.push(JamOutput::PlayerSetSpeed { rate: state.rate });
                            self.last_applied_speed = state.rate;
                            out.push(JamOutput::PlayerPlay);
                            self.local_player_playing = true;
                        }
                    }
                    out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
                }
            }

            if let Some(state) = self.last_known_host_state.clone() {
                if self.clock_sync.is_synced
                    && self.follower_scheduled_play_at_ms.is_none()
                    && self.local_player_attached
                    && self.phase != JamSessionPhase::WaitingForNewHost
                {
                    if state.playing && state.waiting_for_name.is_none() {
                        if !self.local_player_playing {
                            out.push(JamOutput::PlayerPlay);
                            self.local_player_playing = true;
                        }
                    } else if self.local_player_playing {
                        out.push(JamOutput::PlayerPause);
                        self.local_player_playing = false;
                    }

                    if !self.local_buffering {
                        let host_now = self.clock_sync.local_to_host_ms(now_ms);
                        match self.drift_controller.evaluate(
                            &state,
                            host_now,
                            self.local_player_pos_ms,
                        ) {
                            DriftCorrection::None {
                                drift_ms,
                                nominal_rate,
                            } => {
                                self.last_drift_ms = drift_ms;
                                if (self.last_applied_speed - nominal_rate).abs() > 0.002 {
                                    out.push(JamOutput::PlayerSetSpeed { rate: nominal_rate });
                                    self.last_applied_speed = nominal_rate;
                                    self.push_correction(
                                        now_ms,
                                        "Nominal",
                                        drift_ms,
                                        format!("{nominal_rate:.3}x"),
                                    );
                                }
                            }
                            DriftCorrection::RateNudge {
                                drift_ms,
                                target_rate,
                            } => {
                                self.last_drift_ms = drift_ms;
                                if (self.last_applied_speed - target_rate).abs() > 0.008 {
                                    out.push(JamOutput::PlayerSetSpeed { rate: target_rate });
                                    self.last_applied_speed = target_rate;
                                    self.push_correction(
                                        now_ms,
                                        "Nudge",
                                        drift_ms,
                                        format!("{target_rate:.3}x"),
                                    );
                                }
                            }
                            DriftCorrection::HardSeek {
                                drift_ms,
                                target_position_ms,
                                nominal_rate,
                            } => {
                                self.last_drift_ms = drift_ms;
                                self.emit_follower_seek(
                                    now_ms,
                                    target_position_ms,
                                    false,
                                    drift_ms,
                                    &mut out,
                                );
                                if (self.last_applied_speed - nominal_rate).abs() > 0.002 {
                                    out.push(JamOutput::PlayerSetSpeed { rate: nominal_rate });
                                    self.last_applied_speed = nominal_rate;
                                }
                            }
                        }
                    }
                }
            }
        }

        let mut force_snapshot = false;
        if let Some(rc_snap) = self.ready_check_status(now_ms) {
            let key = if rc_snap.can_force_start {
                -1
            } else {
                rc_snap.remaining_wait_sec
            };
            if self.last_emitted_ready_wait_sec != Some(key) {
                self.last_emitted_ready_wait_sec = Some(key);
                force_snapshot = true;
            }
        } else if self.last_emitted_ready_wait_sec.is_some() {
            self.last_emitted_ready_wait_sec = None;
            force_snapshot = true;
        }

        let cur_countdown = self.current_countdown_sec(now_ms);
        if cur_countdown.is_none() {
            self.countdown_start_host_ms = None;
        }
        if self.last_emitted_countdown_sec != cur_countdown {
            self.last_emitted_countdown_sec = cur_countdown;
            force_snapshot = true;
        }

        if force_snapshot
            || self.last_snapshot_at_ms == i64::MIN
            || now_ms.saturating_sub(self.last_snapshot_at_ms) >= SNAPSHOT_TICK_MS
        {
            self.last_snapshot_at_ms = now_ms;
            out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
        }
        out
    }

    pub fn on_remote_frame(
        &mut self,
        peer_id: &str,
        frame: JamFrame,
        from_aead_relay: bool,
        raw_bytes_len: usize,
        now_ms: i64,
    ) -> Result<Vec<JamOutput>, JamError> {
        self.bytes_in = self.bytes_in.saturating_add(raw_bytes_len as u64);
        if from_aead_relay && !frame_allowed_over_aead_relay(frame.frame_type) {
            return Ok(Vec::new());
        }
        if !self.cfg.is_host && peer_id == self.cfg.host_uid {
            self.host_disconnected_at_ms = None;
        }
        if let Some(p) = self.participants.iter_mut().find(|p| p.id == peer_id) {
            p.connected = true;
            p.disconnected_at_ms = None;
        }

        let mut out = Vec::new();
        match frame.frame_type {
            JamFrameType::HELLO => {
                let hello = decode_cbor::<HelloPayload>(&frame.payload)?;
                if let Some(major) = hello.protocol_major {
                    if major != PROTOCOL_VERSION_MAJOR {
                        self.phase = JamSessionPhase::Error;
                        self.error_message = Some(VERSION_MISMATCH_MESSAGE.into());
                        out.push(JamOutput::VersionMismatch {
                            message: VERSION_MISMATCH_MESSAGE.into(),
                        });
                        out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
                        return Ok(out);
                    }
                }
                let resume_tok = hello
                    .resume_token_hex
                    .clone()
                    .unwrap_or_else(|| format!("{peer_id}-{now_ms}"));
                if let Some(existing) = self.participants.iter_mut().find(|p| p.id == peer_id) {
                    existing.display_name = hello.display_name;
                    existing.avatar_color = hello.avatar_color;
                    existing.connected = true;
                    existing.disconnected_at_ms = None;
                    existing.resume_token_hex = resume_tok;
                } else if !self.cfg.is_host || self.participants.len() < MAX_PARTICIPANTS {
                    let order = self.next_join_order;
                    self.next_join_order += 1;
                    self.participants.push(ParticipantState {
                        id: peer_id.to_string(),
                        display_name: hello.display_name,
                        avatar_color: hello.avatar_color,
                        is_host: !self.cfg.is_host && peer_id == self.cfg.host_uid,
                        file_matched: false,
                        is_buffering: false,
                        can_control: self.control_mode == JamControlMode::EVERYONE,
                        catching_up: false,
                        joined_order: order,
                        connected: true,
                        disconnected_at_ms: None,
                        resume_token_hex: resume_tok,
                    });
                    if self.cfg.is_host
                        && !self.control_manually_set
                        && self.participants.len() >= 3
                        && self.control_mode != JamControlMode::HOST_ONLY
                    {
                        self.control_mode = JamControlMode::HOST_ONLY;
                    }
                    if self.cfg.is_host {
                        self.broadcast_current_host_state(true, now_ms, &mut out);
                    }
                }
            }
            JamFrameType::FILE_FP => {
                let fp = decode_cbor::<FileFingerprintPayload>(&frame.payload)?;
                if !self.cfg.is_host {
                    self.remote_host_fp = Some(fp.clone());
                    if let Some(p) = self.participants.iter_mut().find(|p| p.id == peer_id) {
                        p.file_matched = true;
                    }
                    if let Some(local) = &self.local_fp {
                        let res = compare_fingerprints(local, &fp);
                        self.file_match = res;
                        self.duration_diff_ms = (local.duration_ms - fp.duration_ms).abs();
                        if let Some(me) = self
                            .participants
                            .iter_mut()
                            .find(|p| p.id == self.cfg.local_uid)
                        {
                            me.file_matched = res != FileMatchResult::MismatchBlocked;
                        }
                        if matches!(
                            self.phase,
                            JamSessionPhase::Connecting
                                | JamSessionPhase::NeedsVideo
                                | JamSessionPhase::FileCheckReady
                        ) {
                            self.phase = JamSessionPhase::FileCheckReady;
                        }
                    } else if matches!(self.phase, JamSessionPhase::Connecting) {
                        self.phase = JamSessionPhase::NeedsVideo;
                    }
                } else {
                    let matched = self.local_fp.as_ref().is_some_and(|l| {
                        compare_fingerprints(l, &fp) != FileMatchResult::MismatchBlocked
                    });
                    if let Some(p) = self.participants.iter_mut().find(|p| p.id == peer_id) {
                        p.file_matched = matched;
                    }
                    self.broadcast_current_host_state(true, now_ms, &mut out);
                }
            }
            JamFrameType::CLOCK_PING if self.cfg.is_host => {
                let ping = decode_cbor::<ClockPingPayload>(&frame.payload)?;
                let pong = ClockPongPayload {
                    ping_id: ping.ping_id,
                    t0_ms: ping.t0_ms,
                    host_recv_ms: now_ms,
                    host_send_ms: now_ms,
                };
                let payload = encode_cbor(&pong)?;
                let reply = self.next_frame(JamFrameType::CLOCK_PONG, payload, now_ms);
                out.push(JamOutput::SendFrameToPeer {
                    peer_id: peer_id.to_string(),
                    frame: reply,
                });
            }
            JamFrameType::CLOCK_PONG if !self.cfg.is_host => {
                let pong = decode_cbor::<ClockPongPayload>(&frame.payload)?;
                self.clock_sync.on_pong(&pong, now_ms);
            }
            JamFrameType::STATE if !self.cfg.is_host => {
                let state = decode_cbor::<RoomStatePayload>(&frame.payload)?;
                if let Some(prev) = &self.last_known_host_state {
                    if state.state_seq < prev.state_seq {
                        return Ok(out);
                    }
                }
                if self.phase == JamSessionPhase::WaitingForNewHost {
                    self.phase = JamSessionPhase::InSession;
                    self.status_banner = None;
                }
                self.control_mode = state.control_mode;
                self.allow_viewer_video_change = state.allow_viewer_video_change;
                if !state.active_source_peer_id.is_empty() {
                    self.active_source_peer_id = state.active_source_peer_id.clone();
                }
                self.waiting_for_name = state.waiting_for_name.clone();
                if !state.participants.is_empty() {
                    self.merge_remote_roster(&state.participants);
                }

                if !state.playing || state.waiting_for_name.is_some() {
                    if let Some(sched_host) = state.scheduled_start_host_ms {
                        let _ = sched_host;
                    }
                }
                if state.playing && state.waiting_for_name.is_none() {
                    self.draw_strokes.clear();
                }
                if let Some(sched_host) = state.scheduled_start_host_ms {
                    if state.playing && state.waiting_for_name.is_none() {
                        let local_start = if self.clock_sync.is_synced {
                            self.clock_sync.host_to_local_ms(sched_host)
                        } else {
                            now_ms + (sched_host - state.host_time_ms).clamp(0, 3_500)
                        };
                        if (self.local_player_pos_ms - state.position_ms).abs() > 250 {
                            self.emit_follower_seek(now_ms, state.position_ms, true, 0, &mut out);
                        }
                        if local_start > now_ms + 20 {
                            self.follower_scheduled_play_at_ms = Some(local_start);
                            if self.local_player_playing {
                                out.push(JamOutput::PlayerPause);
                                self.local_player_playing = false;
                            }
                        } else {
                            self.follower_scheduled_play_at_ms = None;
                            if (self.last_applied_speed - state.rate).abs() > 0.002 {
                                out.push(JamOutput::PlayerSetSpeed { rate: state.rate });
                                self.last_applied_speed = state.rate;
                            }
                            if !self.local_player_playing {
                                out.push(JamOutput::PlayerPlay);
                                self.local_player_playing = true;
                            }
                        }
                    }
                } else if !state.playing || state.waiting_for_name.is_some() {
                    self.follower_scheduled_play_at_ms = None;
                    if self.local_player_playing {
                        out.push(JamOutput::PlayerPause);
                        self.local_player_playing = false;
                    }
                    let expected = state.position_ms.max(0);
                    if (self.local_player_pos_ms - expected).abs() > 250 {
                        self.emit_follower_seek(now_ms, expected, false, 0, &mut out);
                    }
                    if !self.clock_sync.is_synced
                        && (self.last_applied_speed - state.rate).abs() > 0.002
                    {
                        out.push(JamOutput::PlayerSetSpeed { rate: state.rate });
                        self.last_applied_speed = state.rate;
                    }
                } else if !self.clock_sync.is_synced && self.local_player_attached {
                    let approx = DriftController::expected_position_ms(&state, state.host_time_ms);
                    if (self.local_player_pos_ms - approx).abs() > HARD_SEEK_THRESHOLD_MS {
                        self.emit_follower_seek(
                            now_ms,
                            approx + SEEK_LEAD_COMPENSATION_MS,
                            false,
                            self.local_player_pos_ms - approx,
                            &mut out,
                        );
                    }
                    if (self.last_applied_speed - state.rate).abs() > 0.002 {
                        out.push(JamOutput::PlayerSetSpeed { rate: state.rate });
                        self.last_applied_speed = state.rate;
                    }
                    if !self.local_player_playing {
                        out.push(JamOutput::PlayerPlay);
                        self.local_player_playing = true;
                    }
                }
                self.last_known_host_state = Some(state);
            }
            JamFrameType::REQ_PLAY if self.cfg.is_host && self.can_peer_control(peer_id) => {
                self.schedule_host_play(self.local_player_pos_ms.max(0), now_ms, &mut out);
            }
            JamFrameType::REQ_PAUSE if self.cfg.is_host && self.can_peer_control(peer_id) => {
                self.apply_host_pause(self.local_player_pos_ms.max(0), now_ms, &mut out);
            }
            JamFrameType::REQ_SEEK if self.cfg.is_host && self.can_peer_control(peer_id) => {
                let req = decode_cbor::<ReqSeekPayload>(&frame.payload)?;
                self.apply_host_seek(req.position_ms.max(0), now_ms, &mut out);
            }
            JamFrameType::REQ_RATE if self.cfg.is_host && self.can_peer_control(peer_id) => {
                let req = decode_cbor::<ReqRatePayload>(&frame.payload)?;
                self.apply_host_rate(req.rate.clamp(0.25, 4.0), now_ms, &mut out);
            }
            JamFrameType::BUFFERING if self.cfg.is_host => {
                self.handle_peer_buffering(peer_id, true, now_ms, &mut out);
            }
            JamFrameType::READY if self.cfg.is_host => {
                self.handle_peer_buffering(peer_id, false, now_ms, &mut out);
            }
            JamFrameType::CHAT => {
                let chat = decode_cbor::<ChatPayload>(&frame.payload)?;
                let msg_id = if chat.message_id.trim().is_empty() {
                    format!("{peer_id}-{}-{}", frame.sent_at, frame.seq)
                } else {
                    chat.message_id.clone()
                };
                if self.seen_chats.insert(msg_id.clone()) {
                    let (sender_id, sender_name) = if self.cfg.is_host {
                        let name = self
                            .participants
                            .iter()
                            .find(|p| p.id == peer_id)
                            .map(|p| p.display_name.clone())
                            .unwrap_or_else(|| chat.sender_name.clone());
                        (peer_id.to_string(), name)
                    } else {
                        let sid = if chat.sender_id.trim().is_empty() {
                            peer_id.to_string()
                        } else {
                            chat.sender_id.clone()
                        };
                        let sname = if chat.sender_name.trim().is_empty() {
                            self.participants
                                .iter()
                                .find(|p| p.id == sid)
                                .map(|p| p.display_name.clone())
                                .unwrap_or_else(|| sid.clone())
                        } else {
                            chat.sender_name.clone()
                        };
                        (sid, sname)
                    };
                    let text: String = chat.text.chars().take(500).collect();
                    if sender_id != self.cfg.local_uid {
                        out.push(JamOutput::ChatReceived {
                            id: msg_id.clone(),
                            sender_id: sender_id.clone(),
                            sender_name: sender_name.clone(),
                            text: text.clone(),
                            sent_at_ms: now_ms,
                            is_local: false,
                        });
                    }
                    if self.cfg.is_host {
                        let relay_payload = encode_cbor(&ChatPayload {
                            message_id: msg_id,
                            sender_id,
                            sender_name,
                            text,
                        })?;
                        let relay = self.next_frame(JamFrameType::CHAT, relay_payload, now_ms);
                        self.relay_to_others(peer_id, &relay, &mut out);
                    }
                }
            }
            JamFrameType::REACT => {
                let react = decode_cbor::<ReactPayload>(&frame.payload)?;
                let rid = if react.reaction_id != 0 {
                    react.reaction_id
                } else {
                    frame.sent_at
                };
                if self.seen_reactions.insert(rid) {
                    let (sender_id, sender_name) = if self.cfg.is_host {
                        let name = self
                            .participants
                            .iter()
                            .find(|p| p.id == peer_id)
                            .map(|p| p.display_name.clone())
                            .unwrap_or_else(|| react.sender_name.clone());
                        (peer_id.to_string(), name)
                    } else {
                        let sid = if react.sender_id.trim().is_empty() {
                            peer_id.to_string()
                        } else {
                            react.sender_id.clone()
                        };
                        let sname = if react.sender_name.trim().is_empty() {
                            self.participants
                                .iter()
                                .find(|p| p.id == sid)
                                .map(|p| p.display_name.clone())
                                .unwrap_or_else(|| sid.clone())
                        } else {
                            react.sender_name.clone()
                        };
                        (sid, sname)
                    };
                    let sym: String = react.symbol.chars().take(8).collect();
                    let clamped_pos = react.position_ms.map(|p| p.max(0));
                    if let Some(pos) = clamped_pos {
                        self.record_pinned_reaction(PinnedReaction {
                            id: rid,
                            sender_id: sender_id.clone(),
                            sender_name: sender_name.clone(),
                            symbol: sym.clone(),
                            position_ms: pos,
                        });
                    }
                    if sender_id != self.cfg.local_uid {
                        out.push(JamOutput::ReactionReceived {
                            id: rid,
                            sender_id: sender_id.clone(),
                            sender_name: sender_name.clone(),
                            symbol: sym.clone(),
                            sent_at_ms: now_ms,
                            position_ms: clamped_pos,
                        });
                    }
                    if self.cfg.is_host {
                        let relay_payload = encode_cbor(&ReactPayload {
                            reaction_id: rid,
                            sender_id,
                            sender_name,
                            symbol: sym,
                            position_ms: clamped_pos,
                        })?;
                        let relay = self.next_frame(JamFrameType::REACT, relay_payload, now_ms);
                        self.relay_to_others(peer_id, &relay, &mut out);
                    }
                }
            }
            JamFrameType::SUBTITLE_SHARE => {
                let sub = decode_cbor::<SubtitleSharePayload>(&frame.payload)?;
                if !sub.file_name.trim().is_empty()
                    && !sub.content.is_empty()
                    && sub.content.len() <= MAX_SUBTITLE_SHARE_BYTES
                {
                    out.push(JamOutput::SubtitleReceived {
                        file_name: sub.file_name,
                        content: sub.content,
                    });
                    if self.cfg.is_host {
                        let relay =
                            self.next_frame(JamFrameType::SUBTITLE_SHARE, frame.payload, now_ms);
                        self.relay_to_others(peer_id, &relay, &mut out);
                    }
                }
            }
            JamFrameType::READY_CHECK if !self.cfg.is_host => {
                let rc = decode_cbor::<ReadyCheckPayload>(&frame.payload)?;
                if rc.active {
                    self.ready_check_state = Some(rc);
                    self.countdown_start_host_ms = None;
                } else {
                    self.ready_check_state = None;
                    if let Some(sched) = rc.countdown_start_host_ms {
                        self.countdown_start_host_ms = Some(sched);
                        let local_start = if self.clock_sync.is_synced {
                            self.clock_sync.host_to_local_ms(sched)
                        } else {
                            now_ms
                                + (sched - frame.sent_at).clamp(0, READY_CHECK_COUNTDOWN_MS + 500)
                        };
                        if local_start > now_ms {
                            self.follower_scheduled_play_at_ms = Some(local_start);
                        }
                    }
                }
            }
            JamFrameType::READY_ACK if self.cfg.is_host => {
                let ack = decode_cbor::<ReadyAckPayload>(&frame.payload)?;
                let mut should_start_countdown = false;
                let mut updated_rc: Option<ReadyCheckPayload> = None;
                if let Some(ref mut rc) = self.ready_check_state {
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
                        updated_rc = Some(rc.clone());
                    }
                }
                if let Some(rc_val) = updated_rc {
                    if self.all_participants_ready(&rc_val) {
                        should_start_countdown = true;
                    } else if let Ok(payload) = encode_cbor(&rc_val) {
                        let bcast = self.next_frame(JamFrameType::READY_CHECK, payload, now_ms);
                        out.push(JamOutput::BroadcastFrame { frame: bcast });
                    }
                }
                if should_start_countdown {
                    self.begin_ready_check_countdown(now_ms, &mut out);
                }
            }
            JamFrameType::QUEUE_STATE if !self.cfg.is_host => {
                let qs = decode_cbor::<QueueStatePayload>(&frame.payload)?;
                if qs.queue_seq >= self.queue_seq {
                    self.queue_seq = qs.queue_seq;
                    self.queue_items = qs.items;
                    self.queue_allow_members = qs.can_members_add;
                    self.sort_queue_items();
                }
            }
            JamFrameType::QUEUE_OP if self.cfg.is_host => {
                let qop = decode_cbor::<QueueOpPayload>(&frame.payload)?;
                let actor_name = self
                    .participants
                    .iter()
                    .find(|p| p.id == peer_id)
                    .map(|p| p.display_name.clone())
                    .unwrap_or_else(|| peer_id.to_string());
                self.apply_host_queue_op(peer_id, &actor_name, qop, now_ms, &mut out);
            }
            JamFrameType::DRAW_STROKE if !self.cfg.is_host => {
                let raw_stroke = decode_cbor::<DrawStrokePayload>(&frame.payload)?;
                let paused_now = !self
                    .last_known_host_state
                    .as_ref()
                    .is_some_and(|s| s.playing && s.waiting_for_name.is_none());
                if paused_now {
                    if let Some(sanitized) = sanitize_draw_stroke(raw_stroke, peer_id) {
                        upsert_draw_stroke(&mut self.draw_strokes, sanitized);
                    }
                }
            }
            JamFrameType::DRAW_CLEAR if !self.cfg.is_host => {
                self.draw_strokes.clear();
            }
            JamFrameType::VOICE_STATE => {
                let vs = decode_cbor::<VoiceStatePayload>(&frame.payload)?;
                let actor_id = if self.cfg.is_host || vs.participant_id.trim().is_empty() {
                    peer_id.to_string()
                } else {
                    vs.participant_id.clone()
                };
                if vs.speaking {
                    self.speaking_peer_ids.insert(actor_id.clone());
                } else {
                    self.speaking_peer_ids.remove(&actor_id);
                }
                if self.cfg.is_host {
                    if let Ok(payload) = encode_cbor(&VoiceStatePayload {
                        participant_id: actor_id,
                        speaking: vs.speaking,
                        open_mic: vs.open_mic,
                    }) {
                        let bcast = self.next_frame(JamFrameType::VOICE_STATE, payload, now_ms);
                        self.relay_to_others(peer_id, &bcast, &mut out);
                    }
                }
            }
            JamFrameType::BYE => {
                if !self.cfg.is_host && peer_id == self.cfg.host_uid {
                    return Ok(self.on_host_left(now_ms));
                } else if self.cfg.is_host {
                    self.participants.retain(|p| p.id != peer_id);
                    self.buffering_started_at.remove(peer_id);
                    self.speaking_peer_ids.remove(peer_id);
                    self.muted_voice_peer_ids.remove(peer_id);
                    if let Some(rc_val) = self.ready_check_state.clone() {
                        if rc_val.active && self.all_participants_ready(&rc_val) {
                            self.begin_ready_check_countdown(now_ms, &mut out);
                        }
                    }
                    self.evaluate_buffering_gate(now_ms, &mut out);
                    self.broadcast_current_host_state(true, now_ms, &mut out);
                }
            }
            _ => {}
        }
        out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
        Ok(out)
    }

    pub fn can_peer_control(&self, peer_id: &str) -> bool {
        let p = self.participants.iter().find(|x| x.id == peer_id);
        if p.is_some_and(|x| x.is_host) || (self.cfg.is_host && peer_id == self.cfg.local_uid) {
            return true;
        }
        self.control_mode == JamControlMode::EVERYONE || p.is_some_and(|x| x.can_control)
    }

    pub fn can_local_control(&self) -> bool {
        self.can_peer_control(&self.cfg.local_uid)
    }

    pub fn is_peer_authorized_for_video_change(&self, peer_id: &str) -> bool {
        let p = self.participants.iter().find(|x| x.id == peer_id);
        if p.is_some_and(|x| x.is_host) || (self.cfg.is_host && peer_id == self.cfg.local_uid) {
            return true;
        }
        self.allow_viewer_video_change && self.can_peer_control(peer_id)
    }

    pub fn is_local_authorized_for_video_change(&self) -> bool {
        self.cfg.is_host || self.is_peer_authorized_for_video_change(&self.cfg.local_uid)
    }

    pub fn can_accept_participant(&self, participant_id: &str) -> bool {
        self.participants.iter().any(|p| p.id == participant_id)
            || self.participants.len() < MAX_PARTICIPANTS
    }

    #[allow(clippy::too_many_arguments)]
    pub fn upsert_participant(
        &mut self,
        id: String,
        display_name: String,
        avatar_color: i32,
        is_host: bool,
        file_matched: bool,
        can_control: bool,
        now_ms: i64,
    ) -> (bool, Vec<JamOutput>) {
        if self.cfg.is_host && !self.can_accept_participant(&id) {
            return (false, Vec::new());
        }
        if let Some(existing) = self.participants.iter_mut().find(|p| p.id == id) {
            existing.display_name = display_name;
            existing.avatar_color = avatar_color;
            existing.is_host = is_host;
            existing.file_matched = file_matched;
            existing.can_control = can_control;
            existing.connected = true;
            existing.disconnected_at_ms = None;
        } else {
            let order = self.next_join_order;
            self.next_join_order += 1;
            self.participants.push(ParticipantState {
                id,
                display_name,
                avatar_color,
                is_host,
                file_matched,
                is_buffering: false,
                can_control,
                catching_up: false,
                joined_order: order,
                connected: true,
                disconnected_at_ms: None,
                resume_token_hex: String::new(),
            });
        }
        let mut out = Vec::new();
        if self.cfg.is_host {
            if !self.control_manually_set
                && self.participants.len() >= 3
                && self.control_mode != JamControlMode::HOST_ONLY
            {
                self.control_mode = JamControlMode::HOST_ONLY;
            }
            self.broadcast_current_host_state(true, now_ms, &mut out);
            if let Ok(qpayload) = encode_cbor(&QueueStatePayload {
                queue_seq: self.queue_seq,
                items: self.queue_items.clone(),
                can_members_add: self.queue_allow_members,
                external_url: String::new(),
            }) {
                let qframe = self.next_frame(JamFrameType::QUEUE_STATE, qpayload, now_ms);
                out.push(JamOutput::BroadcastFrame { frame: qframe });
            }
        }
        out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
        (true, out)
    }

    pub fn can_peer_add_to_queue(&self, peer_id: &str) -> bool {
        let p = self.participants.iter().find(|x| x.id == peer_id);
        if p.is_some_and(|x| x.is_host) || (self.cfg.is_host && peer_id == self.cfg.local_uid) {
            return true;
        }
        p.is_some_and(|x| x.can_control) || self.queue_allow_members
    }

    pub fn add_queue_item(
        &mut self,
        item_id: String,
        title: String,
        duration_ms: i64,
        playback_mode: JamQueuePlaybackMode,
        now_ms: i64,
    ) -> Vec<JamOutput> {
        let clean_title: String = title.trim().chars().take(120).collect();
        if clean_title.is_empty() || !self.can_peer_add_to_queue(&self.cfg.local_uid) {
            return Vec::new();
        }
        let mut out = Vec::new();
        if self.cfg.is_host {
            let local_uid = self.cfg.local_uid.clone();
            let local_name = self.cfg.display_name.clone();
            self.apply_host_queue_op(
                &local_uid,
                &local_name,
                QueueOpPayload {
                    op: JamQueueOpKind::ADD,
                    item_id,
                    title: clean_title,
                    duration_ms: duration_ms.max(0),
                    playback_mode,
                    can_members_add: self.queue_allow_members,
                    external_url: String::new(),
                },
                now_ms,
                &mut out,
            );
        } else if let Ok(payload) = encode_cbor(&QueueOpPayload {
            op: JamQueueOpKind::ADD,
            item_id,
            title: clean_title,
            duration_ms: duration_ms.max(0),
            playback_mode,
            can_members_add: self.queue_allow_members,
            external_url: String::new(),
        }) {
            let frame = self.next_frame(JamFrameType::QUEUE_OP, payload, now_ms);
            let host = self.cfg.host_uid.clone();
            out.push(JamOutput::SendFrameToPeer {
                peer_id: host,
                frame,
            });
        }
        out
    }

    pub fn upvote_queue_item(&mut self, item_id: &str, now_ms: i64) -> Vec<JamOutput> {
        if item_id.trim().is_empty() {
            return Vec::new();
        }
        let mut out = Vec::new();
        if self.cfg.is_host {
            let local_uid = self.cfg.local_uid.clone();
            let local_name = self.cfg.display_name.clone();
            self.apply_host_queue_op(
                &local_uid,
                &local_name,
                QueueOpPayload {
                    op: JamQueueOpKind::UPVOTE,
                    item_id: item_id.to_string(),
                    title: String::new(),
                    duration_ms: 0,
                    playback_mode: JamQueuePlaybackMode::MODE_A,
                    can_members_add: self.queue_allow_members,
                    external_url: String::new(),
                },
                now_ms,
                &mut out,
            );
        } else if let Ok(payload) = encode_cbor(&QueueOpPayload {
            op: JamQueueOpKind::UPVOTE,
            item_id: item_id.to_string(),
            title: String::new(),
            duration_ms: 0,
            playback_mode: JamQueuePlaybackMode::MODE_A,
            can_members_add: self.queue_allow_members,
            external_url: String::new(),
        }) {
            let frame = self.next_frame(JamFrameType::QUEUE_OP, payload, now_ms);
            let host = self.cfg.host_uid.clone();
            out.push(JamOutput::SendFrameToPeer {
                peer_id: host,
                frame,
            });
        }
        out
    }

    pub fn remove_queue_item(&mut self, item_id: &str, now_ms: i64) -> Vec<JamOutput> {
        if item_id.trim().is_empty() {
            return Vec::new();
        }
        let mut out = Vec::new();
        if self.cfg.is_host {
            let local_uid = self.cfg.local_uid.clone();
            let local_name = self.cfg.display_name.clone();
            self.apply_host_queue_op(
                &local_uid,
                &local_name,
                QueueOpPayload {
                    op: JamQueueOpKind::REMOVE,
                    item_id: item_id.to_string(),
                    title: String::new(),
                    duration_ms: 0,
                    playback_mode: JamQueuePlaybackMode::MODE_A,
                    can_members_add: self.queue_allow_members,
                    external_url: String::new(),
                },
                now_ms,
                &mut out,
            );
        } else if let Ok(payload) = encode_cbor(&QueueOpPayload {
            op: JamQueueOpKind::REMOVE,
            item_id: item_id.to_string(),
            title: String::new(),
            duration_ms: 0,
            playback_mode: JamQueuePlaybackMode::MODE_A,
            can_members_add: self.queue_allow_members,
            external_url: String::new(),
        }) {
            let frame = self.next_frame(JamFrameType::QUEUE_OP, payload, now_ms);
            let host = self.cfg.host_uid.clone();
            out.push(JamOutput::SendFrameToPeer {
                peer_id: host,
                frame,
            });
        }
        out
    }

    pub fn set_queue_item_mode(
        &mut self,
        item_id: &str,
        mode: JamQueuePlaybackMode,
        now_ms: i64,
    ) -> Vec<JamOutput> {
        if item_id.trim().is_empty() {
            return Vec::new();
        }
        let mut out = Vec::new();
        if self.cfg.is_host {
            let local_uid = self.cfg.local_uid.clone();
            let local_name = self.cfg.display_name.clone();
            self.apply_host_queue_op(
                &local_uid,
                &local_name,
                QueueOpPayload {
                    op: JamQueueOpKind::SET_MODE,
                    item_id: item_id.to_string(),
                    title: String::new(),
                    duration_ms: 0,
                    playback_mode: mode,
                    can_members_add: self.queue_allow_members,
                    external_url: String::new(),
                },
                now_ms,
                &mut out,
            );
        } else if self.can_peer_add_to_queue(&self.cfg.local_uid) {
            if let Ok(payload) = encode_cbor(&QueueOpPayload {
                op: JamQueueOpKind::SET_MODE,
                item_id: item_id.to_string(),
                title: String::new(),
                duration_ms: 0,
                playback_mode: mode,
                can_members_add: self.queue_allow_members,
                external_url: String::new(),
            }) {
                let frame = self.next_frame(JamFrameType::QUEUE_OP, payload, now_ms);
                let host = self.cfg.host_uid.clone();
                out.push(JamOutput::SendFrameToPeer {
                    peer_id: host,
                    frame,
                });
            }
        }
        out
    }

    pub fn send_draw_stroke(
        &mut self,
        stroke_id: String,
        color_idx: u8,
        points: Vec<DrawPoint>,
        now_ms: i64,
    ) -> Vec<JamOutput> {
        if !self.cfg.is_host || self.host_state.playing || self.local_player_playing {
            return Vec::new();
        }
        let raw = DrawStrokePayload {
            stroke_id,
            sender_id: self.cfg.local_uid.clone(),
            color_idx,
            stroke_dp: DRAW_STROKE_DP,
            points,
        };
        let Some(clean) = sanitize_draw_stroke(raw, &self.cfg.local_uid) else {
            return Vec::new();
        };
        upsert_draw_stroke(&mut self.draw_strokes, clean.clone());
        let mut out = Vec::new();
        if let Ok(payload) = encode_cbor(&clean) {
            let frame = self.next_frame(JamFrameType::DRAW_STROKE, payload, now_ms);
            out.push(JamOutput::BroadcastFrame { frame });
        }
        out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
        out
    }

    pub fn clear_draw_strokes(&mut self, now_ms: i64) -> Vec<JamOutput> {
        if !self.cfg.is_host {
            return Vec::new();
        }
        let mut out = Vec::new();
        self.clear_draw_strokes_internal(now_ms, true, &mut out);
        out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
        out
    }

    pub fn set_voice_speaking(&mut self, speaking: bool, now_ms: i64) -> Vec<JamOutput> {
        self.local_voice_speaking = speaking;
        if speaking {
            self.speaking_peer_ids.insert(self.cfg.local_uid.clone());
        } else {
            self.speaking_peer_ids.remove(&self.cfg.local_uid);
        }
        let mut out = Vec::new();
        if let Ok(payload) = encode_cbor(&VoiceStatePayload {
            participant_id: self.cfg.local_uid.clone(),
            speaking,
            open_mic: self.voice_open_mic,
        }) {
            let frame = self.next_frame(JamFrameType::VOICE_STATE, payload, now_ms);
            if self.cfg.is_host {
                out.push(JamOutput::BroadcastFrame { frame });
            } else {
                let host = self.cfg.host_uid.clone();
                out.push(JamOutput::SendFrameToPeer {
                    peer_id: host,
                    frame,
                });
            }
        }
        out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
        out
    }

    pub fn set_voice_open_mic(&mut self, open_mic: bool, now_ms: i64) -> Vec<JamOutput> {
        self.voice_open_mic = open_mic;
        if !open_mic && self.local_voice_speaking {
            return self.set_voice_speaking(false, now_ms);
        }
        if open_mic && !self.local_voice_speaking {
            return self.set_voice_speaking(true, now_ms);
        }
        vec![JamOutput::SnapshotUpdated(self.snapshot(now_ms))]
    }

    pub fn set_peer_voice_muted(
        &mut self,
        peer_id: &str,
        muted: bool,
        now_ms: i64,
    ) -> Vec<JamOutput> {
        if peer_id == self.cfg.local_uid {
            return Vec::new();
        }
        if muted {
            self.muted_voice_peer_ids.insert(peer_id.to_string());
        } else {
            self.muted_voice_peer_ids.remove(peer_id);
        }
        vec![JamOutput::SnapshotUpdated(self.snapshot(now_ms))]
    }

    pub fn current_video_duck_factor(&self) -> f32 {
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

    fn clear_draw_strokes_internal(
        &mut self,
        now_ms: i64,
        broadcast: bool,
        out: &mut Vec<JamOutput>,
    ) {
        let had = !self.draw_strokes.is_empty();
        self.draw_strokes.clear();
        if broadcast && self.cfg.is_host && had {
            let frame = self.next_frame(JamFrameType::DRAW_CLEAR, Vec::new(), now_ms);
            out.push(JamOutput::BroadcastFrame { frame });
        }
    }

    pub fn set_queue_allow_members(&mut self, allowed: bool, now_ms: i64) -> Vec<JamOutput> {
        if !self.cfg.is_host {
            return Vec::new();
        }
        let mut out = Vec::new();
        let local_uid = self.cfg.local_uid.clone();
        let local_name = self.cfg.display_name.clone();
        self.apply_host_queue_op(
            &local_uid,
            &local_name,
            QueueOpPayload {
                op: JamQueueOpKind::SET_PERMISSION,
                item_id: String::new(),
                title: String::new(),
                duration_ms: 0,
                playback_mode: JamQueuePlaybackMode::MODE_A,
                can_members_add: allowed,
                external_url: String::new(),
            },
            now_ms,
            &mut out,
        );
        out
    }

    pub fn advance_queue(
        &mut self,
        mode_override: Option<JamQueuePlaybackMode>,
        now_ms: i64,
    ) -> Vec<JamOutput> {
        if !self.cfg.is_host {
            return Vec::new();
        }
        let Some(mut top) = (!self.queue_items.is_empty()).then(|| self.queue_items.remove(0))
        else {
            return Vec::new();
        };
        if let Some(m) = mode_override {
            top.playback_mode = m;
        }
        let mut out = Vec::new();
        self.queue_seq += 1;
        self.broadcast_queue_state(now_ms, &mut out);
        out.push(JamOutput::QueueItemStarted { item: top });
        out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
        out
    }

    fn sort_queue_items(&mut self) {
        self.queue_items.sort_by(|a, b| {
            b.voter_ids
                .len()
                .cmp(&a.voter_ids.len())
                .then_with(|| a.added_seq.cmp(&b.added_seq))
        });
    }

    fn broadcast_queue_state(&mut self, now_ms: i64, out: &mut Vec<JamOutput>) {
        if let Ok(payload) = encode_cbor(&QueueStatePayload {
            queue_seq: self.queue_seq,
            items: self.queue_items.clone(),
            can_members_add: self.queue_allow_members,
            external_url: String::new(),
        }) {
            let frame = self.next_frame(JamFrameType::QUEUE_STATE, payload, now_ms);
            out.push(JamOutput::BroadcastFrame { frame });
        }
    }

    fn apply_host_queue_op(
        &mut self,
        actor_id: &str,
        actor_name: &str,
        op: QueueOpPayload,
        now_ms: i64,
        out: &mut Vec<JamOutput>,
    ) {
        if !self.cfg.is_host {
            return;
        }
        match op.op {
            JamQueueOpKind::ADD => {
                if !self.can_peer_add_to_queue(actor_id) {
                    return;
                }
                let title: String = op.title.trim().chars().take(120).collect();
                if title.is_empty() {
                    return;
                }
                self.queue_add_seq += 1;
                let seq = self.queue_add_seq;
                let id = if op.item_id.trim().is_empty() {
                    format!("q-{now_ms}-{seq}")
                } else {
                    op.item_id.clone()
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
                self.broadcast_queue_state(now_ms, out);
                out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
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
                    self.broadcast_queue_state(now_ms, out);
                    out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
                }
            }
            JamQueueOpKind::REMOVE => {
                let before = self.queue_items.len();
                let is_owner = self
                    .queue_items
                    .iter()
                    .any(|i| i.item_id == op.item_id && i.added_by_id == actor_id);
                if self.is_peer_host(actor_id) || is_owner {
                    self.queue_items.retain(|i| i.item_id != op.item_id);
                    if self.queue_items.len() != before {
                        self.queue_seq += 1;
                        self.broadcast_queue_state(now_ms, out);
                        out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
                    }
                }
            }
            JamQueueOpKind::SET_MODE => {
                if !self.can_peer_add_to_queue(actor_id) {
                    return;
                }
                if let Some(item) = self
                    .queue_items
                    .iter_mut()
                    .find(|i| i.item_id == op.item_id)
                {
                    item.playback_mode = op.playback_mode;
                    self.queue_seq += 1;
                    self.broadcast_queue_state(now_ms, out);
                    out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
                }
            }
            JamQueueOpKind::ADVANCE => {
                if self.can_peer_control(actor_id) && !self.queue_items.is_empty() {
                    let mut top = self.queue_items.remove(0);
                    top.playback_mode = op.playback_mode;
                    self.queue_seq += 1;
                    self.broadcast_queue_state(now_ms, out);
                    out.push(JamOutput::QueueItemStarted { item: top });
                    out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
                }
            }
            JamQueueOpKind::SET_PERMISSION => {
                if self.is_peer_host(actor_id) {
                    self.queue_allow_members = op.can_members_add;
                    self.queue_seq += 1;
                    self.broadcast_queue_state(now_ms, out);
                    out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
                }
            }
        }
    }

    fn is_peer_host(&self, peer_id: &str) -> bool {
        (self.cfg.is_host && peer_id == self.cfg.local_uid)
            || self
                .participants
                .iter()
                .any(|p| p.id == peer_id && p.is_host)
    }

    pub fn remove_participant(&mut self, peer_id: &str, now_ms: i64) -> Vec<JamOutput> {
        self.participants.retain(|p| p.id != peer_id);
        self.buffering_started_at.remove(peer_id);
        self.speaking_peer_ids.remove(peer_id);
        self.muted_voice_peer_ids.remove(peer_id);
        let mut out = Vec::new();
        if self.cfg.is_host {
            self.evaluate_buffering_gate(now_ms, &mut out);
            self.broadcast_current_host_state(true, now_ms, &mut out);
        }
        out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
        out
    }

    pub fn set_peer_control(
        &mut self,
        peer_id: &str,
        allowed: bool,
        now_ms: i64,
    ) -> Vec<JamOutput> {
        if !self.cfg.is_host || peer_id == self.cfg.local_uid {
            return Vec::new();
        }
        let Some(p) = self.participants.iter_mut().find(|p| p.id == peer_id) else {
            return Vec::new();
        };
        if p.can_control == allowed {
            return Vec::new();
        }
        p.can_control = allowed;
        let mut out = Vec::new();
        self.broadcast_current_host_state(true, now_ms, &mut out);
        out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
        out
    }

    pub fn set_allow_viewer_video_change(&mut self, allowed: bool, now_ms: i64) -> Vec<JamOutput> {
        if !self.cfg.is_host || self.allow_viewer_video_change == allowed {
            return Vec::new();
        }
        self.allow_viewer_video_change = allowed;
        let mut out = Vec::new();
        self.broadcast_current_host_state(true, now_ms, &mut out);
        out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
        out
    }

    pub fn reset_for_media_switch(
        &mut self,
        source_peer_id: String,
        now_ms: i64,
    ) -> Vec<JamOutput> {
        if !self.cfg.is_host {
            return Vec::new();
        }
        self.active_source_peer_id = source_peer_id;
        self.host_scheduled_play_at_ms = None;
        self.paused_by_buffering = false;
        self.resume_after_buffer = false;
        self.waiting_for_peer_id = None;
        self.waiting_for_name = None;
        self.buffering_started_at.clear();
        for p in &mut self.participants {
            p.is_buffering = false;
        }
        self.local_player_playing = false;
        self.local_player_pos_ms = 0;
        self.pinned_reactions.clear();
        self.room_state_seq += 1;
        self.host_state = RoomStatePayload {
            playing: false,
            position_ms: 0,
            rate: self.host_state.rate,
            host_time_ms: now_ms,
            scheduled_start_host_ms: None,
            control_mode: self.control_mode,
            waiting_for_name: None,
            state_seq: self.room_state_seq,
            participants: Vec::new(),
            active_source_peer_id: self.active_source_peer_id.clone(),
            allow_viewer_video_change: self.allow_viewer_video_change,
        };
        let mut out = vec![
            JamOutput::PlayerPause,
            JamOutput::PlayerSeek { position_ms: 0 },
        ];
        self.broadcast_state_frame(now_ms, &mut out);
        out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
        out
    }

    pub fn reset_follower_drift_for_switch(&mut self) {
        self.follower_scheduled_play_at_ms = None;
        self.drift_controller.reset();
        self.last_drift_ms = 0;
    }

    pub fn record_bytes_out(&mut self, bytes: u64) {
        self.bytes_out = self.bytes_out.saturating_add(bytes);
    }

    pub fn snapshot(&self, now_ms: i64) -> SessionSnapshot {
        let state = if self.cfg.is_host {
            Some(&self.host_state)
        } else {
            self.last_known_host_state.as_ref()
        };
        let room_position_ms = if self.cfg.is_host {
            if self.host_scheduled_play_at_ms.is_some() {
                self.host_scheduled_play_pos_ms.max(0)
            } else {
                self.local_player_pos_ms.max(0)
            }
        } else if let Some(st) = state {
            if self.clock_sync.is_synced {
                DriftController::expected_position_ms(st, self.clock_sync.local_to_host_ms(now_ms))
            } else {
                st.position_ms.max(0)
            }
        } else {
            self.local_player_pos_ms.max(0)
        };
        let mut speaking_sorted: Vec<String> = self.speaking_peer_ids.iter().cloned().collect();
        speaking_sorted.sort();
        let mut muted_sorted: Vec<String> = self.muted_voice_peer_ids.iter().cloned().collect();
        muted_sorted.sort();
        let video_duck_factor = self.current_video_duck_factor();
        SessionSnapshot {
            phase: self.phase,
            is_host: self.cfg.is_host,
            host_uid: self.cfg.host_uid.clone(),
            status_banner: self.status_banner.clone(),
            error_message: self.error_message.clone(),
            file_match: self.file_match,
            duration_diff_ms: self.duration_diff_ms,
            room_playing: state.is_some_and(|s| s.playing && s.waiting_for_name.is_none()),
            room_rate: state.map_or(self.local_player_rate, |s| s.rate),
            room_position_ms,
            control_mode: self.control_mode,
            waiting_for_name: self.waiting_for_name.clone(),
            drift_ms: if self.cfg.is_host {
                0
            } else {
                self.last_drift_ms
            },
            rtt_ms: if self.cfg.is_host {
                0
            } else {
                self.clock_sync.best_rtt_ms
            },
            clock_synced: self.cfg.is_host || self.clock_sync.is_synced,
            pause_on_buffer: self.pause_on_buffer,
            allow_viewer_video_change: self.allow_viewer_video_change,
            active_source_peer_id: self.active_source_peer_id.clone(),
            local_can_control: self.can_local_control(),
            participants: self.participants.clone(),
            ready_check: self.ready_check_status(now_ms),
            countdown_sec: self.current_countdown_sec(now_ms),
            pinned_reactions: self.pinned_reactions.clone(),
            queue: self.queue_items.clone(),
            local_can_add_queue: self.can_peer_add_to_queue(&self.cfg.local_uid),
            queue_allow_members: self.queue_allow_members,
            draw_strokes: self.draw_strokes.clone(),
            voice_open_mic: self.voice_open_mic,
            local_voice_speaking: self.local_voice_speaking,
            speaking_peer_ids: speaking_sorted,
            muted_voice_peer_ids: muted_sorted,
            video_duck_factor,
            diagnostics: JamDiagnostics {
                path_type: self.path_type,
                rtt_ms: if self.cfg.is_host {
                    0
                } else {
                    self.clock_sync.best_rtt_ms
                },
                clock_offset_ms: if self.cfg.is_host {
                    0
                } else {
                    self.clock_sync.offset_ms
                },
                current_drift_ms: if self.cfg.is_host {
                    0
                } else {
                    self.last_drift_ms
                },
                last_corrections: self.corrections.iter().cloned().collect(),
                bytes_in: self.bytes_in,
                bytes_out: self.bytes_out,
            },
        }
    }

    fn handle_peer_buffering(
        &mut self,
        peer_id: &str,
        buffering: bool,
        now_ms: i64,
        out: &mut Vec<JamOutput>,
    ) {
        let mut newly_slow = false;
        if let Some(p) = self.participants.iter_mut().find(|p| p.id == peer_id) {
            p.is_buffering = buffering;
            if buffering {
                if !self.buffering_started_at.contains_key(peer_id) {
                    self.buffering_started_at
                        .insert(peer_id.to_string(), now_ms);
                    let hist = self.stall_history.entry(peer_id.to_string()).or_default();
                    while let Some(&front) = hist.front() {
                        if now_ms.saturating_sub(front) >= SLOW_GUEST_WINDOW_MS {
                            hist.pop_front();
                        } else {
                            break;
                        }
                    }
                    hist.push_back(now_ms);
                    if hist.len() >= SLOW_GUEST_STALL_LIMIT && !p.is_host {
                        p.catching_up = true;
                        newly_slow = true;
                    }
                }
            } else {
                self.buffering_started_at.remove(peer_id);
                if p.catching_up {
                    let recent_stalls = self.stall_history.get(peer_id).map_or(0, |h| {
                        h.iter()
                            .filter(|&&ts| now_ms.saturating_sub(ts) < SLOW_GUEST_WINDOW_MS)
                            .count()
                    });
                    if recent_stalls < SLOW_GUEST_STALL_LIMIT {
                        p.catching_up = false;
                    }
                }
            }
        }
        if newly_slow && self.waiting_for_peer_id.as_deref() == Some(peer_id) {
            self.buffering_started_at.remove(peer_id);
        }
        self.evaluate_buffering_gate(now_ms, out);
        if newly_slow {
            self.broadcast_current_host_state(true, now_ms, out);
        }
    }

    fn prune_buffer_toggles(&mut self, now_ms: i64) {
        while let Some(&front) = self.buffer_toggle_times.front() {
            if now_ms.saturating_sub(front) >= BUFFER_TOGGLE_WINDOW_MS {
                self.buffer_toggle_times.pop_front();
            } else {
                break;
            }
        }
    }

    fn evaluate_buffering_gate(&mut self, now_ms: i64, out: &mut Vec<JamOutput>) {
        // Ignore guests isolated as slow (`catching_up == true`).
        let stalled = self.buffering_started_at.iter().find_map(|(id, &since)| {
            let p = self.participants.iter().find(|p| p.id == *id)?;
            if !p.catching_up && now_ms.saturating_sub(since) >= BUFFER_PAUSE_THRESHOLD_MS {
                Some((id.clone(), p.display_name.clone()))
            } else {
                None
            }
        });

        if let Some((stalled_id, stalled_name)) = stalled {
            self.prune_buffer_toggles(now_ms);
            let can_pause = self.buffer_toggle_times.is_empty();
            if !self.paused_by_buffering
                && (self.host_state.playing || self.host_scheduled_play_at_ms.is_some())
                && can_pause
            {
                self.paused_by_buffering = true;
                self.buffer_toggle_times.push_back(now_ms);
                self.resume_after_buffer = true;
                self.host_scheduled_play_at_ms = None;
                self.waiting_for_peer_id = Some(stalled_id);
                self.waiting_for_name = Some(stalled_name.clone());
                let pos = self.local_player_pos_ms.max(0);
                out.push(JamOutput::PlayerPause);
                self.local_player_playing = false;
                self.room_state_seq += 1;
                self.host_state.playing = false;
                self.host_state.position_ms = pos;
                self.host_state.host_time_ms = now_ms;
                self.host_state.scheduled_start_host_ms = None;
                self.host_state.waiting_for_name = Some(stalled_name);
                self.host_state.state_seq = self.room_state_seq;
                self.broadcast_state_frame(now_ms, out);
            } else if self.paused_by_buffering
                && self.waiting_for_name.as_deref() != Some(&stalled_name)
            {
                self.waiting_for_peer_id = Some(stalled_id);
                self.waiting_for_name = Some(stalled_name.clone());
                self.room_state_seq += 1;
                self.host_state.waiting_for_name = Some(stalled_name);
                self.host_state.state_seq = self.room_state_seq;
                self.broadcast_state_frame(now_ms, out);
            }
        } else if self.paused_by_buffering {
            let any_active_non_slow = self.buffering_started_at.keys().any(|id| {
                self.participants
                    .iter()
                    .find(|p| p.id == *id)
                    .is_some_and(|p| !p.catching_up)
            });
            if !any_active_non_slow {
                self.paused_by_buffering = false;
                self.prune_buffer_toggles(now_ms);
                self.buffer_toggle_times.push_back(now_ms);
                self.waiting_for_peer_id = None;
                self.waiting_for_name = None;
                if self.resume_after_buffer {
                    self.resume_after_buffer = false;
                    self.schedule_host_play(self.local_player_pos_ms.max(0), now_ms, out);
                } else {
                    self.broadcast_current_host_state(true, now_ms, out);
                }
            }
        }
    }

    fn schedule_host_play(&mut self, position_ms: i64, now_ms: i64, out: &mut Vec<JamOutput>) {
        self.paused_by_buffering = false;
        self.resume_after_buffer = false;
        self.waiting_for_peer_id = None;
        self.waiting_for_name = None;
        let has_guests = self.participants.len() > 1;
        if !has_guests {
            self.clear_draw_strokes_internal(now_ms, true, out);
            self.host_scheduled_play_at_ms = None;
            if (self.local_player_pos_ms - position_ms).abs() > 250 {
                out.push(JamOutput::PlayerSeek { position_ms });
            }
            out.push(JamOutput::PlayerSetSpeed {
                rate: self.host_state.rate,
            });
            out.push(JamOutput::PlayerPlay);
            self.local_player_playing = true;
            self.room_state_seq += 1;
            self.host_state.playing = true;
            self.host_state.position_ms = position_ms;
            self.host_state.host_time_ms = now_ms;
            self.host_state.scheduled_start_host_ms = None;
            self.host_state.waiting_for_name = None;
            self.host_state.state_seq = self.room_state_seq;
            self.broadcast_state_frame(now_ms, out);
            out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
            return;
        }
        let sched = now_ms + PLAY_SCHEDULE_DELAY_MS;
        self.host_scheduled_play_at_ms = Some(sched);
        self.host_scheduled_play_pos_ms = position_ms;
        if (self.local_player_pos_ms - position_ms).abs() > 250 {
            out.push(JamOutput::PlayerSeek { position_ms });
        }
        if self.local_player_playing {
            out.push(JamOutput::PlayerPause);
            self.local_player_playing = false;
        }
        self.room_state_seq += 1;
        self.host_state.playing = true;
        self.host_state.position_ms = position_ms;
        self.host_state.host_time_ms = sched;
        self.host_state.scheduled_start_host_ms = Some(sched);
        self.host_state.waiting_for_name = None;
        self.host_state.state_seq = self.room_state_seq;
        self.broadcast_state_frame(now_ms, out);
        out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
    }

    fn all_participants_ready(&self, rc: &ReadyCheckPayload) -> bool {
        self.participants
            .iter()
            .filter(|p| p.connected)
            .all(|p| rc.ready_peer_ids.contains(&p.id))
    }

    fn ready_check_status(&self, now_ms: i64) -> Option<ReadyCheckStatus> {
        let rc = self.ready_check_state.as_ref()?;
        if !rc.active {
            return None;
        }
        let host_now = if self.cfg.is_host {
            now_ms
        } else if self.clock_sync.is_synced {
            self.clock_sync.local_to_host_ms(now_ms)
        } else {
            now_ms
        };
        let remaining_ms = (rc.deadline_host_ms - host_now).max(0);
        let remaining_wait_sec = ((remaining_ms + 999) / 1000) as i32;
        let can_force_start = self.cfg.is_host && host_now >= rc.deadline_host_ms;
        let total_count = self.participants.len().max(rc.ready_peer_ids.len()) as u32;
        Some(ReadyCheckStatus {
            check_id: rc.check_id.clone(),
            active: true,
            local_ready: rc.ready_peer_ids.contains(&self.cfg.local_uid),
            ready_count: rc.ready_peer_ids.len() as u32,
            total_count,
            ready_peer_ids: rc.ready_peer_ids.clone(),
            remaining_wait_sec,
            can_force_start,
        })
    }

    fn current_countdown_sec(&self, now_ms: i64) -> Option<i32> {
        let target_host_ms = self.countdown_start_host_ms?;
        let host_now = if self.cfg.is_host {
            now_ms
        } else if self.clock_sync.is_synced {
            self.clock_sync.local_to_host_ms(now_ms)
        } else {
            return None;
        };
        let rem_ms = target_host_ms - host_now;
        if rem_ms <= 0 {
            None
        } else {
            Some(((rem_ms + 999) / 1000).clamp(1, 3) as i32)
        }
    }

    fn begin_ready_check_countdown(&mut self, now_ms: i64, out: &mut Vec<JamOutput>) {
        let prev = self.ready_check_state.take();
        let sched = now_ms + READY_CHECK_COUNTDOWN_MS;
        let pos = self.local_player_pos_ms.max(0);
        self.countdown_start_host_ms = Some(sched);
        self.host_scheduled_play_at_ms = Some(sched);
        self.host_scheduled_play_pos_ms = pos;
        if (self.local_player_pos_ms - pos).abs() > 250 {
            out.push(JamOutput::PlayerSeek { position_ms: pos });
        }
        if self.local_player_playing {
            out.push(JamOutput::PlayerPause);
            self.local_player_playing = false;
        }
        self.paused_by_buffering = false;
        self.resume_after_buffer = false;
        self.waiting_for_peer_id = None;
        self.waiting_for_name = None;
        self.room_state_seq += 1;
        self.host_state.playing = true;
        self.host_state.position_ms = pos;
        self.host_state.host_time_ms = now_ms;
        self.host_state.scheduled_start_host_ms = Some(sched);
        self.host_state.waiting_for_name = None;
        self.host_state.state_seq = self.room_state_seq;

        let finished_rc = ReadyCheckPayload {
            check_id: prev.map_or_else(|| format!("rc-{now_ms}"), |p| p.check_id),
            initiated_by: self.cfg.local_uid.clone(),
            active: false,
            deadline_host_ms: now_ms,
            ready_peer_ids: self.participants.iter().map(|p| p.id.clone()).collect(),
            countdown_start_host_ms: Some(sched),
        };
        if let Ok(payload) = encode_cbor(&finished_rc) {
            let frame = self.next_frame(JamFrameType::READY_CHECK, payload, now_ms);
            out.push(JamOutput::BroadcastFrame { frame });
        }
        self.broadcast_state_frame(now_ms, out);
    }

    fn apply_host_pause(&mut self, position_ms: i64, now_ms: i64, out: &mut Vec<JamOutput>) {
        self.ready_check_state = None;
        self.countdown_start_host_ms = None;
        self.host_scheduled_play_at_ms = None;
        self.paused_by_buffering = false;
        self.resume_after_buffer = false;
        self.waiting_for_peer_id = None;
        self.waiting_for_name = None;
        out.push(JamOutput::PlayerPause);
        out.push(JamOutput::PlayerSeek { position_ms });
        self.local_player_playing = false;
        self.room_state_seq += 1;
        self.host_state.playing = false;
        self.host_state.position_ms = position_ms;
        self.host_state.host_time_ms = now_ms;
        self.host_state.scheduled_start_host_ms = None;
        self.host_state.waiting_for_name = None;
        self.host_state.state_seq = self.room_state_seq;
        self.broadcast_state_frame(now_ms, out);
        out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
    }

    fn apply_host_seek(&mut self, position_ms: i64, now_ms: i64, out: &mut Vec<JamOutput>) {
        out.push(JamOutput::PlayerSeek { position_ms });
        self.local_player_pos_ms = position_ms;
        if self.host_scheduled_play_at_ms.is_some() {
            self.host_scheduled_play_pos_ms = position_ms;
        }
        self.room_state_seq += 1;
        self.host_state.position_ms = position_ms;
        self.host_state.host_time_ms = now_ms;
        self.host_state.scheduled_start_host_ms = None;
        self.host_state.state_seq = self.room_state_seq;
        self.broadcast_state_frame(now_ms, out);
        out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
    }

    fn apply_host_rate(&mut self, rate: f32, now_ms: i64, out: &mut Vec<JamOutput>) {
        out.push(JamOutput::PlayerSetSpeed { rate });
        self.last_applied_speed = rate;
        self.local_player_rate = rate;
        self.room_state_seq += 1;
        self.host_state.position_ms = self.local_player_pos_ms.max(0);
        self.host_state.rate = rate;
        self.host_state.host_time_ms = now_ms;
        self.host_state.scheduled_start_host_ms = None;
        self.host_state.state_seq = self.room_state_seq;
        self.broadcast_state_frame(now_ms, out);
        out.push(JamOutput::SnapshotUpdated(self.snapshot(now_ms)));
    }

    fn broadcast_current_host_state(&mut self, force: bool, now_ms: i64, out: &mut Vec<JamOutput>) {
        if !force
            && self.last_heartbeat_at_ms != i64::MIN
            && now_ms.saturating_sub(self.last_heartbeat_at_ms) < HEARTBEAT_INTERVAL_MS
        {
            return;
        }
        if self.host_scheduled_play_at_ms.is_none() {
            self.room_state_seq += 1;
            self.host_state.playing = self.local_player_playing && !self.paused_by_buffering;
            self.host_state.position_ms = self.local_player_pos_ms.max(0);
            self.host_state.rate = self.local_player_rate.clamp(0.25, 4.0);
            self.host_state.host_time_ms = now_ms;
            self.host_state.scheduled_start_host_ms = None;
            self.host_state.control_mode = self.control_mode;
            self.host_state.waiting_for_name = self.waiting_for_name.clone();
            self.host_state.state_seq = self.room_state_seq;
        }
        self.broadcast_state_frame(now_ms, out);
    }

    fn broadcast_state_frame(&mut self, now_ms: i64, out: &mut Vec<JamOutput>) {
        self.last_heartbeat_at_ms = now_ms;
        let summaries: Vec<ParticipantSummary> = self
            .participants
            .iter()
            .map(|p| ParticipantSummary {
                id: p.id.clone(),
                display_name: p.display_name.clone(),
                avatar_color: p.avatar_color,
                is_host: p.is_host,
                file_matched: p.file_matched,
                is_buffering: p.is_buffering,
                can_control: p.can_control,
                catching_up: p.catching_up,
            })
            .collect();
        let mut with_roster = self.host_state.clone();
        with_roster.participants = summaries;
        with_roster.active_source_peer_id = self.active_source_peer_id.clone();
        with_roster.allow_viewer_video_change = self.allow_viewer_video_change;
        if let Ok(payload) = encode_cbor(&with_roster) {
            let frame = self.next_frame(JamFrameType::STATE, payload, now_ms);
            out.push(JamOutput::BroadcastFrame { frame });
        }
    }

    fn merge_remote_roster(&mut self, summaries: &[ParticipantSummary]) {
        let prev: HashMap<String, ParticipantState> = self
            .participants
            .drain(..)
            .map(|p| (p.id.clone(), p))
            .collect();
        for s in summaries {
            let old = prev.get(&s.id);
            let order = old.map_or_else(
                || {
                    let o = self.next_join_order;
                    self.next_join_order += 1;
                    o
                },
                |o| o.joined_order,
            );
            self.participants.push(ParticipantState {
                id: s.id.clone(),
                display_name: s.display_name.clone(),
                avatar_color: s.avatar_color,
                is_host: s.is_host,
                file_matched: s.file_matched,
                is_buffering: s.is_buffering,
                can_control: s.can_control,
                catching_up: s.catching_up,
                joined_order: order,
                connected: old.is_none_or(|o| o.connected),
                disconnected_at_ms: old.and_then(|o| o.disconnected_at_ms),
                resume_token_hex: old.map(|o| o.resume_token_hex.clone()).unwrap_or_default(),
            });
            if s.is_host {
                self.cfg.host_uid = s.id.clone();
            }
        }
        if !self.participants.iter().any(|p| p.id == self.cfg.local_uid) {
            if let Some(local) = prev.get(&self.cfg.local_uid) {
                self.participants.push(local.clone());
            }
        }
    }

    fn emit_follower_seek(
        &mut self,
        now_ms: i64,
        target_ms: i64,
        force: bool,
        drift_ms: i64,
        out: &mut Vec<JamOutput>,
    ) {
        if !self.local_player_attached {
            return;
        }
        let clamped = target_ms.max(0);
        if !force && self.last_seek_applied_at_ms != i64::MIN {
            let elapsed = now_ms.saturating_sub(self.last_seek_applied_at_ms);
            if elapsed < SMALL_SEEK_COOLDOWN_MS
                && (clamped - self.last_seek_target_ms).abs() < HARD_SEEK_THRESHOLD_MS
            {
                return;
            }
            if elapsed < SEEK_COOLDOWN_MS {
                return;
            }
        }
        self.last_seek_applied_at_ms = now_ms;
        self.last_seek_target_ms = clamped;
        self.local_player_pos_ms = clamped;
        out.push(JamOutput::PlayerSeek {
            position_ms: clamped,
        });
        self.push_correction(now_ms, "HardSeek", drift_ms, format!("-> {clamped} ms"));
    }

    fn push_correction(&mut self, at_ms: i64, kind: &str, drift_ms: i64, detail: String) {
        if self.corrections.len() >= MAX_DIAGNOSTIC_CORRECTIONS {
            self.corrections.pop_front();
        }
        self.corrections.push_back(CorrectionEntry {
            at_ms,
            kind: kind.to_string(),
            drift_ms,
            detail,
        });
    }

    fn relay_to_others(&self, exclude_peer: &str, frame: &JamFrame, out: &mut Vec<JamOutput>) {
        for p in &self.participants {
            if p.id != self.cfg.local_uid && p.id != exclude_peer {
                out.push(JamOutput::SendFrameToPeer {
                    peer_id: p.id.clone(),
                    frame: frame.clone(),
                });
            }
        }
    }

    fn next_frame(&mut self, frame_type: JamFrameType, payload: Vec<u8>, now_ms: i64) -> JamFrame {
        self.outgoing_seq += 1;
        JamFrame {
            v: 1,
            seq: self.outgoing_seq,
            frame_type,
            sent_at: now_ms,
            payload,
        }
    }
}

pub fn sanitize_draw_stroke(
    mut raw: DrawStrokePayload,
    default_sender_id: &str,
) -> Option<DrawStrokePayload> {
    let clean_id: String = raw.stroke_id.trim().chars().take(64).collect();
    if clean_id.is_empty() || raw.points.is_empty() {
        return None;
    }
    raw.stroke_id = clean_id;
    if raw.sender_id.trim().is_empty() {
        raw.sender_id = default_sender_id.to_string();
    }
    raw.color_idx = raw.color_idx.min(2);
    raw.stroke_dp = DRAW_STROKE_DP;
    raw.points.truncate(DRAW_MAX_POINTS_PER_STROKE);
    raw.points.retain(|p| p.x.is_finite() && p.y.is_finite());
    if raw.points.is_empty() {
        return None;
    }
    for p in &mut raw.points {
        p.x = p.x.clamp(0.0, 1.0);
        p.y = p.y.clamp(0.0, 1.0);
    }
    Some(raw)
}

pub fn upsert_draw_stroke(strokes: &mut Vec<DrawStrokePayload>, stroke: DrawStrokePayload) {
    if let Some(existing) = strokes.iter_mut().find(|s| s.stroke_id == stroke.stroke_id) {
        *existing = stroke;
    } else {
        if strokes.len() >= DRAW_MAX_STROKES {
            strokes.remove(0);
        }
        strokes.push(stroke);
    }
}
