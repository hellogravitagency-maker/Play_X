use std::fs::File;
use std::io::{BufWriter, Write};
use std::path::PathBuf;
use std::time::{Duration, Instant};

use eframe::egui;
use playx::app::PlayerApp;
use playx::mechanics::EQ_PRESETS;
use playx::player::mpv::MpvEngine;
use playx::player::{AudioEffectsConfig, EngineEvent, OpenMediaRequest, PlayerEngine};

struct TempReelDir(PathBuf);

impl Drop for TempReelDir {
    fn drop(&mut self) {
        let _ = std::fs::remove_dir_all(&self.0);
    }
}

/// Synthesize a valid 8-second Y4M (160x90 @ 24 fps) + stereo 48 kHz WAV test reel
/// without relying on any external `ffmpeg.exe` tool.
fn write_synthetic_reel() -> (TempReelDir, PathBuf, PathBuf) {
    let dir = std::env::temp_dir().join(format!(
        "gx_mpv_engine_test_{}_{:?}",
        std::process::id(),
        std::thread::current().id()
    ));
    let _ = std::fs::create_dir_all(&dir);
    let y4m_path = dir.join("reel.y4m");
    let wav_path = dir.join("reel.wav");

    // 1. Write 8 seconds (192 frames @ 24 fps) YUV4MPEG2
    {
        let f = File::create(&y4m_path).expect("create y4m");
        let mut w = BufWriter::new(f);
        w.write_all(b"YUV4MPEG2 W160 H90 F24:1 Ip A1:1 C420jpeg\n")
            .unwrap();
        let luma_len = 160 * 90;
        let chroma_len = 80 * 45 * 2;
        let chroma = vec![128u8; chroma_len];
        for idx in 0..192 {
            w.write_all(b"FRAME\n").unwrap();
            let y_val = 20u8.saturating_add(((idx * 3) % 180) as u8);
            let luma = vec![y_val; luma_len];
            w.write_all(&luma).unwrap();
            w.write_all(&chroma).unwrap();
        }
        w.flush().unwrap();
    }

    // 2. Write 8 seconds stereo 48 kHz PCM WAV
    {
        let sample_rate = 48_000u32;
        let duration_s = 8u32;
        let num_samples = sample_rate * duration_s;
        let data_bytes = num_samples * 4;
        let f = File::create(&wav_path).expect("create wav");
        let mut w = BufWriter::new(f);
        w.write_all(b"RIFF").unwrap();
        w.write_all(&(36 + data_bytes).to_le_bytes()).unwrap();
        w.write_all(b"WAVEfmt ").unwrap();
        w.write_all(&16u32.to_le_bytes()).unwrap();
        w.write_all(&1u16.to_le_bytes()).unwrap(); // PCM
        w.write_all(&2u16.to_le_bytes()).unwrap(); // Stereo
        w.write_all(&sample_rate.to_le_bytes()).unwrap();
        w.write_all(&(sample_rate * 4).to_le_bytes()).unwrap();
        w.write_all(&4u16.to_le_bytes()).unwrap();
        w.write_all(&16u16.to_le_bytes()).unwrap();
        w.write_all(b"data").unwrap();
        w.write_all(&data_bytes.to_le_bytes()).unwrap();
        for n in 0..num_samples {
            let t = n as f32 / sample_rate as f32;
            let sample = ((t * 440.0 * std::f32::consts::TAU).sin() * 6000.0) as i16;
            let le = sample.to_le_bytes();
            w.write_all(&le).unwrap();
            w.write_all(&le).unwrap();
        }
        w.flush().unwrap();
    }

    (TempReelDir(dir), y4m_path, wav_path)
}

#[test]
fn demo_reel_seek_to_5s_is_within_50ms() {
    let ctx = egui::Context::default();
    let mut app = PlayerApp::new_for_test(&ctx);
    app.open_demo_player_for_test();
    app.seek_for_test(5.000);
    let pos = app.pos_for_test();
    assert!(
        (pos - 5.000).abs() <= 0.050,
        "built-in demo reel seek to 5.000 s landed at {pos:.4} s (> 50 ms error)"
    );
}

#[test]
fn mpv_engine_exact_seek_and_live_audio_filters() {
    let (_guard, y4m_path, wav_path) = write_synthetic_reel();
    let mut engine = MpvEngine::new_headless(true).expect("headless libmpv must initialize");

    engine
        .open(&OpenMediaRequest {
            source: y4m_path.to_string_lossy().into_owned(),
            start_pos: 0.0,
            start_paused: false,
            speed: 1.0,
            volume_percent: 100.0,
            muted: false,
            hwdec: false,
            ..Default::default()
        })
        .expect("open synthetic reel");

    assert!(
        engine.wait_until_loaded(Duration::from_secs(6)),
        "synthetic reel did not finish loading within 6 s"
    );
    engine
        .load_external_audio(&wav_path.to_string_lossy())
        .expect("attach external wav track");
    std::thread::sleep(Duration::from_millis(80));
    let _ = engine.poll_events();

    // Pause first to measure exact frame-accurate seek accuracy without advance drift.
    engine.pause().expect("pause before seek");
    let seek_started = Instant::now();
    engine.seek_exact(5.000).expect("exact seek to 5.000 s");
    let mut settled = false;
    while seek_started.elapsed() < Duration::from_secs(2) {
        let evs = engine.poll_events();
        if evs.iter().any(|e| matches!(e, EngineEvent::SeekCompleted))
            || (engine.live_position() - 5.000).abs() <= 0.050
        {
            settled = true;
            break;
        }
        std::thread::sleep(Duration::from_millis(5));
    }
    let seek_elapsed = seek_started.elapsed();
    assert!(settled, "mpv exact seek did not complete");
    let landed = engine.live_position();
    assert!(
        (landed - 5.000).abs() <= 0.050,
        "mpv exact seek to 5.000 s landed at {landed:.4} s (error > 50 ms)"
    );
    assert!(
        seek_elapsed < Duration::from_millis(200),
        "seek latency exceeded 200 ms budget: {seek_elapsed:?}"
    );

    // Resume playback at t = 1.0 s and apply all live audio filter effects without restarting.
    engine.seek_exact(1.0).expect("seek to 1.0 s");
    std::thread::sleep(Duration::from_millis(60));
    engine.play().expect("resume playback");
    std::thread::sleep(Duration::from_millis(80));

    let mut cfg = AudioEffectsConfig::default();
    let mut configs: Vec<AudioEffectsConfig> = Vec::new();
    for &(_name, bands) in EQ_PRESETS.iter().take(4) {
        cfg.eq_enabled = true;
        cfg.eq_bands = bands;
        configs.push(cfg.clone());
    }
    cfg.bass_boost = 8.0;
    cfg.dialogue_boost = true;
    cfg.spatial = true;
    configs.push(cfg.clone());

    for preset in 1..=6 {
        cfg.reverb_preset = preset;
        configs.push(cfg.clone());
    }
    cfg.night_mode = true;
    cfg.normalize = true;
    cfg.mono = true;
    configs.push(cfg.clone());
    cfg.mono = false;
    cfg.reverse_stereo = true;
    cfg.audio_delay_secs = 0.030;
    configs.push(cfg.clone());
    configs.push(AudioEffectsConfig::default());

    for (idx, next_cfg) in configs.iter().enumerate() {
        let wall_before = Instant::now();
        let pos_before = engine.live_position();
        engine
            .set_audio_filters(next_cfg)
            .expect("live audio filter update failed");
        engine
            .set_audio_delay(next_cfg.audio_delay_secs)
            .expect("live audio delay update failed");
        std::thread::sleep(Duration::from_millis(25));
        let pos_after = engine.live_position();
        let wall_elapsed_s = wall_before.elapsed().as_secs_f64();
        let media_advanced_s = (pos_after - pos_before).max(0.0);
        let discontinuity_s = (wall_elapsed_s - media_advanced_s).abs();
        assert!(
            discontinuity_s < 0.100,
            "unexpected playback discontinuity at filter step {idx}: wall={wall_elapsed_s:.3}s media={media_advanced_s:.3}s (gap={:.1}ms)",
            discontinuity_s * 1000.0
        );
    }

    assert!(
        !engine.is_idle(),
        "engine must still be playing after live filter chain swaps"
    );
    engine.stop();
}

#[test]
fn mpv_engine_exposes_loaded_metadata_and_buffer_state() {
    let (_guard, y4m_path, _wav_path) = write_synthetic_reel();
    let mut engine = MpvEngine::new_headless(true).expect("headless libmpv must initialize");
    assert!(!engine.is_loaded());
    assert!(!engine.is_buffering());

    engine
        .open(&OpenMediaRequest {
            source: y4m_path.to_string_lossy().into_owned(),
            start_pos: 0.0,
            start_paused: true,
            speed: 1.0,
            volume_percent: 100.0,
            muted: true,
            hwdec: false,
            ..Default::default()
        })
        .expect("open synthetic reel");
    assert!(
        engine.wait_until_loaded(Duration::from_secs(6)),
        "synthetic reel did not finish loading"
    );
    let _ = engine.poll_events();
    assert!(engine.is_loaded());
    assert!(!engine.is_buffering());
    let info = engine.loaded_media_info();
    assert!(info.width > 0 && info.height > 0);
    assert!(info.duration > 1.0);
    engine.stop();
}
