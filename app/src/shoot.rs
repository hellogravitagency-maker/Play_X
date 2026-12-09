//! Automated background launch-video shoot & raw RGBA->FFmpeg recorder (`--shoot <mp4>`).

use crate::app::{PlayerApp, SettingsPage, Sheet};
use crate::mechanics as m;
use crate::settings::{HomeViewTab, ThemeMode, VideoViewMode};
use eframe::egui::{self, pos2, vec2, Color32, ColorImage, Pos2, Stroke, ViewportCommand};
use serde::Serialize;
use std::io::Write;
use std::path::PathBuf;
use std::process::{Child, Command, Stdio};
use std::sync::mpsc::{self, SyncSender};
use std::thread::JoinHandle;
use std::time::{Duration, Instant};

#[derive(Serialize)]
struct BeatRecord {
    id: &'static str,
    title: &'static str,
    start: f64,
    end: f64,
}

#[derive(Serialize)]
struct ShootManifest {
    width: usize,
    height: usize,
    fps: u32,
    duration: f64,
    captured_shots: u64,
    beats: Vec<BeatRecord>,
}

struct EncoderThread {
    tx: Option<SyncSender<Vec<u8>>>,
    handle: Option<JoinHandle<()>>,
    w: usize,
    h: usize,
}

impl EncoderThread {
    fn start(ffmpeg_bin: PathBuf, out_mp4: PathBuf, w: usize, h: usize) -> Option<Self> {
        let mut cmd = Command::new(&ffmpeg_bin);
        cmd.args([
            "-y",
            "-v",
            "error",
            "-f",
            "rawvideo",
            "-pix_fmt",
            "rgba",
            "-s",
            &format!("{w}x{h}"),
            "-r",
            "60",
            "-i",
            "pipe:0",
            "-c:v",
            "libx264",
            "-preset",
            "fast",
            "-crf",
            "12",
            "-pix_fmt",
            "yuv420p",
        ])
        .arg(&out_mp4)
        .stdin(Stdio::piped())
        .stdout(Stdio::null())
        .stderr(Stdio::piped());
        #[cfg(windows)]
        {
            use std::os::windows::process::CommandExt;
            cmd.creation_flags(0x0800_0000);
        }
        let mut child: Child = cmd.spawn().ok()?;
        let mut stdin = child.stdin.take()?;
        let (tx, rx) = mpsc::sync_channel::<Vec<u8>>(16);
        let handle = std::thread::spawn(move || {
            while let Ok(buf) = rx.recv() {
                if stdin.write_all(&buf).is_err() {
                    break;
                }
            }
            drop(stdin);
            let _ = child.wait();
        });
        Some(Self {
            tx: Some(tx),
            handle: Some(handle),
            w,
            h,
        })
    }

    fn push(&self, rgba: &[u8]) {
        if let Some(tx) = &self.tx {
            let _ = tx.send(rgba.to_vec());
        }
    }

    fn finish(&mut self) {
        self.tx.take();
        if let Some(h) = self.handle.take() {
            let _ = h.join();
        }
    }
}

pub(crate) struct ShootController {
    pub(crate) out_mp4: PathBuf,
    ffmpeg_bin: PathBuf,
    encoder: Option<EncoderThread>,
    started_at: Option<Instant>,
    warmup_started: Instant,
    warmup_ready_at: Option<Instant>,
    frames_written: u64,
    captured_shots: u64,
    pending_shot: bool,
    last_shot_req: Instant,
    stage: u32,
    preview_warmed: u8,
    finished: bool,
}

impl ShootController {
    pub(crate) fn new(out_mp4: PathBuf, ffmpeg_bin: PathBuf) -> Self {
        Self {
            out_mp4,
            ffmpeg_bin,
            encoder: None,
            started_at: None,
            warmup_started: Instant::now(),
            warmup_ready_at: None,
            frames_written: 0,
            captured_shots: 0,
            pending_shot: false,
            last_shot_req: Instant::now(),
            stage: 0,
            preview_warmed: 0,
            finished: false,
        }
    }

    pub(crate) fn is_finished(&self) -> bool {
        self.finished
    }

    fn finish_and_close(&mut self, ctx: &egui::Context) {
        if self.finished {
            return;
        }
        self.finished = true;
        let w = self.encoder.as_ref().map_or(1920, |e| e.w);
        let h = self.encoder.as_ref().map_or(1080, |e| e.h);
        if let Some(enc) = &mut self.encoder {
            enc.finish();
        }
        let dur = self.frames_written as f64 / 60.0;
        let manifest = ShootManifest {
            width: w,
            height: h,
            fps: 60,
            duration: dur,
            captured_shots: self.captured_shots,
            beats: vec![
                BeatRecord {
                    id: "01_home_explore_dark",
                    title: "Home Explore (Dark Obsidian)",
                    start: 0.0,
                    end: 8.0,
                },
                BeatRecord {
                    id: "02_library_views_mosaic_details",
                    title: "Folders, Mosaic & 4K Details",
                    start: 8.0,
                    end: 17.5,
                },
                BeatRecord {
                    id: "03_white_aurora_and_settings",
                    title: "White Aurora Theme & Settings",
                    start: 17.5,
                    end: 26.5,
                },
                BeatRecord {
                    id: "04_4k_player_playback_hud",
                    title: "4K Playback & Frosted HUD",
                    start: 26.5,
                    end: 36.5,
                },
                BeatRecord {
                    id: "05_timeline_hover_scrub",
                    title: "Timeline Hover 4K Thumbnails",
                    start: 36.5,
                    end: 44.5,
                },
                BeatRecord {
                    id: "06_mx_gestures_speed_ab",
                    title: "Volume Boost, Speed & A-B Repeat",
                    start: 44.5,
                    end: 53.0,
                },
                BeatRecord {
                    id: "07_inspector_audio_eq_subs",
                    title: "5-Band EQ, Audio DSP & Subtitles",
                    start: 53.0,
                    end: 63.0,
                },
                BeatRecord {
                    id: "08_inspector_picture_media_4k",
                    title: "Picture Tuning & 4K Properties",
                    start: 63.0,
                    end: 70.0,
                },
                BeatRecord {
                    id: "09_player_sidebar_switch_lock",
                    title: "Playlist Sidebar & Controls Lock",
                    start: 70.0,
                    end: dur,
                },
            ],
        };
        let beats_path = self.out_mp4.with_extension("beats.json");
        if let Ok(json) = serde_json::to_vec_pretty(&manifest) {
            let _ = std::fs::write(beats_path, json);
        }
        ctx.send_viewport_cmd(ViewportCommand::Close);
    }
}

fn ease_in_out(t: f64) -> f32 {
    let x = t.clamp(0.0, 1.0) as f32;
    if x < 0.5 {
        4.0 * x * x * x
    } else {
        1.0 - (-2.0 * x + 2.0).powi(3) / 2.0
    }
}

fn lerp_pos(a: Pos2, b: Pos2, t: f64) -> Pos2 {
    let k = ease_in_out(t);
    pos2(a.x + (b.x - a.x) * k, a.y + (b.y - a.y) * k)
}

fn keyframe_cursor(t: f64, points: &[(f64, Pos2)]) -> Pos2 {
    if points.is_empty() {
        return pos2(768.0, 432.0);
    }
    if t <= points[0].0 {
        return points[0].1;
    }
    for w in points.windows(2) {
        let (t0, p0) = w[0];
        let (t1, p1) = w[1];
        if t <= t1 {
            let span = (t1 - t0).max(0.001);
            return lerp_pos(p0, p1, (t - t0) / span);
        }
    }
    points[points.len() - 1].1
}

impl PlayerApp {
    pub(crate) fn step_shoot(&mut self, ctx: &egui::Context) {
        let Some(mut sc) = self.shoot.take() else {
            return;
        };
        if sc.is_finished() {
            self.shoot = Some(sc);
            return;
        }

        // Capture any delivered screenshot event into the video encoder pipe.
        let shots: Vec<std::sync::Arc<ColorImage>> = ctx.input(|i| {
            i.raw
                .events
                .iter()
                .filter_map(|e| match e {
                    egui::Event::Screenshot { image, .. } => Some(image.clone()),
                    _ => None,
                })
                .collect()
        });

        if !shots.is_empty() {
            sc.pending_shot = false;
        }

        if let (Some(start), Some(img)) = (sc.started_at, shots.last()) {
            let w = img.size[0] & !1;
            let h = img.size[1] & !1;
            if w > 0 && h > 0 {
                if sc.encoder.is_none() {
                    if let Some(parent) = sc.out_mp4.parent() {
                        let _ = std::fs::create_dir_all(parent);
                    }
                    sc.encoder =
                        EncoderThread::start(sc.ffmpeg_bin.clone(), sc.out_mp4.clone(), w, h);
                }
                if let Some(enc) = &sc.encoder {
                    let raw = img.as_raw();
                    let row_stride = img.size[0] * 4;
                    let target_row_bytes = w * 4;
                    let rgba: Vec<u8> = if img.size[0] == w && img.size[1] == h {
                        raw.to_vec()
                    } else {
                        let mut buf = Vec::with_capacity(w * h * 4);
                        for row in 0..h {
                            let off = row * row_stride;
                            buf.extend_from_slice(&raw[off..off + target_row_bytes]);
                        }
                        buf
                    };
                    sc.captured_shots += 1;
                    let elapsed = start.elapsed().as_secs_f64();
                    let target = (elapsed * 60.0).round() as u64;
                    if target > sc.frames_written {
                        let copies = (target - sc.frames_written).clamp(1, 6);
                        for _ in 0..copies {
                            enc.push(&rgba);
                            sc.frames_written += 1;
                        }
                    }
                }
            }
        }

        // Warmup until library scan + all 3 thumbnails & media probes are loaded.
        if sc.started_at.is_none() {
            for idx in 0..self.items.len() {
                self.request_item_meta(idx);
            }
            let ready = self.scan_rx.is_none()
                && !self.items.is_empty()
                && self
                    .items
                    .iter()
                    .all(|it| it.info.is_some() && it.thumb.is_some());
            if ready && sc.warmup_ready_at.is_none() {
                sc.warmup_ready_at = Some(Instant::now());
                if let Some(fav) = self.items.last() {
                    self.s.favorites.insert(fav.key.clone());
                }
                self.s.theme_mode = ThemeMode::Dark;
                self.s.home_view = HomeViewTab::Explorer;
                self.s.set_view_mode(VideoViewMode::Grid);
                self.explorer_dir = None;
                self.folder_filter = None;
            }
            let settled = sc
                .warmup_ready_at
                .is_some_and(|w| w.elapsed() >= Duration::from_millis(600))
                || sc.warmup_started.elapsed() >= Duration::from_secs(10);
            if settled {
                sc.started_at = Some(Instant::now());
            } else {
                self.shoot = Some(sc);
                ctx.request_repaint();
                return;
            }
        }

        let t = sc.started_at.map_or(0.0, |s| s.elapsed().as_secs_f64());

        // Cursor path across the 78s launch walkthrough (logical 1536x864 space)
        let cursor = if t < 36.5 || t >= 44.5 {
            Some(keyframe_cursor(
                t,
                &[
                    (0.0, pos2(430.0, 320.0)),
                    (2.2, pos2(680.0, 355.0)),
                    (4.0, pos2(430.0, 565.0)),
                    (5.6, pos2(700.0, 565.0)),
                    (7.0, pos2(960.0, 565.0)),
                    (7.8, pos2(400.0, 745.0)),
                    (8.4, pos2(105.0, 192.0)), // Folders nav
                    (10.6, pos2(420.0, 290.0)),
                    (11.3, pos2(105.0, 224.0)), // Videos nav
                    (13.2, pos2(540.0, 420.0)),
                    (15.4, pos2(780.0, 330.0)),
                    (17.7, pos2(218.0, 86.0)),  // Sun theme toggle
                    (19.3, pos2(105.0, 290.0)), // Settings nav
                    (21.2, pos2(580.0, 380.0)),
                    (23.0, pos2(580.0, 490.0)),
                    (24.7, pos2(580.0, 560.0)),
                    (26.2, pos2(480.0, 385.0)), // Play Now
                    (29.8, pos2(768.0, 432.0)),
                    (33.2, pos2(768.0, 790.0)),
                    (44.5, pos2(1080.0, 520.0)),
                    (48.3, pos2(1040.0, 804.0)), // Speed chip
                    (51.0, pos2(960.0, 795.0)),
                    (53.2, pos2(1260.0, 260.0)), // Inspector Play
                    (55.2, pos2(1290.0, 140.0)), // Audio tab
                    (57.2, pos2(1340.0, 420.0)), // EQ preset
                    (59.2, pos2(1340.0, 140.0)), // Subs tab
                    (61.5, pos2(1360.0, 430.0)),
                    (63.2, pos2(1395.0, 140.0)), // More tab
                    (66.5, pos2(1360.0, 620.0)),
                    (70.2, pos2(92.0, 64.0)),   // Sidebar toggle
                    (72.0, pos2(140.0, 310.0)), // 2nd 4K video
                    (74.8, pos2(510.0, 804.0)), // Lock
                    (76.5, pos2(56.0, 432.0)),  // Unlock
                    (78.0, pos2(768.0, 432.0)),
                ],
            ))
        } else {
            None
        };
        self.shoot_cursor = cursor;

        // Helper to trigger stage transitions cleanly once per beat
        let mut advance = |target: u32| -> bool {
            if sc.stage < target {
                sc.stage = target;
                true
            } else {
                false
            }
        };

        if t >= 8.2 && advance(1) {
            self.switch_home_view(HomeViewTab::Folders);
        }
        if t >= 11.2 && advance(2) {
            self.switch_home_view(HomeViewTab::AllVideos);
            self.s.set_view_mode(VideoViewMode::Grid);
        }
        if t >= 13.0 && advance(3) {
            self.s.set_view_mode(VideoViewMode::Flex);
        }
        if t >= 15.2 && advance(4) {
            self.s.set_view_mode(VideoViewMode::Details);
        }
        if t >= 17.8 && advance(5) {
            self.s.theme_mode = ThemeMode::White;
        }
        if t >= 19.4 && advance(6) {
            self.switch_home_view(HomeViewTab::Settings);
            self.settings_page = SettingsPage::Overview;
        }
        if t >= 21.2 && advance(7) {
            self.settings_page = SettingsPage::AudioSubs;
        }
        if t >= 22.9 && advance(8) {
            self.settings_page = SettingsPage::Gestures;
        }
        if t >= 24.5 && advance(9) {
            self.settings_page = SettingsPage::Storage;
        }
        if t >= 25.9 && advance(10) {
            self.s.theme_mode = ThemeMode::Dark;
            self.switch_home_view(HomeViewTab::Explorer);
        }
        if t >= 26.5 && advance(11) {
            // Open Avengers Doomsday 2 (4K)
            if let Some((key, name)) = self
                .items
                .iter()
                .find(|i| i.name.contains("2"))
                .or_else(|| self.items.first())
                .map(|i| (i.key.clone(), i.name.clone()))
            {
                self.open_media(key.clone(), name);
                self.seek(8.0);
                if let Some(tx) = &self.preview_tx {
                    let _ = tx.send((key, 10));
                    sc.preview_warmed = 1;
                }
            }
        }
        if t >= 28.5 && sc.preview_warmed < 2 {
            sc.preview_warmed = 2;
            if let (Some(tx), Some(cur)) = (&self.preview_tx, &self.current) {
                let _ = tx.send((cur.source.clone(), 22));
            }
        }
        if t >= 30.0 && advance(12) {
            self.hud_visible = false;
            if sc.preview_warmed < 3 {
                sc.preview_warmed = 3;
                if let (Some(tx), Some(cur)) = (&self.preview_tx, &self.current) {
                    let _ = tx.send((cur.source.clone(), 36));
                }
            }
        }
        if t >= 31.8 && sc.preview_warmed < 4 {
            sc.preview_warmed = 4;
            if let (Some(tx), Some(cur)) = (&self.preview_tx, &self.current) {
                let _ = tx.send((cur.source.clone(), 46));
            }
        }
        if t >= 33.0 && advance(13) {
            self.wake();
        }
        // Clip 5: Smooth timeline hover thumbnail preview sweep (36.5s -> 43.0s)
        if (36.5..43.0).contains(&t) {
            self.wake();
            let dur = self.duration().max(120.0);
            let stops = [20.0, 44.0, 72.0, 92.0];
            let local = t - 36.5;
            let seg = ((local / 1.625) as usize).min(stops.len() - 1);
            let frac = (local - seg as f64 * 1.625) / 1.625;
            let ht = if seg + 1 < stops.len() && frac > 0.65 {
                let k = ease_in_out((frac - 0.65) / 0.35) as f64;
                stops[seg] + (stops[seg + 1] - stops[seg]) * k
            } else {
                stops[seg]
            };
            self.shoot_hover_t = Some(ht.min(dur - 1.0));
            if let Some(sr) = self.shoot_scrubber_rect {
                let x = sr.left() + sr.width() * (ht / dur).clamp(0.0, 1.0) as f32;
                self.shoot_cursor = Some(pos2(x, sr.center().y));
            }
        } else {
            self.shoot_hover_t = None;
        }
        if t >= 43.0 && advance(14) {
            self.seek(74.0);
            self.wake();
        }
        // Clip 6: MX gestures OSD, Speed picker, A-B Repeat
        if t >= 44.6 && advance(15) {
            self.set_volume(145.0);
            self.wake();
        }
        if t >= 46.5 && advance(16) {
            self.set_volume(100.0);
            self.set_brightness(13.0);
        }
        if t >= 47.8 && advance(17) {
            self.set_brightness(m::BRIGHTNESS_STEPS as f32);
            self.osd = None;
            self.volume_hud_at = None;
            self.brightness_hud_at = None;
            self.show_speed_picker = true;
            self.wake();
        }
        if t >= 48.8 && advance(18) {
            self.set_speed(1.5, false);
        }
        if t >= 49.8 && advance(19) {
            self.set_speed(2.0, false);
        }
        if t >= 50.8 && advance(20) {
            self.set_speed(1.0, false);
            self.show_speed_picker = false;
            self.ab = (Some(72.0), Some(84.0));
        }
        if t >= 52.7 && advance(21) {
            self.ab = (None, None);
        }
        // Clip 7: Inspector Play, Audio EQ, Subtitles
        if t >= 53.0 && advance(22) {
            self.sheet = Some(Sheet::Play);
            self.wake();
        }
        if t >= 55.0 && advance(23) {
            self.sheet = Some(Sheet::Audio);
            self.s.eq_enabled = true;
            self.s.eq_preset = "Rock".into();
            if let Some((_, gains)) = m::EQ_PRESETS.iter().find(|(n, _)| *n == "Rock") {
                self.s.eq_gains = *gains;
            }
            self.s.bass_boost = 0.45;
            self.s.spatial_audio = true;
        }
        if t >= 59.0 && advance(24) {
            self.sheet = Some(Sheet::Subtitles);
        }
        if t >= 61.0 && advance(25) {
            self.s.sub_color = [229, 229, 234];
            self.s.sub_background = true;
        }
        // Clip 8: Inspector More -> Night filter & Media Properties 4K
        if t >= 63.0 && advance(26) {
            self.sheet = Some(Sheet::More);
            self.s.night_filter_enabled = true;
            self.shoot_inspector_scroll_bottom = false;
        }
        if t >= 65.0 && advance(27) {
            self.s.night_filter_enabled = false;
            self.shoot_inspector_scroll_bottom = true;
        }
        // Clip 9: Player Sidebar, switch to 2nd 4K video, Lock Controls
        if t >= 70.0 && advance(28) {
            self.shoot_inspector_scroll_bottom = false;
            self.sheet = None;
            self.s.show_library = true;
            self.folders_tab = false;
        }
        if t >= 72.0 && advance(29) {
            if let Some((key, name)) = self
                .items
                .iter()
                .find(|i| i.name.contains("(1)"))
                .or_else(|| self.items.get(1))
                .map(|i| (i.key.clone(), i.name.clone()))
            {
                self.open_media(key, name);
                self.seek(22.0);
            }
        }
        if t >= 73.8 && advance(30) {
            self.s.show_library = false;
        }
        if t >= 74.8 && advance(31) {
            self.locked = true;
            self.wake();
        }
        if t >= 76.5 && advance(32) {
            self.locked = false;
            self.wake();
        }

        if t >= 78.2 {
            sc.finish_and_close(ctx);
            self.shoot = Some(sc);
            return;
        }

        // Paint sleek vector pointer cursor on top layer before screenshot readback
        if let Some(pos) = self.shoot_cursor {
            let p = ctx.layer_painter(egui::LayerId::new(
                egui::Order::Tooltip,
                egui::Id::new("shoot-cursor"),
            ));
            let tip = pos;
            let pts = vec![
                tip,
                tip + vec2(0.0, 17.5),
                tip + vec2(4.4, 13.4),
                tip + vec2(8.0, 20.5),
                tip + vec2(10.6, 19.2),
                tip + vec2(7.0, 12.2),
                tip + vec2(12.6, 12.0),
            ];
            let shadow: Vec<Pos2> = pts.iter().map(|pt| *pt + vec2(1.2, 1.5)).collect();
            p.add(egui::Shape::convex_polygon(
                shadow,
                Color32::from_black_alpha(120),
                Stroke::NONE,
            ));
            p.add(egui::Shape::convex_polygon(
                pts,
                Color32::WHITE,
                Stroke::new(1.2_f32, Color32::from_rgb(18, 18, 22)),
            ));
        }

        if !sc.pending_shot || sc.last_shot_req.elapsed() > Duration::from_millis(60) {
            sc.pending_shot = true;
            sc.last_shot_req = Instant::now();
            ctx.send_viewport_cmd(ViewportCommand::Screenshot(Default::default()));
        }

        self.shoot = Some(sc);
        ctx.request_repaint();
    }
}
