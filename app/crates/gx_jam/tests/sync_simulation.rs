use std::cmp::Ordering;
use std::collections::BinaryHeap;
use std::net::{IpAddr, Ipv4Addr, SocketAddr};
use std::time::{Duration, Instant};

use gx_jam::protocol::{
    encode_cbor, FileFingerprintPayload, HelloPayload, JamControlMode, JamFrame, JamFrameType,
    HOST_LEFT_WAITING_MSG, PROTOCOL_VERSION_MAJOR, RECONNECTING_STATUS_MSG,
    VERSION_MISMATCH_MESSAGE,
};
use gx_jam::session::{
    JamOutput, JamSessionPhase, SansIoJamSession, SessionConfig, SESSION_RESUME_WINDOW_MS,
};
use gx_jam::transport::JamConnectionKind;
use gx_jam::webrtc_peer::{
    filter_ice_servers, is_relay_ice_candidate, sanitize_sdp_for_relay_only, Str0mPeer,
    TurnIceServerSpec, WebRtcAction,
};

struct SplitMix64(u64);

impl SplitMix64 {
    fn next_u64(&mut self) -> u64 {
        self.0 = self.0.wrapping_add(0x9e37_79b9_7f4a_7c15);
        let mut z = self.0;
        z = (z ^ (z >> 30)).wrapping_mul(0xbf58_476d_1ce4_e5b9);
        z = (z ^ (z >> 27)).wrapping_mul(0x94d0_49bb_1331_11eb);
        z ^ (z >> 31)
    }

    fn next_f64(&mut self) -> f64 {
        (self.next_u64() >> 11) as f64 / ((1u64 << 53) as f64)
    }

    fn next_range_i64(&mut self, lo: i64, hi_inclusive: i64) -> i64 {
        let span = (hi_inclusive - lo + 1) as u64;
        lo + (self.next_u64() % span) as i64
    }
}

#[derive(Clone)]
struct Packet {
    deliver_at_ms: i64,
    seq_order: u64,
    from: String,
    to: String,
    frame: JamFrame,
    from_aead_relay: bool,
}

impl PartialEq for Packet {
    fn eq(&self, other: &Self) -> bool {
        self.deliver_at_ms == other.deliver_at_ms && self.seq_order == other.seq_order
    }
}
impl Eq for Packet {}
impl PartialOrd for Packet {
    fn partial_cmp(&self, other: &Self) -> Option<Ordering> {
        Some(self.cmp(other))
    }
}
impl Ord for Packet {
    fn cmp(&self, other: &Self) -> Ordering {
        other
            .deliver_at_ms
            .cmp(&self.deliver_at_ms)
            .then_with(|| other.seq_order.cmp(&self.seq_order))
    }
}

struct FakeNetwork {
    rng: SplitMix64,
    base_latency_ms: i64,
    jitter_ms: i64,
    loss_rate: f64,
    min_latency_ms: i64,
    max_latency_ms: i64,
    order_counter: u64,
    queue: BinaryHeap<Packet>,
}

impl FakeNetwork {
    fn new(seed: u64, base_latency_ms: i64, jitter_ms: i64, loss_rate: f64) -> Self {
        Self {
            rng: SplitMix64(seed),
            base_latency_ms,
            jitter_ms,
            loss_rate,
            min_latency_ms: 5,
            max_latency_ms: 300,
            order_counter: 0,
            queue: BinaryHeap::new(),
        }
    }

    fn send(&mut self, now_ms: i64, from: &str, to: &str, frame: JamFrame, from_aead_relay: bool) {
        if self.rng.next_f64() < self.loss_rate {
            return;
        }
        let jitter = if self.jitter_ms > 0 {
            self.rng.next_range_i64(-self.jitter_ms, self.jitter_ms)
        } else {
            0
        };
        let delay = (self.base_latency_ms + jitter).clamp(self.min_latency_ms, self.max_latency_ms);
        self.order_counter += 1;
        self.queue.push(Packet {
            deliver_at_ms: now_ms + delay,
            seq_order: self.order_counter,
            from: from.to_string(),
            to: to.to_string(),
            frame,
            from_aead_relay,
        });
    }

    fn drain_ready(&mut self, now_ms: i64) -> Vec<Packet> {
        let mut ready = Vec::new();
        while let Some(top) = self.queue.peek() {
            if top.deliver_at_ms <= now_ms {
                ready.push(self.queue.pop().unwrap());
            } else {
                break;
            }
        }
        ready
    }
}

struct SimPlayback {
    pos_ms: i64,
    pos_accum_ms: f64,
    playing: bool,
    rate: f32,
    seek_times_ms: Vec<i64>,
    pause_times_ms: Vec<i64>,
    play_times_ms: Vec<i64>,
    ignore_future_seeks_after_first: bool,
    seen_seeks: usize,
}

impl SimPlayback {
    fn new(pos_ms: i64, playing: bool) -> Self {
        Self {
            pos_ms,
            pos_accum_ms: pos_ms as f64,
            playing,
            rate: 1.0,
            seek_times_ms: Vec::new(),
            pause_times_ms: Vec::new(),
            play_times_ms: Vec::new(),
            ignore_future_seeks_after_first: false,
            seen_seeks: 0,
        }
    }

    fn advance(&mut self, dt_ms: i64) {
        if self.playing {
            self.pos_accum_ms =
                (self.pos_accum_ms + (dt_ms as f64) * (self.rate as f64)).clamp(0.0, 3_600_000.0);
            self.pos_ms = self.pos_accum_ms.floor() as i64;
        }
    }

    fn apply_outputs(
        &mut self,
        owner: &str,
        peers: &[&str],
        outputs: Vec<JamOutput>,
        sim_now_ms: i64,
        net: &mut FakeNetwork,
    ) {
        for out in outputs {
            match out {
                JamOutput::SendFrameToPeer { peer_id, frame } => {
                    net.send(sim_now_ms, owner, &peer_id, frame, false);
                }
                JamOutput::BroadcastFrame { frame } => {
                    for &p in peers {
                        if p != owner {
                            net.send(sim_now_ms, owner, p, frame.clone(), false);
                        }
                    }
                }
                JamOutput::PlayerPlay => {
                    if !self.playing {
                        self.playing = true;
                        self.play_times_ms.push(sim_now_ms);
                    }
                }
                JamOutput::PlayerPause => {
                    if self.playing {
                        self.playing = false;
                        self.pause_times_ms.push(sim_now_ms);
                    }
                }
                JamOutput::PlayerSeek { position_ms } => {
                    self.seen_seeks += 1;
                    self.seek_times_ms.push(sim_now_ms);
                    if !self.ignore_future_seeks_after_first || self.seen_seeks == 1 {
                        self.pos_ms = position_ms.clamp(0, 3_600_000);
                        self.pos_accum_ms = self.pos_ms as f64;
                    }
                }
                JamOutput::PlayerSetSpeed { rate } => {
                    self.rate = rate;
                }
                _ => {}
            }
        }
    }
}

fn make_cfg(
    uid: &str,
    name: &str,
    host_uid: &str,
    is_host: bool,
    tight_sync: bool,
) -> SessionConfig {
    SessionConfig {
        is_host,
        local_uid: uid.into(),
        display_name: name.into(),
        avatar_color: 0,
        host_uid: host_uid.into(),
        tight_sync,
        pause_on_buffer: true,
        relay_only: false,
        initial_control_mode: JamControlMode::EVERYONE,
        manual_control_mode: false,
        allow_viewer_video_change: false,
        ready_check_on_play: false,
    }
}

fn handshake_two_peers(
    host: &mut SansIoJamSession,
    host_pb: &mut SimPlayback,
    guest: &mut SansIoJamSession,
    guest_pb: &mut SimPlayback,
    net: &mut FakeNetwork,
    base_time_ms: i64,
    guest_skew_ms: i64,
) {
    let h_hello = host.build_hello_frame(base_time_ms);
    let g_hello = guest.build_hello_frame(base_time_ms + guest_skew_ms);
    net.send(base_time_ms, "host", "guest", h_hello, false);
    net.send(base_time_ms, "guest", "host", g_hello, false);

    let fp = FileFingerprintPayload {
        sha256_hex: "aa".repeat(32),
        size_bytes: 1_000_000,
        duration_ms: 3_600_000,
    };
    let h_fp = host.set_local_video_fingerprint(fp.clone(), base_time_ms);
    host_pb.apply_outputs("host", &["guest"], h_fp, base_time_ms, net);
    let g_fp = guest.set_local_video_fingerprint(fp, base_time_ms + guest_skew_ms);
    guest_pb.apply_outputs("guest", &["host"], g_fp, base_time_ms, net);

    let mut h_init = host.initialize_host_from_playback(
        host_pb.pos_ms,
        host_pb.playing,
        host_pb.rate,
        base_time_ms,
    );
    let h_frame = host.build_hello_frame(base_time_ms);
    h_init.insert(0, JamOutput::BroadcastFrame { frame: h_frame });
    host_pb.apply_outputs("host", &["guest"], h_init, base_time_ms, net);
}

fn run_playback_sim(
    tight_sync: bool,
    seed: u64,
    base_latency_ms: i64,
    jitter_ms: i64,
    loss_rate: f64,
    initial_guest_offset_ms: i64,
) -> i64 {
    let base_ms = 1_000_000i64;
    let guest_skew = 47_500i64;
    let mut net = FakeNetwork::new(seed, base_latency_ms, jitter_ms, loss_rate);

    let mut host =
        SansIoJamSession::new(make_cfg("host", "Host", "host", true, tight_sync), base_ms);
    let mut guest = SansIoJamSession::new(
        make_cfg("guest", "Guest", "host", false, tight_sync),
        base_ms + guest_skew,
    );
    let mut host_pb = SimPlayback::new(30_000, true);
    let mut guest_pb = SimPlayback::new(30_000 + initial_guest_offset_ms, true);

    host.update_local_player(host_pb.pos_ms, host_pb.playing, host_pb.rate, true);
    guest.update_local_player(guest_pb.pos_ms, guest_pb.playing, guest_pb.rate, true);
    handshake_two_peers(
        &mut host,
        &mut host_pb,
        &mut guest,
        &mut guest_pb,
        &mut net,
        base_ms,
        guest_skew,
    );

    let step_ms = 10i64;
    let mut max_steady_drift = 0i64;

    for t in (0..=25_000i64).step_by(step_ms as usize) {
        let now_ms = base_ms + t;
        for pkt in net.drain_ready(now_ms) {
            if pkt.to == "host" {
                let outs = host
                    .on_remote_frame(&pkt.from, pkt.frame, pkt.from_aead_relay, 64, now_ms)
                    .unwrap();
                host_pb.apply_outputs("host", &["guest"], outs, now_ms, &mut net);
            } else {
                let outs = guest
                    .on_remote_frame(
                        &pkt.from,
                        pkt.frame,
                        pkt.from_aead_relay,
                        64,
                        now_ms + guest_skew,
                    )
                    .unwrap();
                guest_pb.apply_outputs("guest", &["host"], outs, now_ms, &mut net);
            }
        }

        host.update_local_player(host_pb.pos_ms, host_pb.playing, host_pb.rate, true);
        guest.update_local_player(guest_pb.pos_ms, guest_pb.playing, guest_pb.rate, true);

        let h_tick = host.on_tick(now_ms);
        host_pb.apply_outputs("host", &["guest"], h_tick, now_ms, &mut net);
        let g_tick = guest.on_tick(now_ms + guest_skew);
        guest_pb.apply_outputs("guest", &["host"], g_tick, now_ms, &mut net);

        host_pb.advance(step_ms);
        guest_pb.advance(step_ms);

        if t >= 20_000 {
            let drift = (guest_pb.pos_ms - host_pb.pos_ms).abs();
            max_steady_drift = max_steady_drift.max(drift);
        }
    }
    max_steady_drift
}

#[test]
fn steady_state_drift_within_90ms_normal_and_55ms_tight_sync_within_20s() {
    for seed in [101u64, 202, 303] {
        let normal = run_playback_sim(false, seed, 95, 50, 0.02, 650);
        assert!(
            normal < 90,
            "seed={seed} normal steady-state drift {normal}ms >= 90ms"
        );
        let tight = run_playback_sim(true, seed, 95, 50, 0.02, 650);
        assert!(
            tight < 55,
            "seed={seed} tight-sync steady-state drift {tight}ms >= 55ms"
        );
    }

    let high_lat_normal = run_playback_sim(false, 777, 240, 50, 0.02, 700);
    assert!(
        high_lat_normal < 90,
        "high latency normal drift {high_lat_normal}ms >= 90ms"
    );
    let high_lat_tight = run_playback_sim(true, 777, 240, 50, 0.02, 700);
    assert!(
        high_lat_tight < 55,
        "high latency tight drift {high_lat_tight}ms >= 55ms"
    );
}

#[test]
fn hard_seek_respects_2400ms_cooldown_under_persistent_drift() {
    let base_ms = 1_000_000i64;
    let mut net = FakeNetwork::new(404, 40, 20, 0.02);
    let mut host = SansIoJamSession::new(make_cfg("host", "Host", "host", true, false), base_ms);
    let mut guest =
        SansIoJamSession::new(make_cfg("guest", "Guest", "host", false, false), base_ms);

    let mut host_pb = SimPlayback::new(50_000, true);
    let mut guest_pb = SimPlayback::new(10_000, true);
    guest_pb.ignore_future_seeks_after_first = true;

    host.update_local_player(host_pb.pos_ms, true, 1.0, true);
    guest.update_local_player(guest_pb.pos_ms, true, 1.0, true);
    handshake_two_peers(
        &mut host,
        &mut host_pb,
        &mut guest,
        &mut guest_pb,
        &mut net,
        base_ms,
        0,
    );

    for t in (0..=12_000i64).step_by(50) {
        let now_ms = base_ms + t;
        for pkt in net.drain_ready(now_ms) {
            if pkt.to == "host" {
                let outs = host
                    .on_remote_frame(&pkt.from, pkt.frame, false, 64, now_ms)
                    .unwrap();
                host_pb.apply_outputs("host", &["guest"], outs, now_ms, &mut net);
            } else {
                let outs = guest
                    .on_remote_frame(&pkt.from, pkt.frame, false, 64, now_ms)
                    .unwrap();
                guest_pb.apply_outputs("guest", &["host"], outs, now_ms, &mut net);
            }
        }
        host.update_local_player(host_pb.pos_ms, host_pb.playing, host_pb.rate, true);
        guest_pb.pos_ms = 10_000; // Pin behind host so hard-seek keeps triggering on cooldown
        guest.update_local_player(guest_pb.pos_ms, guest_pb.playing, guest_pb.rate, true);

        let h_tick = host.on_tick(now_ms);
        host_pb.apply_outputs("host", &["guest"], h_tick, now_ms, &mut net);
        let g_tick = guest.on_tick(now_ms);
        guest_pb.apply_outputs("guest", &["host"], g_tick, now_ms, &mut net);
        host_pb.advance(50);
    }

    assert!(
        guest_pb.seek_times_ms.len() >= 3,
        "expected >= 3 hard seeks over 12s, got {:?}",
        guest_pb.seek_times_ms
    );
    for w in guest_pb.seek_times_ms.windows(2) {
        let dt = w[1] - w[0];
        assert!(
            dt >= 2_400,
            "hard seek interval {dt}ms violated 2400ms cooldown: {:?}",
            guest_pb.seek_times_ms
        );
    }
}

#[test]
fn pause_on_buffer_toggles_at_most_twice_in_10s_window() {
    let base_ms = 1_000_000i64;
    let mut net = FakeNetwork::new(909, 20, 5, 0.0);
    let mut host = SansIoJamSession::new(make_cfg("host", "Host", "host", true, false), base_ms);
    let mut guest =
        SansIoJamSession::new(make_cfg("guest", "Guest", "host", false, false), base_ms);

    let mut host_pb = SimPlayback::new(10_000, true);
    let mut guest_pb = SimPlayback::new(10_000, true);
    host.update_local_player(10_000, true, 1.0, true);
    guest.update_local_player(10_000, true, 1.0, true);
    handshake_two_peers(
        &mut host,
        &mut host_pb,
        &mut guest,
        &mut guest_pb,
        &mut net,
        base_ms,
        0,
    );

    let mut waiting_transitions: Vec<(i64, bool)> = Vec::new();
    let mut last_waiting = false;

    for t in (0..=29_200i64).step_by(50) {
        let now_ms = base_ms + t;
        if t <= 28_000 {
            let phase = t % 1_400;
            if phase == 100 {
                let outs = guest.on_local_buffering_changed(true, now_ms);
                guest_pb.apply_outputs("guest", &["host"], outs, now_ms, &mut net);
            } else if phase == 900 {
                let outs = guest.on_local_buffering_changed(false, now_ms);
                guest_pb.apply_outputs("guest", &["host"], outs, now_ms, &mut net);
            }
        } else if t == 28_500 {
            let outs = guest.on_local_buffering_changed(false, now_ms);
            guest_pb.apply_outputs("guest", &["host"], outs, now_ms, &mut net);
        }

        for pkt in net.drain_ready(now_ms) {
            if pkt.to == "host" {
                let outs = host
                    .on_remote_frame(&pkt.from, pkt.frame, false, 64, now_ms)
                    .unwrap();
                host_pb.apply_outputs("host", &["guest"], outs, now_ms, &mut net);
            } else {
                let outs = guest
                    .on_remote_frame(&pkt.from, pkt.frame, false, 64, now_ms)
                    .unwrap();
                guest_pb.apply_outputs("guest", &["host"], outs, now_ms, &mut net);
            }
        }

        host.update_local_player(host_pb.pos_ms, host_pb.playing, host_pb.rate, true);
        let h_tick = host.on_tick(now_ms);
        host_pb.apply_outputs("host", &["guest"], h_tick, now_ms, &mut net);
        let g_tick = guest.on_tick(now_ms);
        guest_pb.apply_outputs("guest", &["host"], g_tick, now_ms, &mut net);
        host_pb.advance(50);

        let waiting_now = host.snapshot(now_ms).waiting_for_name.is_some();
        if waiting_now != last_waiting {
            last_waiting = waiting_now;
            waiting_transitions.push((now_ms, waiting_now));
        }
    }

    assert!(
        !last_waiting,
        "host remained stranded waiting for buffer at end"
    );
    assert!(
        waiting_transitions.len() >= 2,
        "expected >= 1 buffer pause+resume transition, got {waiting_transitions:?}"
    );
    assert_eq!(waiting_transitions.len() % 2, 0);

    for (idx, (start_ms, _)) in waiting_transitions.iter().enumerate() {
        let win_end = start_ms + 10_000;
        let count = waiting_transitions[idx..]
            .iter()
            .take_while(|(ts, _)| *ts < win_end)
            .count();
        assert!(
            count <= 2,
            "pause-on-buffer toggled {count} times inside 10s window starting {start_ms}: {waiting_transitions:?}"
        );
    }
}

#[test]
fn mid_session_network_switch_resumes_within_5s_and_expires_after_60s() {
    let base_ms = 2_000_000i64;
    let mut guest =
        SansIoJamSession::new(make_cfg("guest", "Guest", "host", false, false), base_ms);
    guest.update_local_player(45_000, true, 1.0, true);
    let _ = guest.on_network_reconnected(JamConnectionKind::WebRtcP2p, base_ms);

    // Drop network at t+1s: stays in room with "Reconnecting..." status banner
    let disc_outs = guest.on_network_disconnected(base_ms + 1_000);
    assert!(disc_outs.iter().any(|o| matches!(
        o,
        JamOutput::SnapshotUpdated(s)
            if s.phase == JamSessionPhase::Reconnecting
                && s.status_banner.as_deref() == Some(RECONNECTING_STATUS_MSG)
    )));

    // Switch from WebRTC P2P to LAN Direct TCP within 2.5 s (< 5 s budget & < 60 s resume window)
    let rec_at = base_ms + 3_500;
    let rec_outs = guest.on_network_reconnected(JamConnectionKind::DirectTcp, rec_at);
    let snap = guest.snapshot(rec_at);
    assert_eq!(snap.phase, JamSessionPhase::InSession);
    assert_eq!(snap.diagnostics.path_type, JamConnectionKind::DirectTcp);
    assert_eq!(snap.status_banner, None);
    assert!(rec_outs.iter().any(|o| matches!(
        o,
        JamOutput::BroadcastFrame { frame } if frame.frame_type == JamFrameType::HELLO
    )));

    // Now test > 60 s disconnect: resume token expired cleanly
    let _ = guest.on_network_disconnected(rec_at + 1_000);
    let _ = guest.on_network_reconnected(
        JamConnectionKind::AeadRelay,
        rec_at + 1_000 + SESSION_RESUME_WINDOW_MS + 1,
    );
    let expired_snap = guest.snapshot(rec_at + 1_000 + SESSION_RESUME_WINDOW_MS + 1);
    assert_eq!(expired_snap.phase, JamSessionPhase::Error);
}

#[test]
fn host_leaving_hands_off_to_longest_mode_a_guest_and_pauses_mode_b() {
    let base_ms = 3_000_000i64;
    let mut host = SansIoJamSession::new(make_cfg("host", "Alice", "host", true, false), base_ms);
    let mut guest_a =
        SansIoJamSession::new(make_cfg("guest-a", "Bob", "host", false, false), base_ms);
    let mut guest_b =
        SansIoJamSession::new(make_cfg("guest-b", "Cara", "host", false, false), base_ms);

    let fp = FileFingerprintPayload {
        sha256_hex: "cc".repeat(32),
        size_bytes: 2_000_000,
        duration_ms: 1_200_000,
    };
    let _ = host.set_local_video_fingerprint(fp.clone(), base_ms);
    let _ = guest_a.set_local_video_fingerprint(fp, base_ms);
    // guest_b stays Mode B (no local file fingerprint)

    let mut net = FakeNetwork::new(7, 20, 0, 0.0);
    net.send(
        base_ms,
        "guest-a",
        "host",
        guest_a.build_hello_frame(base_ms),
        false,
    );
    net.send(
        base_ms + 50,
        "guest-b",
        "host",
        guest_b.build_hello_frame(base_ms + 50),
        false,
    );

    let h_init = host.initialize_host_from_playback(12_000, true, 1.0, base_ms);
    for o in h_init {
        if let JamOutput::BroadcastFrame { frame } = o {
            net.send(base_ms, "host", "guest-a", frame.clone(), false);
            net.send(base_ms, "host", "guest-b", frame, false);
        }
    }
    guest_a.update_local_player(12_000, true, 1.0, true);
    guest_b.update_local_player(12_000, true, 1.0, true);

    for t in (0..=600i64).step_by(20) {
        let now_ms = base_ms + t;
        for pkt in net.drain_ready(now_ms) {
            match pkt.to.as_str() {
                "host" => {
                    let outs = host
                        .on_remote_frame(&pkt.from, pkt.frame, false, 64, now_ms)
                        .unwrap();
                    for o in outs {
                        if let JamOutput::BroadcastFrame { frame } = o {
                            net.send(now_ms, "host", "guest-a", frame.clone(), false);
                            net.send(now_ms, "host", "guest-b", frame, false);
                        } else if let JamOutput::SendFrameToPeer { peer_id, frame } = o {
                            net.send(now_ms, "host", &peer_id, frame, false);
                        }
                    }
                }
                "guest-a" => {
                    let _ = guest_a.on_remote_frame(&pkt.from, pkt.frame, false, 64, now_ms);
                }
                _ => {
                    let _ = guest_b.on_remote_frame(&pkt.from, pkt.frame, false, 64, now_ms);
                }
            }
        }
        if t == 160 {
            let fp_a = FileFingerprintPayload {
                sha256_hex: "cc".repeat(32),
                size_bytes: 2_000_000,
                duration_ms: 1_200_000,
            };
            let _ = host.on_remote_frame(
                "guest-a",
                JamFrame {
                    v: 1,
                    seq: 99,
                    frame_type: JamFrameType::FILE_FP,
                    sent_at: now_ms,
                    payload: encode_cbor(&fp_a).unwrap(),
                },
                false,
                64,
                now_ms,
            );
            let h_state = host.force_resync(now_ms);
            for o in h_state {
                if let JamOutput::BroadcastFrame { frame } = o {
                    net.send(now_ms, "host", "guest-a", frame.clone(), false);
                    net.send(now_ms, "host", "guest-b", frame, false);
                }
            }
        }
    }

    // Host disconnects cleanly with BYE -> handoff must happen immediately (< 3 s)
    let handoff_ms = base_ms + 700;
    let bye = JamFrame {
        v: 1,
        seq: 500,
        frame_type: JamFrameType::BYE,
        sent_at: handoff_ms,
        payload: Vec::new(),
    };
    let a_outs = guest_a
        .on_remote_frame("host", bye.clone(), false, 16, handoff_ms)
        .unwrap();
    let b_outs = guest_b
        .on_remote_frame("host", bye, false, 16, handoff_ms)
        .unwrap();

    assert!(guest_a.snapshot(handoff_ms).is_host);
    assert_eq!(
        guest_a.snapshot(handoff_ms).phase,
        JamSessionPhase::InSession
    );
    assert!(a_outs.iter().any(|o| matches!(
        o,
        JamOutput::BecameHost { new_host_uid } if new_host_uid == "guest-a"
    )));

    assert_eq!(
        guest_b.snapshot(handoff_ms).phase,
        JamSessionPhase::WaitingForNewHost
    );
    assert!(b_outs.iter().any(|o| matches!(o, JamOutput::PlayerPause)));
    assert!(b_outs.iter().any(|o| matches!(
        o,
        JamOutput::WaitingForHost { message } if message == HOST_LEFT_WAITING_MSG
    )));
}

#[test]
fn slow_guest_three_stalls_in_two_minutes_stops_pausing_room() {
    let base_ms = 4_000_000i64;
    let mut net = FakeNetwork::new(55, 10, 0, 0.0);
    let mut host = SansIoJamSession::new(make_cfg("host", "Host", "host", true, false), base_ms);
    let mut slow =
        SansIoJamSession::new(make_cfg("slow", "SlowGuest", "host", false, false), base_ms);
    let mut host_pb = SimPlayback::new(20_000, true);
    let mut slow_pb = SimPlayback::new(20_000, true);
    host.update_local_player(20_000, true, 1.0, true);
    slow.update_local_player(20_000, true, 1.0, true);
    let h_hello = host.build_hello_frame(base_ms);
    let s_hello = slow.build_hello_frame(base_ms);
    net.send(base_ms, "host", "slow", h_hello, false);
    net.send(base_ms, "slow", "host", s_hello, false);
    let fp = FileFingerprintPayload {
        sha256_hex: "dd".repeat(32),
        size_bytes: 1_000_000,
        duration_ms: 3_600_000,
    };
    let _ = host.set_local_video_fingerprint(fp.clone(), base_ms);
    let s_fp = slow.set_local_video_fingerprint(fp, base_ms);
    slow_pb.apply_outputs("slow", &["host"], s_fp, base_ms, &mut net);
    let h_init = host.initialize_host_from_playback(20_000, true, 1.0, base_ms);
    host_pb.apply_outputs("host", &["slow"], h_init, base_ms, &mut net);

    // Drain initial handshake
    for pkt in net.drain_ready(base_ms + 100) {
        if pkt.to == "host" {
            let _ = host.on_remote_frame(&pkt.from, pkt.frame, false, 64, base_ms + 100);
        } else {
            let _ = slow.on_remote_frame(&pkt.from, pkt.frame, false, 64, base_ms + 100);
        }
    }

    let deliver_buffering =
        |host: &mut SansIoJamSession, slow: &mut SansIoJamSession, val: bool, ts: i64| {
            for o in slow.on_local_buffering_changed(val, ts) {
                if let JamOutput::SendFrameToPeer { frame, .. } = o {
                    let _ = host.on_remote_frame("slow", frame, false, 32, ts);
                }
            }
        };

    // Stall #1 (t=1s..3s): room pauses
    deliver_buffering(&mut host, &mut slow, true, base_ms + 1_000);
    let _ = host.on_tick(base_ms + 1_600);
    assert!(host.snapshot(base_ms + 1_600).waiting_for_name.is_some());
    deliver_buffering(&mut host, &mut slow, false, base_ms + 3_000);
    let _ = host.on_tick(base_ms + 3_100);
    assert!(host.snapshot(base_ms + 3_100).waiting_for_name.is_none());

    // Stall #2 (t=15s..17s): room pauses
    deliver_buffering(&mut host, &mut slow, true, base_ms + 15_000);
    let _ = host.on_tick(base_ms + 15_600);
    assert!(host.snapshot(base_ms + 15_600).waiting_for_name.is_some());
    deliver_buffering(&mut host, &mut slow, false, base_ms + 17_000);
    let _ = host.on_tick(base_ms + 17_100);

    // Stall #3 within 2 minutes (t=30s..32s): marked catching_up and room does NOT pause!
    deliver_buffering(&mut host, &mut slow, true, base_ms + 30_000);
    let _ = host.on_tick(base_ms + 31_000);
    let snap = host.snapshot(base_ms + 31_000);
    assert_eq!(snap.waiting_for_name, None);
    let slow_p = snap.participants.iter().find(|p| p.id == "slow").unwrap();
    assert!(
        slow_p.catching_up,
        "expected slow guest catching_up = true after 3rd stall"
    );
}

#[test]
fn protocol_major_version_mismatch_shows_update_prompt_while_legacy_hello_works() {
    let base_ms = 5_000_000i64;
    let mut host = SansIoJamSession::new(make_cfg("host", "Host", "host", true, false), base_ms);

    // v1.0.8 peer (no protocol_major field) connects cleanly
    let legacy_hello = HelloPayload {
        participant_id: "legacy".into(),
        display_name: "OldClient".into(),
        avatar_color: 1,
        ed_pub_hex: "11".repeat(32),
        x_pub_hex: "22".repeat(32),
        protocol_major: None,
        protocol_minor: None,
        resume_token_hex: None,
    };
    let legacy_outs = host
        .on_remote_frame(
            "legacy",
            JamFrame {
                v: 1,
                seq: 1,
                frame_type: JamFrameType::HELLO,
                sent_at: base_ms,
                payload: encode_cbor(&legacy_hello).unwrap(),
            },
            false,
            64,
            base_ms,
        )
        .unwrap();
    assert!(!legacy_outs
        .iter()
        .any(|o| matches!(o, JamOutput::VersionMismatch { .. })));

    // Future major version peer gets the explicit update message
    let incompatible_hello = HelloPayload {
        participant_id: "future".into(),
        display_name: "FutureClient".into(),
        avatar_color: 2,
        ed_pub_hex: "33".repeat(32),
        x_pub_hex: "44".repeat(32),
        protocol_major: Some(PROTOCOL_VERSION_MAJOR + 1),
        protocol_minor: Some(0),
        resume_token_hex: None,
    };
    let mismatch_outs = host
        .on_remote_frame(
            "future",
            JamFrame {
                v: 1,
                seq: 2,
                frame_type: JamFrameType::HELLO,
                sent_at: base_ms + 10,
                payload: encode_cbor(&incompatible_hello).unwrap(),
            },
            false,
            64,
            base_ms + 10,
        )
        .unwrap();
    assert!(mismatch_outs.iter().any(|o| matches!(
        o,
        JamOutput::VersionMismatch { message } if message == VERSION_MISMATCH_MESSAGE
    )));
}

#[test]
fn str0m_relay_only_enforces_no_host_or_srflx_candidates_and_loopback_datachannel_works() {
    let a_addr = SocketAddr::new(IpAddr::V4(Ipv4Addr::LOCALHOST), 50001);
    let b_addr = SocketAddr::new(IpAddr::V4(Ipv4Addr::LOCALHOST), 50002);
    let turn_base = SocketAddr::new(IpAddr::V4(Ipv4Addr::new(198, 51, 100, 1)), 3478);

    // Hide My IP = true: host & srflx MUST be blocked; TURN relay allowed.
    let now = Instant::now();
    let mut hidden_peer = Str0mPeer::new("hidden".into(), true, true, now);
    assert!(hidden_peer.add_local_host_candidate(a_addr).is_none());
    assert!(hidden_peer
        .add_local_srflx_candidate(a_addr, turn_base)
        .is_none());
    assert!(hidden_peer
        .add_local_relayed_candidate(turn_base, a_addr)
        .is_some());
    assert!(!hidden_peer
        .add_remote_candidate_sdp("candidate:1 1 UDP 2130706431 192.168.1.50 5555 typ host")
        .unwrap());
    assert!(!hidden_peer
        .add_remote_candidate_sdp(
            "candidate:2 1 UDP 1694498815 203.0.113.5 5555 typ srflx raddr 192.168.1.50 rport 5555"
        )
        .unwrap());
    assert!(is_relay_ice_candidate(
        "candidate:3 1 UDP 16777215 198.51.100.1 3478 typ relay raddr 0.0.0.0 rport 0"
    ));
    let raw_sdp = "v=0\r\na=candidate:1 1 UDP 2130706431 192.168.1.50 5555 typ host\r\na=candidate:3 1 UDP 16777215 198.51.100.1 3478 typ relay\r\n";
    let filtered_sdp = sanitize_sdp_for_relay_only(raw_sdp, true);
    assert!(!filtered_sdp.contains("typ host"));
    assert!(filtered_sdp.contains("typ relay"));
    let filtered_ice = filter_ice_servers(
        &[
            TurnIceServerSpec {
                urls: vec!["stun:stun.cloudflare.com:3478".to_string()],
                username: None,
                credential: None,
            },
            TurnIceServerSpec {
                urls: vec!["turns:turn.cloudflare.com:5349?transport=tcp".to_string()],
                username: Some("u".to_string()),
                credential: Some("p".to_string()),
            },
        ],
        true,
    );
    assert_eq!(filtered_ice.len(), 1);
    assert_eq!(
        filtered_ice[0].urls,
        vec!["turns:turn.cloudflare.com:5349?transport=tcp".to_string()]
    );

    // Full str0m sans-IO DataChannel handshake & payload exchange over synthetic UDP
    let mut offerer = Str0mPeer::new("peer-b".into(), true, false, now);
    let mut answerer = Str0mPeer::new("peer-a".into(), false, false, now);
    assert!(offerer.add_local_host_candidate(a_addr).is_some());
    assert!(answerer.add_local_host_candidate(b_addr).is_some());
    let (offer_msg, pending) = offerer.create_offer_pending().unwrap();
    let answer_msg = answerer.accept_offer(&offer_msg.sdp).unwrap();
    offerer.accept_answer(pending, &answer_msg.sdp).unwrap();

    // Also add remote host candidates explicitly so both ICE agents pair 127.0.0.1 sockets
    let cand_b = "candidate:2 1 UDP 2130706431 127.0.0.1 50002 typ host";
    let cand_a = "candidate:1 1 UDP 2130706431 127.0.0.1 50001 typ host";
    let _ = offerer.add_remote_candidate_sdp(cand_b);
    let _ = answerer.add_remote_candidate_sdp(cand_a);

    let mut t = now;
    let mut delivered_to_answerer: Vec<Vec<u8>> = Vec::new();
    let mut sent_payload = false;

    for _ in 0..80 {
        for peer_is_a in [true, false] {
            let actions = if peer_is_a {
                offerer.poll_actions(t)
            } else {
                answerer.poll_actions(t)
            };
            for act in actions {
                match act {
                    WebRtcAction::TransmitUdp {
                        destination,
                        contents,
                        ..
                    } => {
                        if peer_is_a && destination == b_addr {
                            answerer
                                .handle_receive(t, a_addr, b_addr, &contents)
                                .unwrap();
                        } else if !peer_is_a && destination == a_addr {
                            offerer
                                .handle_receive(t, b_addr, a_addr, &contents)
                                .unwrap();
                        }
                    }
                    WebRtcAction::ChannelData(bytes) if !peer_is_a => {
                        delivered_to_answerer.push(bytes);
                    }
                    _ => {}
                }
            }
        }
        if offerer.is_open() && !sent_payload {
            sent_payload = offerer.send_ctrl(b"gx-jam-str0m-ok").unwrap();
        }
        if !delivered_to_answerer.is_empty() {
            break;
        }
        t += Duration::from_millis(20);
        offerer.handle_timeout(t).unwrap();
        answerer.handle_timeout(t).unwrap();
    }

    assert_eq!(delivered_to_answerer, vec![b"gx-jam-str0m-ok".to_vec()]);
}

#[test]
fn ready_check_countdown_starts_all_clients_within_50ms_and_supports_15s_force_start() {
    let mut net = FakeNetwork::new(0xCAFE_6001, 25, 8, 0.0);
    let t_base = 50_000i64;
    let g1_skew = -3_200i64;
    let g2_skew = 4_800i64;
    let peers = ["host", "g1", "g2"];

    let mut host_cfg = make_cfg("host", "Host", "host", true, false);
    host_cfg.ready_check_on_play = true;
    let mut host = SansIoJamSession::new(host_cfg, t_base);
    let mut host_pb = SimPlayback::new(0, false);

    let mut g1 = SansIoJamSession::new(
        make_cfg("g1", "Guest1", "host", false, false),
        t_base + g1_skew,
    );
    let mut g1_pb = SimPlayback::new(0, false);

    let mut g2 = SansIoJamSession::new(
        make_cfg("g2", "Guest2", "host", false, false),
        t_base + g2_skew,
    );
    let mut g2_pb = SimPlayback::new(0, false);

    for (gid, guest) in [("g1", &mut g1), ("g2", &mut g2)] {
        let h_hello = host.build_hello_frame(t_base);
        let g_hello = guest.build_hello_frame(t_base);
        let _ = host.on_remote_frame(gid, g_hello, false, 64, t_base);
        let _ = guest.on_remote_frame("host", h_hello, false, 64, t_base);
    }

    let step_all = |t_h: i64,
                    host: &mut SansIoJamSession,
                    host_pb: &mut SimPlayback,
                    g1: &mut SansIoJamSession,
                    g1_pb: &mut SimPlayback,
                    g2: &mut SansIoJamSession,
                    g2_pb: &mut SimPlayback,
                    net: &mut FakeNetwork| {
        let dt = 20;
        host_pb.advance(dt);
        g1_pb.advance(dt);
        g2_pb.advance(dt);
        host.update_local_player(host_pb.pos_ms, host_pb.playing, host_pb.rate, true);
        g1.update_local_player(g1_pb.pos_ms, g1_pb.playing, g1_pb.rate, true);
        g2.update_local_player(g2_pb.pos_ms, g2_pb.playing, g2_pb.rate, true);

        let h_acts = host.on_tick(t_h);
        host_pb.apply_outputs("host", &peers, h_acts, t_h, net);
        let g1_acts = g1.on_tick(t_h + g1_skew);
        g1_pb.apply_outputs("g1", &peers, g1_acts, t_h, net);
        let g2_acts = g2.on_tick(t_h + g2_skew);
        g2_pb.apply_outputs("g2", &peers, g2_acts, t_h, net);

        for pkt in net.drain_ready(t_h) {
            match pkt.to.as_str() {
                "host" => {
                    let out = host
                        .on_remote_frame(&pkt.from, pkt.frame, pkt.from_aead_relay, 64, t_h)
                        .unwrap();
                    host_pb.apply_outputs("host", &peers, out, t_h, net);
                }
                "g1" => {
                    let out = g1
                        .on_remote_frame(
                            &pkt.from,
                            pkt.frame,
                            pkt.from_aead_relay,
                            64,
                            t_h + g1_skew,
                        )
                        .unwrap();
                    g1_pb.apply_outputs("g1", &peers, out, t_h, net);
                }
                "g2" => {
                    let out = g2
                        .on_remote_frame(
                            &pkt.from,
                            pkt.frame,
                            pkt.from_aead_relay,
                            64,
                            t_h + g2_skew,
                        )
                        .unwrap();
                    g2_pb.apply_outputs("g2", &peers, out, t_h, net);
                }
                _ => {}
            }
        }
    };

    let mut t_h = t_base;
    for _ in 0..75 {
        t_h += 20;
        step_all(
            t_h,
            &mut host,
            &mut host_pb,
            &mut g1,
            &mut g1_pb,
            &mut g2,
            &mut g2_pb,
            &mut net,
        );
    }
    assert!(g1.clock_sync.is_synced && g2.clock_sync.is_synced);

    // 1. Host taps Play -> triggers Ready Check ("Ready?")
    let play_out = host.on_local_play_request(t_h);
    host_pb.apply_outputs("host", &peers, play_out, t_h, &mut net);
    for _ in 0..10 {
        t_h += 20;
        step_all(
            t_h,
            &mut host,
            &mut host_pb,
            &mut g1,
            &mut g1_pb,
            &mut g2,
            &mut g2_pb,
            &mut net,
        );
    }
    assert!(host.snapshot(t_h).ready_check.is_some());
    assert!(g1.snapshot(t_h + g1_skew).ready_check.is_some());
    assert!(g2.snapshot(t_h + g2_skew).ready_check.is_some());
    assert!(host.force_ready_check_start(t_h).is_empty());

    // Advance 15.1 s; g1 clicks Ready, g2 stays unready -> host forces start
    let ack = g1.respond_ready_check(true, t_h + g1_skew);
    g1_pb.apply_outputs("g1", &peers, ack, t_h, &mut net);
    for _ in 0..755 {
        t_h += 20;
        step_all(
            t_h,
            &mut host,
            &mut host_pb,
            &mut g1,
            &mut g1_pb,
            &mut g2,
            &mut g2_pb,
            &mut net,
        );
    }
    assert!(host.snapshot(t_h).ready_check.unwrap().can_force_start);
    let force_out = host.force_ready_check_start(t_h);
    assert!(!force_out.is_empty());
    host_pb.apply_outputs("host", &peers, force_out, t_h, &mut net);

    let mut saw_countdown = false;
    for _ in 0..200 {
        t_h += 20;
        step_all(
            t_h,
            &mut host,
            &mut host_pb,
            &mut g1,
            &mut g1_pb,
            &mut g2,
            &mut g2_pb,
            &mut net,
        );
        if host.snapshot(t_h).countdown_sec.is_some()
            && g1.snapshot(t_h + g1_skew).countdown_sec.is_some()
        {
            saw_countdown = true;
        }
    }
    assert!(saw_countdown, "expected 3-2-1 synced countdown");
    let hs = *host_pb.play_times_ms.first().expect("host must start");
    let s1 = *g1_pb.play_times_ms.first().expect("g1 must start");
    let s2 = *g2_pb.play_times_ms.first().expect("g2 must start");
    assert!(
        (hs - s1).abs() <= 50 && (hs - s2).abs() <= 50 && (s1 - s2).abs() <= 50,
        "all clients must start within 50 ms: host={hs}, g1={s1}, g2={s2}"
    );
}

#[test]
fn per_person_subtitles_only_playback_state_is_shared() {
    let mut net = FakeNetwork::new(0x5B71_6002, 15, 2, 0.0);
    let t0 = 60_000i64;
    let peers = ["host", "g1"];
    let mut host = SansIoJamSession::new(make_cfg("host", "Host", "host", true, false), t0);
    let mut host_pb = SimPlayback::new(0, true);
    let mut g1 = SansIoJamSession::new(make_cfg("g1", "Guest", "host", false, false), t0);
    let mut g1_pb = SimPlayback::new(0, true);

    let h_hello = host.build_hello_frame(t0);
    let g_hello = g1.build_hello_frame(t0);
    let _ = host.on_remote_frame("g1", g_hello, false, 64, t0);
    let _ = g1.on_remote_frame("host", h_hello, false, 64, t0);

    // Host seeks & broadcasts playback STATE; frame payload contains no subtitle track state
    let seek_out = host.on_local_seek_request(42_000, t0 + 100);
    let state_frames: Vec<_> = seek_out
        .iter()
        .filter_map(|o| match o {
            JamOutput::BroadcastFrame { frame } if frame.frame_type == JamFrameType::STATE => {
                Some(frame.clone())
            }
            _ => None,
        })
        .collect();
    assert!(!state_frames.is_empty());
    host_pb.apply_outputs("host", &peers, seek_out, t0 + 100, &mut net);
    for pkt in net.drain_ready(t0 + 200) {
        if pkt.to == "g1" {
            let out = g1
                .on_remote_frame(&pkt.from, pkt.frame, pkt.from_aead_relay, 64, t0 + 200)
                .unwrap();
            assert!(!out
                .iter()
                .any(|o| matches!(o, JamOutput::SubtitleReceived { .. })));
            g1_pb.apply_outputs("g1", &peers, out, t0 + 200, &mut net);
        }
    }
    assert_eq!(g1_pb.pos_ms, 42_000);
}

#[test]
fn timestamped_reaction_pins_to_video_position_and_replays() {
    let mut net = FakeNetwork::new(0x5B71_6003, 20, 4, 0.0);
    let t0 = 70_000i64;
    let peers = ["host", "g1"];
    let mut host = SansIoJamSession::new(make_cfg("host", "Host", "host", true, false), t0);
    let mut g1 = SansIoJamSession::new(make_cfg("g1", "Guest", "host", false, false), t0);

    let h_hello = host.build_hello_frame(t0);
    let g_hello = g1.build_hello_frame(t0);
    let _ = host.on_remote_frame("g1", g_hello, false, 64, t0);
    let _ = g1.on_remote_frame("host", h_hello, false, 64, t0);

    host.update_local_player(84_250, true, 1.0, true);
    let send_out = host.send_reaction("👏", t0 + 100);
    let mut host_pb = SimPlayback::new(84_250, true);
    host_pb.apply_outputs("host", &peers, send_out, t0 + 100, &mut net);

    for pkt in net.drain_ready(t0 + 150) {
        if pkt.to == "g1" {
            let out = g1
                .on_remote_frame(&pkt.from, pkt.frame, pkt.from_aead_relay, 64, t0 + 150)
                .unwrap();
            assert!(out.iter().any(|o| matches!(
                o,
                JamOutput::ReactionReceived {
                    position_ms: Some(84_250),
                    ..
                }
            )));
        }
    }

    let g1_snap = g1.snapshot(t0 + 160);
    assert_eq!(g1_snap.pinned_reactions.len(), 1);
    let pin = &g1_snap.pinned_reactions[0];
    assert_eq!(pin.position_ms, 84_250);
    assert_eq!(pin.symbol, "👏");

    let replay_out = g1.replay_pinned_reaction(pin.id, t0 + 2_500);
    assert!(replay_out.iter().any(|o| matches!(
        o,
        JamOutput::ReactionReceived {
            position_ms: Some(84_250),
            ..
        }
    )));
}

#[test]
fn shared_queue_ranks_upvoted_item_first_and_starts_in_chosen_mode() {
    use gx_jam::protocol::JamQueuePlaybackMode;

    let mut net = FakeNetwork::new(0x5B71_6004, 15, 3, 0.0);
    let t0 = 80_000i64;
    let peers = ["host", "g1", "g2"];
    let mut host = SansIoJamSession::new(make_cfg("host", "Host", "host", true, false), t0);
    let mut g1 = SansIoJamSession::new(make_cfg("g1", "G1", "host", false, false), t0);
    let mut g2 = SansIoJamSession::new(make_cfg("g2", "G2", "host", false, false), t0);
    let mut host_pb = SimPlayback::new(0, true);
    let mut g1_pb = SimPlayback::new(0, true);
    let mut g2_pb = SimPlayback::new(0, true);

    let h_hello = host.build_hello_frame(t0);
    let g1_hello = g1.build_hello_frame(t0);
    let g2_hello = g2.build_hello_frame(t0);
    let _ = host.on_remote_frame("g1", g1_hello, false, 64, t0);
    let _ = host.on_remote_frame("g2", g2_hello, false, 64, t0);
    let _ = g1.on_remote_frame("host", h_hello.clone(), false, 64, t0);
    let _ = g2.on_remote_frame("host", h_hello, false, 64, t0);

    // g1 without permission cannot add items
    assert!(g1
        .add_queue_item(
            "q-denied".into(),
            "Denied.mkv".into(),
            60_000,
            JamQueuePlaybackMode::MODE_A,
            t0 + 50,
        )
        .is_empty());

    // Host adds two items; g1 & g2 upvote item #2 -> item #2 becomes Up next with 3 votes
    let o1 = host.add_queue_item(
        "q-1".into(),
        "First.mkv".into(),
        120_000,
        JamQueuePlaybackMode::MODE_A,
        t0 + 100,
    );
    host_pb.apply_outputs("host", &peers, o1, t0 + 100, &mut net);
    let o2 = host.add_queue_item(
        "q-2".into(),
        "Second.mkv".into(),
        180_000,
        JamQueuePlaybackMode::MODE_B,
        t0 + 110,
    );
    host_pb.apply_outputs("host", &peers, o2, t0 + 110, &mut net);

    for t in (t0 + 120..=t0 + 250).step_by(20) {
        for pkt in net.drain_ready(t) {
            match pkt.to.as_str() {
                "g1" => {
                    let out = g1
                        .on_remote_frame(&pkt.from, pkt.frame, pkt.from_aead_relay, 64, t)
                        .unwrap();
                    g1_pb.apply_outputs("g1", &peers, out, t, &mut net);
                }
                "g2" => {
                    let out = g2
                        .on_remote_frame(&pkt.from, pkt.frame, pkt.from_aead_relay, 64, t)
                        .unwrap();
                    g2_pb.apply_outputs("g2", &peers, out, t, &mut net);
                }
                _ => {}
            }
        }
    }

    let v1 = g1.upvote_queue_item("q-2", t0 + 260);
    g1_pb.apply_outputs("g1", &peers, v1, t0 + 260, &mut net);
    let v2 = g2.upvote_queue_item("q-2", t0 + 270);
    g2_pb.apply_outputs("g2", &peers, v2, t0 + 270, &mut net);
    for t in (t0 + 280..=t0 + 450).step_by(20) {
        for pkt in net.drain_ready(t) {
            match pkt.to.as_str() {
                "host" => {
                    let out = host
                        .on_remote_frame(&pkt.from, pkt.frame, pkt.from_aead_relay, 64, t)
                        .unwrap();
                    host_pb.apply_outputs("host", &peers, out, t, &mut net);
                }
                "g1" => {
                    let out = g1
                        .on_remote_frame(&pkt.from, pkt.frame, pkt.from_aead_relay, 64, t)
                        .unwrap();
                    g1_pb.apply_outputs("g1", &peers, out, t, &mut net);
                }
                "g2" => {
                    let out = g2
                        .on_remote_frame(&pkt.from, pkt.frame, pkt.from_aead_relay, 64, t)
                        .unwrap();
                    g2_pb.apply_outputs("g2", &peers, out, t, &mut net);
                }
                _ => {}
            }
        }
    }

    let g1_q = g1.snapshot(t0 + 460).queue;
    assert_eq!(g1_q.len(), 2);
    assert_eq!(g1_q[0].item_id, "q-2");
    assert_eq!(g1_q[0].voter_ids.len(), 3);

    let start_out = host.advance_queue(None, t0 + 500);
    assert!(start_out.iter().any(|o| matches!(
        o,
        JamOutput::QueueItemStarted { item }
            if item.item_id == "q-2" && item.playback_mode == JamQueuePlaybackMode::MODE_B
    )));
    assert_eq!(host.snapshot(t0 + 500).queue.len(), 1);
}

#[test]
fn scheduled_party_computes_10min_reminder_and_roundtrips_e2ee_frame() {
    use gx_jam::protocol::{
        decode_cbor, encode_cbor, scheduled_reminder_trigger_ms, JamFrame, JamFrameType,
        ScheduledPartyPayload, SCHEDULED_REMINDER_LEAD_MS,
    };

    let now_ms = 1_760_000_000_000i64;
    let start_ms = now_ms + 3_600_000;
    assert_eq!(
        scheduled_reminder_trigger_ms(start_ms, now_ms),
        Some(start_ms - SCHEDULED_REMINDER_LEAD_MS)
    );
    assert_eq!(
        scheduled_reminder_trigger_ms(now_ms + 60_000, now_ms),
        Some(now_ms)
    );
    assert_eq!(scheduled_reminder_trigger_ms(now_ms, now_ms), None);

    let payload = ScheduledPartyPayload {
        party_id: "party-sim".into(),
        host_uid: "host".into(),
        host_ed_pub_hex: "11".repeat(32),
        host_x_pub_hex: "22".repeat(32),
        host_name: "Alice".into(),
        video_title: "Dune".into(),
        scheduled_start_epoch_ms: start_ms,
        ts_ms: now_ms,
        nonce_hex: "77".repeat(16),
    };
    let bytes = encode_cbor(&JamFrame {
        v: 1,
        seq: 1,
        frame_type: JamFrameType::SCHEDULED_INVITE,
        sent_at: now_ms,
        payload: encode_cbor(&payload).unwrap(),
    })
    .unwrap();
    let frame: JamFrame = decode_cbor(&bytes).unwrap();
    let dec: ScheduledPartyPayload = decode_cbor(&frame.payload).unwrap();
    assert_eq!(dec, payload);
}

#[test]
fn presence_heartbeat_expires_after_stale_window_and_uses_60s_cadence() {
    use gx_jam::protocol::{
        decode_cbor, encode_cbor, is_friend_presence_online, JamFrame, JamFrameType,
        PresenceHeartbeatPayload, PRESENCE_HEARTBEAT_INTERVAL_MS, PRESENCE_STALE_AFTER_MS,
    };

    assert_eq!(PRESENCE_HEARTBEAT_INTERVAL_MS, 60_000);
    let now_ms = 1_760_000_000_000i64;
    let payload = PresenceHeartbeatPayload {
        sender_ed_pub_hex: "11".repeat(32),
        ts_ms: now_ms,
        nonce_hex: "88".repeat(16),
        online: true,
    };
    let bytes = encode_cbor(&JamFrame {
        v: 1,
        seq: 1,
        frame_type: JamFrameType::PRESENCE_HEARTBEAT,
        sent_at: now_ms,
        payload: encode_cbor(&payload).unwrap(),
    })
    .unwrap();
    let frame: JamFrame = decode_cbor(&bytes).unwrap();
    assert_eq!(frame.frame_type, JamFrameType::PRESENCE_HEARTBEAT);
    let dec: PresenceHeartbeatPayload = decode_cbor(&frame.payload).unwrap();
    assert_eq!(dec, payload);

    assert!(is_friend_presence_online(now_ms, now_ms + 60_000));
    assert!(is_friend_presence_online(
        now_ms,
        now_ms + PRESENCE_STALE_AFTER_MS
    ));
    assert!(!is_friend_presence_online(
        now_ms,
        now_ms + PRESENCE_STALE_AFTER_MS + 1
    ));
    assert!(!is_friend_presence_online(0, now_ms));
}

#[test]
fn draw_on_pause_syncs_host_strokes_and_clears_on_play() {
    use gx_jam::protocol::{DrawPoint, DRAW_STROKE_DP};

    let t0 = 80_000i64;
    let peers = ["host", "g1"];
    let mut net = FakeNetwork::new(0x5B71_6008, 15, 3, 0.0);

    let mut host = SansIoJamSession::new(make_cfg("host", "Host", "host", true, false), t0);
    let mut g1 = SansIoJamSession::new(make_cfg("g1", "Alice", "host", false, false), t0);
    let mut host_pb = SimPlayback::new(0, true);
    let mut g1_pb = SimPlayback::new(0, true);

    let h_hello = host.build_hello_frame(t0);
    let g1_hello = g1.build_hello_frame(t0);
    let _ = host.on_remote_frame("g1", g1_hello, false, 64, t0);
    let _ = g1.on_remote_frame("host", h_hello, false, 64, t0);

    host.update_local_player(5_000, false, 1.0, true);
    let out = host.send_draw_stroke(
        "s-1".into(),
        2,
        vec![
            DrawPoint { x: -0.2, y: 0.25 },
            DrawPoint { x: 1.5, y: 0.75 },
        ],
        t0 + 50,
    );
    host_pb.apply_outputs("host", &peers, out, t0 + 50, &mut net);
    for t in (t0 + 55..=t0 + 200).step_by(15) {
        for pkt in net.drain_ready(t) {
            if pkt.to == "g1" {
                let outs = g1
                    .on_remote_frame(&pkt.from, pkt.frame, pkt.from_aead_relay, 64, t)
                    .unwrap();
                g1_pb.apply_outputs("g1", &peers, outs, t, &mut net);
            }
        }
    }
    let g_strokes = g1.snapshot(t0 + 200).draw_strokes;
    assert_eq!(g_strokes.len(), 1);
    assert_eq!(g_strokes[0].color_idx, 2);
    assert_eq!(g_strokes[0].stroke_dp, DRAW_STROKE_DP);
    assert_eq!(g_strokes[0].points[0].x, 0.0);
    assert_eq!(g_strokes[0].points[1].x, 1.0);

    let play_out = host.on_local_play_request(t0 + 300);
    host_pb.apply_outputs("host", &peers, play_out, t0 + 300, &mut net);
    for t in (t0 + 305..=t0 + 700).step_by(15) {
        let _ = host.on_tick(t);
        for pkt in net.drain_ready(t) {
            match pkt.to.as_str() {
                "host" => {
                    let _ = host.on_remote_frame(&pkt.from, pkt.frame, pkt.from_aead_relay, 64, t);
                }
                "g1" => {
                    let outs = g1
                        .on_remote_frame(&pkt.from, pkt.frame, pkt.from_aead_relay, 64, t)
                        .unwrap();
                    g1_pb.apply_outputs("g1", &peers, outs, t, &mut net);
                }
                _ => {}
            }
        }
    }
    assert!(host.snapshot(t0 + 700).draw_strokes.is_empty());
    assert!(g1.snapshot(t0 + 700).draw_strokes.is_empty());
}

#[test]
fn voice_chat_push_to_talk_ducking_and_per_person_mute() {
    use gx_jam::protocol::VOICE_DUCK_FACTOR;

    let t0 = 90_000i64;
    let peers = ["host", "g1"];
    let mut net = FakeNetwork::new(0x5B71_6009, 12, 2, 0.0);

    let mut host = SansIoJamSession::new(make_cfg("host", "Host", "host", true, false), t0);
    let mut g1 = SansIoJamSession::new(make_cfg("g1", "Alice", "host", false, false), t0);
    let mut host_pb = SimPlayback::new(0, true);
    let mut g1_pb = SimPlayback::new(0, true);

    let h_hello = host.build_hello_frame(t0);
    let g1_hello = g1.build_hello_frame(t0);
    let _ = host.on_remote_frame("g1", g1_hello, false, 64, t0);
    let _ = g1.on_remote_frame("host", h_hello, false, 64, t0);

    // Push-to-talk is default and video starts unducked (1.0)
    assert!(!g1.snapshot(t0 + 10).voice_open_mic);
    assert_eq!(host.snapshot(t0 + 10).video_duck_factor, 1.0);

    // Guest holds Talk -> Speaking state relays to host and ducks video by 40% (0.60)
    let out = g1.set_voice_speaking(true, t0 + 50);
    g1_pb.apply_outputs("g1", &peers, out, t0 + 50, &mut net);
    for t in (t0 + 55..=t0 + 180).step_by(12) {
        for pkt in net.drain_ready(t) {
            if pkt.to == "host" {
                let outs = host
                    .on_remote_frame(&pkt.from, pkt.frame, pkt.from_aead_relay, 64, t)
                    .unwrap();
                host_pb.apply_outputs("host", &peers, outs, t, &mut net);
            }
        }
    }
    let h_snap = host.snapshot(t0 + 180);
    assert!(h_snap.speaking_peer_ids.contains(&"g1".to_string()));
    assert!((h_snap.video_duck_factor - VOICE_DUCK_FACTOR).abs() < 0.001);

    // Per-person Mute restores host video volume even while g1 keeps talking
    let _ = host.set_peer_voice_muted("g1", true, t0 + 200);
    let h_muted = host.snapshot(t0 + 200);
    assert!(h_muted.muted_voice_peer_ids.contains(&"g1".to_string()));
    assert!((h_muted.video_duck_factor - 1.0).abs() < 0.001);

    // Unmuting restores 40% ducking until g1 releases Talk
    let _ = host.set_peer_voice_muted("g1", false, t0 + 220);
    assert!((host.snapshot(t0 + 220).video_duck_factor - VOICE_DUCK_FACTOR).abs() < 0.001);
    let rel_out = g1.set_voice_speaking(false, t0 + 250);
    g1_pb.apply_outputs("g1", &peers, rel_out, t0 + 250, &mut net);
    for t in (t0 + 255..=t0 + 360).step_by(12) {
        for pkt in net.drain_ready(t) {
            if pkt.to == "host" {
                let _ = host
                    .on_remote_frame(&pkt.from, pkt.frame, pkt.from_aead_relay, 64, t)
                    .unwrap();
            }
        }
    }
    assert!((host.snapshot(t0 + 360).video_duck_factor - 1.0).abs() < 0.001);
}
