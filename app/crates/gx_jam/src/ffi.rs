use std::sync::Mutex;

use crate::clock_sync::ClockSync;
use crate::drift::{DriftController, DriftCorrection};
use crate::error::JamError;
use crate::protocol::{
    decode_cbor, encode_cbor, frame_allowed_over_aead_relay, is_friend_presence_online,
    scheduled_reminder_trigger_ms, DrawPoint, DrawStrokePayload, FileFingerprintPayload,
    JamControlMode, JamFrame, JamFrameType, JamQueuePlaybackMode, SharedQueueItem,
    AEAD_RELAY_STREAM_BLOCKED_MSG, HOST_LEFT_WAITING_MSG, MAX_AEAD_FRAME_BYTES,
    MAX_CBOR_FRAME_BYTES, MAX_GUESTS, MAX_PARTICIPANTS, PRESENCE_HEARTBEAT_INTERVAL_MS,
    PROTOCOL_VERSION_MAJOR, PROTOCOL_VERSION_MINOR, RECONNECTING_STATUS_MSG,
    VERSION_MISMATCH_MESSAGE,
};
use crate::session::{
    JamDiagnostics, JamOutput, JamSessionPhase, PinnedReaction, ReadyCheckStatus, SansIoJamSession,
    SessionConfig, SessionSnapshot,
};
use crate::transport::{JamConnectionKind, RelayFallbackTracker};

#[uniffi::export]
pub fn jam_protocol_version_major() -> u16 {
    PROTOCOL_VERSION_MAJOR
}

#[uniffi::export]
pub fn jam_protocol_version_minor() -> u16 {
    PROTOCOL_VERSION_MINOR
}

#[uniffi::export]
pub fn jam_version_mismatch_message() -> String {
    VERSION_MISMATCH_MESSAGE.to_string()
}

#[uniffi::export]
pub fn jam_frame_allowed_over_relay(frame_type: JamFrameType) -> bool {
    frame_allowed_over_aead_relay(frame_type)
}

#[uniffi::export]
pub fn jam_max_participants() -> u32 {
    MAX_PARTICIPANTS as u32
}

#[uniffi::export]
pub fn jam_max_guests() -> u32 {
    MAX_GUESTS as u32
}

#[uniffi::export]
pub fn jam_max_cbor_frame_bytes() -> u64 {
    MAX_CBOR_FRAME_BYTES as u64
}

#[uniffi::export]
pub fn jam_max_aead_frame_bytes() -> u64 {
    MAX_AEAD_FRAME_BYTES as u64
}

#[uniffi::export]
pub fn jam_reconnecting_message() -> String {
    RECONNECTING_STATUS_MSG.to_string()
}

#[uniffi::export]
pub fn jam_host_left_waiting_message() -> String {
    HOST_LEFT_WAITING_MSG.to_string()
}

#[uniffi::export]
pub fn jam_aead_relay_stream_blocked_message() -> String {
    AEAD_RELAY_STREAM_BLOCKED_MSG.to_string()
}

#[uniffi::export]
pub fn jam_validate_cbor_frame(cbor_bytes: Vec<u8>) -> Result<(), JamError> {
    let _: JamFrame = decode_cbor(&cbor_bytes)?;
    Ok(())
}

#[uniffi::export]
pub fn jam_scheduled_reminder_trigger_ms(
    scheduled_start_epoch_ms: i64,
    now_ms: i64,
) -> Option<i64> {
    scheduled_reminder_trigger_ms(scheduled_start_epoch_ms, now_ms)
}

#[uniffi::export]
pub fn jam_presence_heartbeat_interval_ms() -> i64 {
    PRESENCE_HEARTBEAT_INTERVAL_MS
}

#[uniffi::export]
pub fn jam_is_friend_presence_online(last_seen_ms: i64, now_ms: i64) -> bool {
    is_friend_presence_online(last_seen_ms, now_ms)
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct FfiParticipant {
    pub id: String,
    pub display_name: String,
    pub avatar_color: i32,
    pub is_host: bool,
    pub file_matched: bool,
    pub is_buffering: bool,
    pub can_control: bool,
    pub catching_up: bool,
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct FfiSessionSnapshot {
    pub phase: JamSessionPhase,
    pub is_host: bool,
    pub host_uid: String,
    pub status_banner: Option<String>,
    pub error_message: Option<String>,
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
    pub participants: Vec<FfiParticipant>,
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

#[derive(Clone, Debug, uniffi::Enum)]
#[allow(clippy::large_enum_variant)]
pub enum FfiJamAction {
    SendFrameToPeer {
        peer_id: String,
        frame_cbor: Vec<u8>,
        frame_type: JamFrameType,
    },
    BroadcastFrame {
        frame_cbor: Vec<u8>,
        frame_type: JamFrameType,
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
    SnapshotUpdated {
        snapshot: FfiSessionSnapshot,
    },
}

fn convert_snapshot(snap: SessionSnapshot) -> FfiSessionSnapshot {
    FfiSessionSnapshot {
        phase: snap.phase,
        is_host: snap.is_host,
        host_uid: snap.host_uid,
        status_banner: snap.status_banner,
        error_message: snap.error_message,
        room_playing: snap.room_playing,
        room_rate: snap.room_rate,
        room_position_ms: snap.room_position_ms,
        control_mode: snap.control_mode,
        waiting_for_name: snap.waiting_for_name,
        drift_ms: snap.drift_ms,
        rtt_ms: snap.rtt_ms,
        clock_synced: snap.clock_synced,
        pause_on_buffer: snap.pause_on_buffer,
        allow_viewer_video_change: snap.allow_viewer_video_change,
        active_source_peer_id: snap.active_source_peer_id,
        local_can_control: snap.local_can_control,
        participants: snap
            .participants
            .into_iter()
            .map(|p| FfiParticipant {
                id: p.id,
                display_name: p.display_name,
                avatar_color: p.avatar_color,
                is_host: p.is_host,
                file_matched: p.file_matched,
                is_buffering: p.is_buffering,
                can_control: p.can_control,
                catching_up: p.catching_up,
            })
            .collect(),
        diagnostics: snap.diagnostics,
        ready_check: snap.ready_check,
        countdown_sec: snap.countdown_sec,
        pinned_reactions: snap.pinned_reactions,
        queue: snap.queue,
        local_can_add_queue: snap.local_can_add_queue,
        queue_allow_members: snap.queue_allow_members,
        draw_strokes: snap.draw_strokes,
        voice_open_mic: snap.voice_open_mic,
        local_voice_speaking: snap.local_voice_speaking,
        speaking_peer_ids: snap.speaking_peer_ids,
        muted_voice_peer_ids: snap.muted_voice_peer_ids,
        video_duck_factor: snap.video_duck_factor,
    }
}

fn convert_outputs(items: Vec<JamOutput>) -> Vec<FfiJamAction> {
    items
        .into_iter()
        .filter_map(|item| match item {
            JamOutput::SendFrameToPeer { peer_id, frame } => {
                let ft = frame.frame_type;
                encode_cbor(&frame)
                    .ok()
                    .map(|cbor| FfiJamAction::SendFrameToPeer {
                        peer_id,
                        frame_cbor: cbor,
                        frame_type: ft,
                    })
            }
            JamOutput::BroadcastFrame { frame } => {
                let ft = frame.frame_type;
                encode_cbor(&frame)
                    .ok()
                    .map(|cbor| FfiJamAction::BroadcastFrame {
                        frame_cbor: cbor,
                        frame_type: ft,
                    })
            }
            JamOutput::PlayerPlay => Some(FfiJamAction::PlayerPlay),
            JamOutput::PlayerPause => Some(FfiJamAction::PlayerPause),
            JamOutput::PlayerSeek { position_ms } => Some(FfiJamAction::PlayerSeek { position_ms }),
            JamOutput::PlayerSetSpeed { rate } => Some(FfiJamAction::PlayerSetSpeed { rate }),
            JamOutput::ChatReceived {
                id,
                sender_id,
                sender_name,
                text,
                sent_at_ms,
                is_local,
            } => Some(FfiJamAction::ChatReceived {
                id,
                sender_id,
                sender_name,
                text,
                sent_at_ms,
                is_local,
            }),
            JamOutput::ReactionReceived {
                id,
                sender_id,
                sender_name,
                symbol,
                sent_at_ms,
                position_ms,
            } => Some(FfiJamAction::ReactionReceived {
                id,
                sender_id,
                sender_name,
                symbol,
                sent_at_ms,
                position_ms,
            }),
            JamOutput::SubtitleReceived { file_name, content } => {
                Some(FfiJamAction::SubtitleReceived { file_name, content })
            }
            JamOutput::QueueItemStarted { item } => Some(FfiJamAction::QueueItemStarted { item }),
            JamOutput::BecameHost { new_host_uid } => {
                Some(FfiJamAction::BecameHost { new_host_uid })
            }
            JamOutput::WaitingForHost { message } => Some(FfiJamAction::WaitingForHost { message }),
            JamOutput::VersionMismatch { message } => {
                Some(FfiJamAction::VersionMismatch { message })
            }
            JamOutput::SnapshotUpdated(snap) => Some(FfiJamAction::SnapshotUpdated {
                snapshot: convert_snapshot(snap),
            }),
        })
        .collect()
}

#[derive(uniffi::Object)]
pub struct GxJamSession {
    inner: Mutex<SansIoJamSession>,
}

#[uniffi::export]
impl GxJamSession {
    #[uniffi::constructor]
    #[allow(clippy::too_many_arguments)]
    pub fn new(
        is_host: bool,
        local_uid: String,
        display_name: String,
        avatar_color: i32,
        host_uid: String,
        tight_sync: bool,
        pause_on_buffer: bool,
        relay_only: bool,
        initial_control_mode: JamControlMode,
        manual_control_mode: bool,
        now_ms: i64,
    ) -> Self {
        let cfg = SessionConfig {
            is_host,
            local_uid,
            display_name,
            avatar_color,
            host_uid,
            tight_sync,
            pause_on_buffer,
            relay_only,
            initial_control_mode,
            manual_control_mode,
            allow_viewer_video_change: false,
            ready_check_on_play: false,
        };
        Self {
            inner: Mutex::new(SansIoJamSession::new(cfg, now_ms)),
        }
    }

    pub fn build_hello_frame(&self, now_ms: i64) -> Vec<u8> {
        let mut g = self.inner.lock().unwrap();
        let f = g.build_hello_frame(now_ms);
        encode_cbor(&f).unwrap_or_default()
    }

    pub fn update_local_player(&self, position_ms: i64, playing: bool, rate: f32, attached: bool) {
        let mut g = self.inner.lock().unwrap();
        g.update_local_player(position_ms, playing, rate, attached);
    }

    pub fn initialize_host_from_playback(
        &self,
        position_ms: i64,
        playing: bool,
        rate: f32,
        now_ms: i64,
    ) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.initialize_host_from_playback(position_ms, playing, rate, now_ms))
    }

    pub fn set_local_fingerprint(
        &self,
        sha256_hex: String,
        size_bytes: i64,
        duration_ms: i64,
        now_ms: i64,
    ) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        let out = g.set_local_video_fingerprint(
            FileFingerprintPayload {
                sha256_hex,
                size_bytes,
                duration_ms,
            },
            now_ms,
        );
        convert_outputs(out)
    }

    pub fn on_tick(&self, now_ms: i64) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.on_tick(now_ms))
    }

    pub fn on_remote_frame(
        &self,
        peer_id: String,
        frame_cbor: Vec<u8>,
        from_aead_relay: bool,
        now_ms: i64,
    ) -> Result<Vec<FfiJamAction>, JamError> {
        let raw_len = frame_cbor.len();
        let frame: JamFrame = decode_cbor(&frame_cbor)?;
        let mut g = self.inner.lock().unwrap();
        let out = g.on_remote_frame(&peer_id, frame, from_aead_relay, raw_len, now_ms)?;
        Ok(convert_outputs(out))
    }

    pub fn on_local_play(&self, now_ms: i64) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.on_local_play_request(now_ms))
    }

    pub fn on_local_pause(&self, now_ms: i64) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.on_local_pause_request(now_ms))
    }

    pub fn on_local_seek(&self, position_ms: i64, now_ms: i64) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.on_local_seek_request(position_ms, now_ms))
    }

    pub fn on_local_rate(&self, rate: f32, now_ms: i64) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.on_local_rate_request(rate, now_ms))
    }

    pub fn on_local_buffering(&self, buffering: bool, now_ms: i64) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.on_local_buffering_changed(buffering, now_ms))
    }

    pub fn force_resync(&self, now_ms: i64) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.force_resync(now_ms))
    }

    pub fn set_control_mode(&self, mode: JamControlMode, now_ms: i64) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.set_control_mode(mode, now_ms))
    }

    pub fn set_pause_on_buffer(&self, enabled: bool, now_ms: i64) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.set_pause_on_buffer(enabled, now_ms))
    }

    pub fn set_transport_path(&self, kind: JamConnectionKind, now_ms: i64) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.set_transport_path(kind, now_ms))
    }

    pub fn set_ready_check_on_play(&self, enabled: bool) {
        let mut g = self.inner.lock().unwrap();
        g.set_ready_check_on_play(enabled);
    }

    pub fn start_ready_check(&self, now_ms: i64) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.start_ready_check(now_ms))
    }

    pub fn respond_ready_check(&self, ready: bool, now_ms: i64) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.respond_ready_check(ready, now_ms))
    }

    pub fn force_ready_check_start(&self, now_ms: i64) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.force_ready_check_start(now_ms))
    }

    pub fn on_network_disconnected(&self, now_ms: i64) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.on_network_disconnected(now_ms))
    }

    pub fn on_network_reconnected(
        &self,
        new_path: JamConnectionKind,
        now_ms: i64,
    ) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.on_network_reconnected(new_path, now_ms))
    }

    pub fn on_host_left(&self, now_ms: i64) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.on_host_left(now_ms))
    }

    pub fn send_chat(&self, text: String, now_ms: i64) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.send_chat(&text, now_ms))
    }

    pub fn send_reaction(&self, symbol: String, now_ms: i64) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.send_reaction(&symbol, now_ms))
    }

    pub fn replay_pinned_reaction(&self, reaction_id: i64, now_ms: i64) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.replay_pinned_reaction(reaction_id, now_ms))
    }

    pub fn add_queue_item(
        &self,
        item_id: String,
        title: String,
        duration_ms: i64,
        playback_mode: JamQueuePlaybackMode,
        now_ms: i64,
    ) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.add_queue_item(item_id, title, duration_ms, playback_mode, now_ms))
    }

    pub fn upvote_queue_item(&self, item_id: String, now_ms: i64) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.upvote_queue_item(&item_id, now_ms))
    }

    pub fn remove_queue_item(&self, item_id: String, now_ms: i64) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.remove_queue_item(&item_id, now_ms))
    }

    pub fn set_queue_item_mode(
        &self,
        item_id: String,
        playback_mode: JamQueuePlaybackMode,
        now_ms: i64,
    ) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.set_queue_item_mode(&item_id, playback_mode, now_ms))
    }

    pub fn set_queue_allow_members(&self, allowed: bool, now_ms: i64) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.set_queue_allow_members(allowed, now_ms))
    }

    pub fn send_draw_stroke(
        &self,
        stroke_id: String,
        color_idx: u8,
        points: Vec<DrawPoint>,
        now_ms: i64,
    ) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.send_draw_stroke(stroke_id, color_idx, points, now_ms))
    }

    pub fn clear_draw_strokes(&self, now_ms: i64) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.clear_draw_strokes(now_ms))
    }

    pub fn set_voice_speaking(&self, speaking: bool, now_ms: i64) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.set_voice_speaking(speaking, now_ms))
    }

    pub fn set_voice_open_mic(&self, open_mic: bool, now_ms: i64) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.set_voice_open_mic(open_mic, now_ms))
    }

    pub fn set_peer_voice_muted(
        &self,
        peer_id: String,
        muted: bool,
        now_ms: i64,
    ) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.set_peer_voice_muted(&peer_id, muted, now_ms))
    }

    pub fn advance_queue(
        &self,
        mode_override: Option<JamQueuePlaybackMode>,
        now_ms: i64,
    ) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.advance_queue(mode_override, now_ms))
    }

    pub fn record_bytes_out(&self, bytes: u64) {
        let mut g = self.inner.lock().unwrap();
        g.record_bytes_out(bytes);
    }

    pub fn snapshot(&self, now_ms: i64) -> FfiSessionSnapshot {
        let g = self.inner.lock().unwrap();
        convert_snapshot(g.snapshot(now_ms))
    }

    pub fn can_accept_participant(&self, participant_id: String) -> bool {
        self.inner
            .lock()
            .unwrap()
            .can_accept_participant(&participant_id)
    }

    #[allow(clippy::too_many_arguments)]
    pub fn upsert_participant(
        &self,
        id: String,
        display_name: String,
        avatar_color: i32,
        is_host: bool,
        file_matched: bool,
        can_control: bool,
        now_ms: i64,
    ) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        let (_, out) = g.upsert_participant(
            id,
            display_name,
            avatar_color,
            is_host,
            file_matched,
            can_control,
            now_ms,
        );
        convert_outputs(out)
    }

    pub fn remove_participant(&self, peer_id: String, now_ms: i64) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.remove_participant(&peer_id, now_ms))
    }

    pub fn can_peer_control(&self, peer_id: String) -> bool {
        self.inner.lock().unwrap().can_peer_control(&peer_id)
    }

    pub fn can_local_control(&self) -> bool {
        self.inner.lock().unwrap().can_local_control()
    }

    pub fn is_peer_authorized_for_video_change(&self, peer_id: String) -> bool {
        self.inner
            .lock()
            .unwrap()
            .is_peer_authorized_for_video_change(&peer_id)
    }

    pub fn is_local_authorized_for_video_change(&self) -> bool {
        self.inner
            .lock()
            .unwrap()
            .is_local_authorized_for_video_change()
    }

    pub fn set_peer_control(
        &self,
        peer_id: String,
        allowed: bool,
        now_ms: i64,
    ) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.set_peer_control(&peer_id, allowed, now_ms))
    }

    pub fn set_allow_viewer_video_change(&self, allowed: bool, now_ms: i64) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.set_allow_viewer_video_change(allowed, now_ms))
    }

    pub fn set_tight_sync(&self, tight: bool) {
        self.inner.lock().unwrap().set_tight_sync(tight);
    }

    pub fn reset_for_media_switch(&self, source_peer_id: String, now_ms: i64) -> Vec<FfiJamAction> {
        let mut g = self.inner.lock().unwrap();
        convert_outputs(g.reset_for_media_switch(source_peer_id, now_ms))
    }

    pub fn reset_follower_drift_for_switch(&self) {
        self.inner.lock().unwrap().reset_follower_drift_for_switch();
    }

    pub fn clock_sync_is_synced(&self) -> bool {
        self.inner.lock().unwrap().clock_sync.is_synced
    }

    pub fn clock_sync_offset_ms(&self) -> i64 {
        self.inner.lock().unwrap().clock_sync.offset_ms
    }

    pub fn clock_sync_best_rtt_ms(&self) -> i64 {
        self.inner.lock().unwrap().clock_sync.best_rtt_ms
    }

    pub fn clock_sync_local_to_host_ms(&self, local_now_ms: i64) -> i64 {
        self.inner
            .lock()
            .unwrap()
            .clock_sync
            .local_to_host_ms(local_now_ms)
    }

    pub fn clock_sync_host_to_local_ms(&self, host_ms: i64) -> i64 {
        self.inner
            .lock()
            .unwrap()
            .clock_sync
            .host_to_local_ms(host_ms)
    }

    pub fn clock_sync_reset_burst_keep_synced(&self) {
        self.inner
            .lock()
            .unwrap()
            .clock_sync
            .reset_burst_keep_synced();
    }

    pub fn clock_sync_reset(&self) {
        self.inner.lock().unwrap().clock_sync.reset();
    }
}

#[derive(Clone, Copy, Debug, uniffi::Record)]
pub struct FfiClockPing {
    pub due: bool,
    pub ping_id: i64,
    pub t0_ms: i64,
}

#[uniffi::export]
pub fn gx_clock_sync_new() -> std::sync::Arc<GxClockSync> {
    std::sync::Arc::new(GxClockSync {
        inner: Mutex::new(ClockSync::new()),
    })
}

#[derive(uniffi::Object)]
pub struct GxClockSync {
    inner: Mutex<ClockSync>,
}

#[uniffi::export]
impl GxClockSync {
    #[uniffi::constructor]
    pub fn new() -> Self {
        Self {
            inner: Mutex::new(ClockSync::new()),
        }
    }

    pub fn next_ping_if_due(&self, local_now_ms: i64) -> FfiClockPing {
        let mut g = self.inner.lock().unwrap();
        match g.next_ping_if_due(local_now_ms) {
            Some((ping_id, t0_ms)) => FfiClockPing {
                due: true,
                ping_id,
                t0_ms,
            },
            None => FfiClockPing {
                due: false,
                ping_id: 0,
                t0_ms: 0,
            },
        }
    }

    pub fn on_pong(
        &self,
        ping_id: i64,
        t0_ms: i64,
        host_recv_ms: i64,
        host_send_ms: i64,
        local_recv_ms: i64,
    ) -> i64 {
        let mut g = self.inner.lock().unwrap();
        g.on_pong(
            &crate::protocol::ClockPongPayload {
                ping_id,
                t0_ms,
                host_recv_ms,
                host_send_ms,
            },
            local_recv_ms,
        )
        .rtt_ms
    }

    pub fn offset_ms(&self) -> i64 {
        self.inner.lock().unwrap().offset_ms
    }

    pub fn best_rtt_ms(&self) -> i64 {
        self.inner.lock().unwrap().best_rtt_ms
    }

    pub fn is_synced(&self) -> bool {
        self.inner.lock().unwrap().is_synced
    }

    pub fn local_to_host_ms(&self, local_now_ms: i64) -> i64 {
        self.inner.lock().unwrap().local_to_host_ms(local_now_ms)
    }

    pub fn host_to_local_ms(&self, host_ms: i64) -> i64 {
        self.inner.lock().unwrap().host_to_local_ms(host_ms)
    }

    pub fn reset_burst_keep_synced(&self) {
        self.inner.lock().unwrap().reset_burst_keep_synced();
    }

    pub fn reset(&self) {
        self.inner.lock().unwrap().reset();
    }
}

impl Default for GxClockSync {
    fn default() -> Self {
        Self::new()
    }
}

#[derive(Clone, Copy, Debug, uniffi::Enum)]
pub enum FfiDriftDecisionKind {
    None,
    RateNudge,
    HardSeek,
}

#[derive(Clone, Copy, Debug, uniffi::Record)]
pub struct FfiDriftDecision {
    pub kind: FfiDriftDecisionKind,
    pub drift_ms: i64,
    pub target_rate: f32,
    pub target_position_ms: i64,
}

#[derive(uniffi::Object)]
pub struct GxDriftController {
    inner: Mutex<DriftController>,
}

#[uniffi::export]
impl GxDriftController {
    #[uniffi::constructor]
    pub fn new(tight_sync: bool) -> Self {
        Self {
            inner: Mutex::new(DriftController::new(tight_sync)),
        }
    }

    pub fn evaluate(
        &self,
        playing: bool,
        position_ms: i64,
        rate: f32,
        host_time_ms: i64,
        host_now_ms: i64,
        local_position_ms: i64,
    ) -> FfiDriftDecision {
        let st = crate::protocol::RoomStatePayload {
            playing,
            position_ms,
            rate,
            host_time_ms,
            scheduled_start_host_ms: None,
            control_mode: JamControlMode::EVERYONE,
            waiting_for_name: None,
            state_seq: 0,
            participants: Vec::new(),
            active_source_peer_id: String::new(),
            allow_viewer_video_change: false,
        };
        let mut g = self.inner.lock().unwrap();
        match g.evaluate(&st, host_now_ms, local_position_ms) {
            DriftCorrection::None {
                drift_ms,
                nominal_rate,
            } => FfiDriftDecision {
                kind: FfiDriftDecisionKind::None,
                drift_ms,
                target_rate: nominal_rate,
                target_position_ms: position_ms,
            },
            DriftCorrection::RateNudge {
                drift_ms,
                target_rate,
            } => FfiDriftDecision {
                kind: FfiDriftDecisionKind::RateNudge,
                drift_ms,
                target_rate,
                target_position_ms: position_ms,
            },
            DriftCorrection::HardSeek {
                drift_ms,
                target_position_ms,
                nominal_rate,
            } => FfiDriftDecision {
                kind: FfiDriftDecisionKind::HardSeek,
                drift_ms,
                target_rate: nominal_rate,
                target_position_ms,
            },
        }
    }

    pub fn reset(&self) {
        self.inner.lock().unwrap().reset();
    }

    pub fn set_tight_sync(&self, tight: bool) {
        self.inner.lock().unwrap().tight_sync = tight;
    }

    pub fn expected_position_ms(
        &self,
        playing: bool,
        position_ms: i64,
        rate: f32,
        host_time_ms: i64,
        host_now_ms: i64,
    ) -> i64 {
        let st = crate::protocol::RoomStatePayload {
            playing,
            position_ms,
            rate,
            host_time_ms,
            scheduled_start_host_ms: None,
            control_mode: JamControlMode::EVERYONE,
            waiting_for_name: None,
            state_seq: 0,
            participants: Vec::new(),
            active_source_peer_id: String::new(),
            allow_viewer_video_change: false,
        };
        DriftController::expected_position_ms(&st, host_now_ms)
    }
}

#[derive(uniffi::Object)]
pub struct GxRelayFallbackTracker {
    inner: Mutex<RelayFallbackTracker>,
}

#[uniffi::export]
impl GxRelayFallbackTracker {
    #[uniffi::constructor]
    pub fn new(timeout_ms: i64) -> Self {
        Self {
            inner: Mutex::new(RelayFallbackTracker::new(timeout_ms)),
        }
    }

    pub fn register_pending_peer(&self, peer_id: String, now_ms: i64, relay_only: bool) {
        self.inner
            .lock()
            .unwrap()
            .register_pending_peer(&peer_id, now_ms, relay_only);
    }

    pub fn mark_connected(&self, peer_id: String, kind: JamConnectionKind) {
        self.inner.lock().unwrap().mark_connected(&peer_id, kind);
    }

    pub fn poll_timeouts(&self, now_ms: i64) -> Vec<String> {
        self.inner.lock().unwrap().poll_timeouts(now_ms)
    }

    pub fn is_peer_relayed(&self, peer_id: String) -> bool {
        self.inner.lock().unwrap().is_peer_relayed(&peer_id)
    }

    pub fn overall_connection_kind(&self, relay_only_pref: bool) -> JamConnectionKind {
        self.inner
            .lock()
            .unwrap()
            .overall_connection_kind(relay_only_pref)
    }
}
