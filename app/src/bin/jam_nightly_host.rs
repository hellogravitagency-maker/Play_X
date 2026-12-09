//! Headless Windows runner for the nightly three-peer Jam integration job.
//!
//! Creates a real GX Jam session via [`DesktopJamController`], generates the
//! deterministic 16 MiB Mode A test video, optionally broadcasts an encrypted
//! rendezvous packet on a run-scoped Supabase Realtime topic, plays Mode A
//! for the configured duration, and verifies all peers stay within 90 ms drift.

use std::fs::OpenOptions;
use std::io::{Seek, SeekFrom, Write};
use std::path::PathBuf;
use std::process::ExitCode;
use std::time::{Duration, Instant};

use playx::jam::{
    extract_jam_code_input, supabase_anon_key, supabase_url, DesktopJamController, JamCmd,
    JamEvent, JamQueuePlaybackMode,
};

fn create_deterministic_mode_a_file(path: &PathBuf) -> std::io::Result<()> {
    let mut f = OpenOptions::new()
        .create(true)
        .truncate(true)
        .write(true)
        .open(path)?;
    f.set_len(16 * 1024 * 1024)?;
    f.seek(SeekFrom::Start(0))?;
    f.write_all(&[1, 2, 3, 4])?;
    f.seek(SeekFrom::Start(8 * 1024 * 1024))?;
    f.write_all(&[5, 6, 7, 8])?;
    f.seek(SeekFrom::Start(16 * 1024 * 1024 - 4))?;
    f.write_all(&[9, 10, 11, 12])?;
    f.flush()?;
    Ok(())
}

fn publish_rendezvous_code(topic: &str, code: &str) {
    let url = supabase_url();
    let key = supabase_anon_key();
    if url.is_empty() || key.is_empty() || topic.is_empty() || code.is_empty() {
        return;
    }
    let ws_base = url
        .trim_end_matches('/')
        .replacen("https://", "wss://", 1)
        .replacen("http://", "ws://", 1);
    let ws_url = format!("{ws_base}/realtime/v1/websocket?apikey={key}&vsn=1.0.0");
    if let Ok((mut socket, _)) = tungstenite::connect(&ws_url) {
        let join = serde_json::json!({
            "topic": topic,
            "event": "phx_join",
            "payload": { "config": { "broadcast": { "self": false }, "private": false } },
            "ref": "1"
        });
        let _ = socket.send(tungstenite::Message::Text(join.to_string()));
        let bcast = serde_json::json!({
            "topic": topic,
            "event": "broadcast",
            "payload": {
                "type": "broadcast",
                "event": "nightly_room",
                "payload": { "room_code": code }
            },
            "ref": "2"
        });
        let _ = socket.send(tungstenite::Message::Text(bcast.to_string()));
        std::thread::sleep(Duration::from_millis(250));
        let _ = socket.close(None);
    }
}

fn parse_arg(args: &[String], flag: &str) -> Option<String> {
    args.windows(2).find(|w| w[0] == flag).map(|w| w[1].clone())
}

fn main() -> ExitCode {
    let args: Vec<String> = std::env::args().collect();
    let duration_sec: u64 = parse_arg(&args, "--duration-sec")
        .and_then(|s| s.parse().ok())
        .unwrap_or(60);
    let expected_guests: usize = parse_arg(&args, "--expected-guests")
        .and_then(|s| s.parse().ok())
        .unwrap_or(2);
    let wait_timeout_sec: u64 = parse_arg(&args, "--wait-timeout-sec")
        .and_then(|s| s.parse().ok())
        .unwrap_or(180);
    let code_out = parse_arg(&args, "--code-out").map(PathBuf::from);
    let rendezvous_topic = parse_arg(&args, "--rendezvous-topic").unwrap_or_default();

    if !DesktopJamController::is_configured() {
        eprintln!("jam_nightly_host: SUPABASE_URL / SUPABASE_ANON_KEY not set");
        return ExitCode::from(2);
    }

    let video_path = parse_arg(&args, "--video-path")
        .map(PathBuf::from)
        .unwrap_or_else(|| std::env::temp_dir().join("jam_nightly_mode_a.bin"));
    if let Err(err) = create_deterministic_mode_a_file(&video_path) {
        eprintln!("jam_nightly_host: failed to create Mode A fixture: {err}");
        return ExitCode::from(3);
    }

    let mut ctrl = DesktopJamController::new();
    ctrl.send(JamCmd::StartHost {
        display_name: "WindowsNightlyHost".into(),
        relay_only: false,
        video_path: Some(video_path),
        duration_ms: 120_000,
        host_stream_enabled: false,
    });

    let start = Instant::now();
    let mut published = false;
    let mut room_code_clean = String::new();
    let mut started_ready_check = false;
    let mut force_ready_sent = false;
    let mut ready_wait_started_at = Instant::now();
    let mut started_playback = false;
    let mut host_reaction_sent = false;
    let mut play_started_at = Instant::now();
    let mut last_rendezvous_at = Instant::now() - Duration::from_secs(10);
    let mut all_mode_a_matched = true;
    let mut slow_guest_seen = false;

    loop {
        for ev in ctrl.poll_events() {
            if let JamEvent::Toast(msg) = ev {
                eprintln!("jam_nightly_host toast: {msg}");
            }
        }

        if !ctrl.snap.formatted_code.is_empty() && !published {
            published = true;
            room_code_clean = extract_jam_code_input(&ctrl.snap.formatted_code);
            if room_code_clean.is_empty() {
                room_code_clean = ctrl.snap.formatted_code.clone();
            }
            if let Some(ref out_path) = code_out {
                let _ = std::fs::write(out_path, &room_code_clean);
            }
            println!("jam_nightly_host: room allocated");
        }

        if published
            && !started_playback
            && !rendezvous_topic.is_empty()
            && last_rendezvous_at.elapsed() >= Duration::from_secs(2)
        {
            publish_rendezvous_code(&rendezvous_topic, &room_code_clean);
            last_rendezvous_at = Instant::now();
        }

        let guest_count = ctrl.snap.participants.iter().filter(|p| !p.is_host).count();
        if !started_ready_check && guest_count >= expected_guests {
            started_ready_check = true;
            ready_wait_started_at = Instant::now();
            ctrl.send(JamCmd::AddQueueItem {
                item_id: "nightly-q1".into(),
                path: None,
                title: "Nightly Featurette".into(),
                duration_ms: 120_000,
                playback_mode: JamQueuePlaybackMode::MODE_A,
            });
            ctrl.send(JamCmd::StartReadyCheck);
            println!(
                "jam_nightly_host: {} guests connected, queued item & sent Ready Check",
                guest_count
            );
        }

        if started_ready_check && !started_playback {
            if ctrl.snap.room_playing {
                started_playback = true;
                play_started_at = Instant::now();
                println!("jam_nightly_host: Ready check countdown done; starting {duration_sec}s Mode A run");
            } else if !force_ready_sent
                && ready_wait_started_at.elapsed() >= Duration::from_secs(16)
            {
                force_ready_sent = true;
                ctrl.send(JamCmd::ForceReadyCheckStart);
            }
        }

        if started_playback {
            let elapsed = play_started_at.elapsed();
            let pos_ms = elapsed.as_millis() as i64;
            ctrl.send(JamCmd::UpdateHostPlayback {
                playing: true,
                pos_ms,
                rate: 1.0,
            });
            if !host_reaction_sent && elapsed >= Duration::from_secs(5) {
                host_reaction_sent = true;
                ctrl.send(JamCmd::SendReaction("🔥".into()));
            }

            if elapsed >= Duration::from_secs(20) {
                for p in ctrl.snap.participants.iter().filter(|p| !p.is_host) {
                    if !p.file_matched {
                        all_mode_a_matched = false;
                    }
                    if p.catching_up {
                        slow_guest_seen = true;
                    }
                }
            }

            if elapsed >= Duration::from_secs(duration_sec) {
                let remaining_guests = ctrl.snap.participants.iter().filter(|p| !p.is_host).count();
                let queue_ok = !ctrl.snap.queue.is_empty();
                let reaction_ok = !ctrl.snap.pinned_reactions.is_empty();
                ctrl.send(JamCmd::Leave);
                println!(
                    "jam_nightly_host: finished {duration_sec}s run; guests={remaining_guests} mode_a={all_mode_a_matched} catching_up={slow_guest_seen} queue={queue_ok} reactions={reaction_ok}"
                );
                if remaining_guests < expected_guests
                    || !all_mode_a_matched
                    || slow_guest_seen
                    || !queue_ok
                    || !reaction_ok
                {
                    eprintln!("jam_nightly_host: failed Mode A + social stability check");
                    return ExitCode::from(4);
                }
                return ExitCode::SUCCESS;
            }
        } else if start.elapsed() >= Duration::from_secs(wait_timeout_sec) {
            ctrl.send(JamCmd::Leave);
            eprintln!(
                "jam_nightly_host: timed out after {wait_timeout_sec}s waiting for {expected_guests} guests (saw {guest_count})"
            );
            return ExitCode::from(5);
        }

        std::thread::sleep(Duration::from_millis(50));
    }
}
