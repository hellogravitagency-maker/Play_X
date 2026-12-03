//! The player window: library on the left, video with floating controls on the right.

use crate::demo;
use crate::home_ui::{folder_row, media_row};
use crate::jam::{DesktopJamController, JamCmd, JamControlMode, JamEvent};
use crate::mechanics::{self as m, bits, Direction, TapZone};
use crate::media::{self, AudioOut, AudioParams, MediaInfo, ScanEntry, Tools, VideoDecoder, VideoFrame, VideoParams};
use crate::settings::{Bookmark, HomeViewTab, LoopMode, Settings, SortMode, ThemeMode};
use crate::subtitles::{self, Cue};
use crate::ui_kit::{self as k, Icon};
use eframe::egui::{
    self, pos2, vec2, Align, Align2, Color32, ColorImage, CursorIcon, FontId, Id, Key, Layout, Margin, Pos2, Rect,
    RichText, Sense, Stroke, StrokeKind, TextureHandle, TextureOptions, Ui, UiBuilder, Vec2, ViewportCommand,
};
use std::collections::{HashMap, HashSet};
use std::path::{Component, Path, PathBuf};
use std::sync::mpsc::{self, Receiver, Sender, TryRecvError};
use std::time::{Duration, Instant, SystemTime};

const fn ms(v: u64) -> Duration {
    Duration::from_millis(v)
}

/// Playback position clock: advances at `rate` while running.
#[derive(Default)]
struct Clock {
    base: f64,
    since: Option<Instant>,
    rate: f64,
}

impl Clock {
    pub(crate) fn pos(&self) -> f64 {
        self.base + self.since.map_or(0.0, |s| s.elapsed().as_secs_f64() * self.rate)
    }
    fn run(&mut self) {
        if self.since.is_none() {
            self.since = Some(Instant::now());
        }
    }
    fn hold(&mut self) {
        self.base = self.pos();
        self.since = None;
    }
    fn set(&mut self, p: f64) {
        self.base = p;
        if self.since.is_some() {
            self.since = Some(Instant::now());
        }
    }
    fn set_rate(&mut self, r: f64) {
        let p = self.pos();
        self.set(p);
        self.rate = r;
    }
}

#[derive(Clone, Copy, PartialEq, Eq)]
pub(crate) enum Sheet {
    Speed,
    Audio,
    Subtitles,
    Jam,
    Settings,
    Info,
}

#[derive(Clone, Copy, PartialEq, Eq, Default)]
pub(crate) enum Aspect {
    #[default]
    Fit,
    Fill,
    Stretch,
    R16x9,
    R4x3,
    Original,
}

impl Aspect {
    pub(crate) const ALL: [Aspect; 6] = [Aspect::Fit, Aspect::Fill, Aspect::Stretch, Aspect::R16x9, Aspect::R4x3, Aspect::Original];
    pub(crate) fn label(self) -> &'static str {
        match self {
            Aspect::Fit => "Fit",
            Aspect::Fill => "Crop",
            Aspect::Stretch => "Stretch",
            Aspect::R16x9 => "16:9",
            Aspect::R4x3 => "4:3",
            Aspect::Original => "100%",
        }
    }
    pub(crate) fn next(self) -> Self {
        let i = Self::ALL.iter().position(|a| *a == self).unwrap_or(0);
        Self::ALL[(i + 1) % Self::ALL.len()]
    }
}

#[derive(Clone, Copy, PartialEq)]
pub(crate) struct VideoTune {
    pub(crate) brightness: f32,
    pub(crate) contrast: f32,
    pub(crate) saturation: f32,
    pub(crate) gamma: f32,
    pub(crate) rotate: u32,
    pub(crate) mirror: bool,
    pub(crate) flip: bool,
    pub(crate) deinterlace: bool,
}

impl Default for VideoTune {
    fn default() -> Self {
        Self { brightness: 0.0, contrast: 1.0, saturation: 1.0, gamma: 1.0, rotate: 0, mirror: false, flip: false, deinterlace: false }
    }
}

#[derive(Clone, Copy, PartialEq, Eq, Default, Debug)]
enum GMode {
    #[default]
    Idle,
    Undecided,
    Seek,
    Volume,
    Brightness,
    Speed,
    Pan,
    SubMove,
    SubScroll,
}

#[derive(Default)]
struct Gesture {
    mode: GMode,
    start: Pos2,
    start_pos: f64,
    start_vol: f32,
    start_bri: f32,
    start_speed: f64,
    start_pan: Vec2,
    start_sub: f32,
    preview: f64,
    secondary: bool,
    pan_only: bool,
    /// The press started on subtitle text (P5+0x0a7c, `Q3`).
    on_sub_text: bool,
    /// The press started at or below the top of the subtitles (P5+0x0534).
    in_sub_area: bool,
    press_at: Option<Instant>,
    long_fired: bool,
    last_step_x: f32,
}

struct Osd {
    icon: Icon,
    title: String,
    value: String,
    fraction: Option<f32>,
    at: Instant,
}

struct TapSeek {
    forward: bool,
    total: f64,
    at: Instant,
}

pub(crate) struct MediaItem {
    pub(crate) path: PathBuf,
    pub(crate) key: String,
    pub(crate) name: String,
    pub(crate) folder: PathBuf,
    pub(crate) size: u64,
    pub(crate) modified: SystemTime,
    pub(crate) has_subs: bool,
    pub(crate) info: Option<MediaInfo>,
    pub(crate) thumb: Option<TextureHandle>,
    pub(crate) requested: bool,
}

pub(crate) struct Current {
    pub(crate) source: String,
    pub(crate) title: String,
    pub(crate) info: Option<MediaInfo>,
    pub(crate) demo: bool,
}

type WorkResult = (PathBuf, Option<MediaInfo>, Option<ColorImage>);

pub(crate) struct FolderSummary {
    pub(crate) path: PathBuf,
    pub(crate) name: String,
    pub(crate) count: usize,
    pub(crate) total_size: u64,
    pub(crate) latest_modified: SystemTime,
    pub(crate) has_new: bool,
}

pub(crate) struct DriveSummary {
    pub(crate) root: PathBuf,
    pub(crate) label: String,
    pub(crate) short_tag: String,
    pub(crate) folder_count: usize,
    pub(crate) video_count: usize,
    pub(crate) total_size: u64,
    pub(crate) latest_modified: SystemTime,
    pub(crate) has_new: bool,
}

pub(crate) struct ExplorerSubfolder {
    pub(crate) path: PathBuf,
    pub(crate) name: String,
    pub(crate) sub_folder_count: usize,
    pub(crate) video_count: usize,
    pub(crate) total_size: u64,
    pub(crate) latest_modified: SystemTime,
    pub(crate) has_new: bool,
}

pub struct PlayerApp {
    pub(crate) s: Settings,
    pub(crate) system_dark: bool,
    pub(crate) tools: Option<Tools>,
    pub(crate) audio: Option<AudioOut>,
    // library
    pub(crate) in_player: bool,
    pub(crate) items: Vec<MediaItem>,
    pub(crate) scan_rx: Option<Receiver<Vec<ScanEntry>>>,
    pub(crate) scan_seen: HashSet<String>,
    pub(crate) work_tx: Option<Sender<PathBuf>>,
    pub(crate) work_rx: Receiver<WorkResult>,
    pub(crate) folders_tab: bool,
    pub(crate) folder_filter: Option<PathBuf>,
    pub(crate) explorer_dir: Option<PathBuf>,
    pub(crate) drive_filter: Option<PathBuf>,
    pub(crate) show_sort_menu: bool,
    pub(crate) flat_limit: usize,
    pub(crate) search: String,
    pub(crate) url: String,
    pub(crate) show_url: bool,
    pub(crate) show_new_folder: bool,
    pub(crate) new_folder_name: String,
    // playback
    pub(crate) current: Option<Current>,
    pub(crate) video: Option<VideoDecoder>,
    pub(crate) pending: Option<VideoFrame>,
    pub(crate) shown: Option<VideoFrame>,
    pub(crate) tex: Option<TextureHandle>,
    pub(crate) frames_since_restart: u32,
    pub(crate) video_eof: bool,
    pub(crate) waiting_since: Option<Instant>,
    clock: Clock,
    pub(crate) playing: bool,
    pub(crate) ended: bool,
    pub(crate) speed: f64,
    pub(crate) fast_hold: bool,
    pub(crate) fast_hold_speed: f64,
    pub(crate) muted: bool,
    pub(crate) audio_track: usize,
    pub(crate) audio_delay: f64,
    pub(crate) external_audio: Option<String>,
    pub(crate) video_off: bool,
    // subtitles
    pub(crate) subs: Vec<Cue>,
    pub(crate) sub_name: String,
    pub(crate) sub_delay: f64,
    pub(crate) sub_speed: f64,
    pub(crate) subs_visible: bool,
    pub(crate) sub_rx: Option<Receiver<Option<String>>>,
    // view
    pub(crate) aspect: Aspect,
    pub(crate) zoom: f32,
    pub(crate) pan: Vec2,
    pub(crate) tune: VideoTune,
    pub(crate) ab: (Option<f64>, Option<f64>),
    // interface
    pub(crate) canvas: Rect,
    sub_rect: Option<Rect>,
    sub_area_top: Option<f32>,
    src_size: Vec2,
    last_live_seek: Instant,
    ambient: [f32; 3],
    ambient_target: [f32; 3],
    last_sheet: Sheet,
    fade_next_start: bool,
    preview_tx: Option<Sender<(String, u64)>>,
    preview_rx: Receiver<(String, u64, ColorImage)>,
    previews: std::collections::HashMap<u64, TextureHandle>,
    preview_source: String,
    preview_asked: Option<u64>,
    lib_shown_at: Instant,
    pub(crate) hud_visible: bool,
    pub(crate) show_quick_tools: bool,
    pub(crate) settings_tab: u8,
    pub(crate) last_activity: Instant,
    pub(crate) locked: bool,
    pub(crate) sheet: Option<Sheet>,
    osd: Option<Osd>,
    toast: Option<(String, Instant)>,
    gesture: Gesture,
    pending_tap: Option<Instant>,
    tap_double_done: bool,
    tap_seek: Option<TapSeek>,
    scrub: Option<f64>,
    show_remaining: bool,
    fullscreen: bool,
    mini: bool,
    normal_size: Option<Vec2>,
    pub(crate) sleep_until: Option<Instant>,
    pub(crate) sleep_minutes: u32,
    pub(crate) sleep_finish_pending: bool,
    last_resume_save: Instant,
    boost_hint_shown: bool,
    // screenshots
    shot_path: Option<PathBuf>,
    frame_count: u32,
    shot_sent: bool,
    snapshot_pending: bool,
    // GX Jam (Phase 6 & 7)
    pub(crate) jam: DesktopJamController,
    pub(crate) show_home_jam_sheet: bool,
}

fn spawn_worker(tools: Tools, results: Sender<WorkResult>, ctx: egui::Context) -> Sender<PathBuf> {
    let (tx, rx) = mpsc::channel::<PathBuf>();
    std::thread::spawn(move || {
        while let Ok(path) = rx.recv() {
            let src = path.to_string_lossy().to_string();
            let info = media::probe(&tools, &src);
            let thumb = info
                .as_ref()
                .filter(|i| i.width > 0)
                .and_then(|i| media::thumbnail(&tools, &src, (i.duration * 0.1).min(20.0)));
            if results.send((path, info, thumb)).is_err() {
                break;
            }
            ctx.request_repaint();
        }
    });
    tx
}

/// Makes timeline hover thumbnails; only the newest request is served, so moving the pointer
/// quickly never queues up stale work. Requests are (source, two-second bucket).
fn spawn_preview_worker(tools: Tools, results: Sender<(String, u64, ColorImage)>, ctx: egui::Context) -> Sender<(String, u64)> {
    let (tx, rx) = mpsc::channel::<(String, u64)>();
    std::thread::spawn(move || {
        while let Ok(mut req) = rx.recv() {
            while let Ok(newer) = rx.try_recv() {
                req = newer;
            }
            let (src, bucket) = req;
            if let Some(img) = media::thumbnail(&tools, &src, bucket as f64 * 2.0) {
                if results.send((src, bucket, img)).is_err() {
                    break;
                }
                ctx.request_repaint();
            }
        }
    });
    tx
}

impl PlayerApp {
    pub fn new(
        cc: &eframe::CreationContext<'_>,
        shot_path: Option<PathBuf>,
        open: Option<PathBuf>,
        demo_mode: bool,
        initial_sheet: Option<String>,
        initial_theme: Option<ThemeMode>,
    ) -> Self {
        let system_dark = cc.egui_ctx.style().visuals.dark_mode;
        k::setup_style(&cc.egui_ctx);
        let mut s = Settings::load();
        if let Some(tm) = initial_theme {
            s.theme_mode = tm;
        }
        let init_dark = match s.theme_mode {
            ThemeMode::White => false,
            ThemeMode::Dark => true,
            ThemeMode::System => system_dark,
        };
        k::apply_theme(&cc.egui_ctx, init_dark);
        let tools = media::find_tools();
        let mut audio = AudioOut::new();
        if let Some(a) = &mut audio {
            a.set_volume(s.volume_pct / 100.0);
        }
        let (res_tx, work_rx) = mpsc::channel();
        let work_tx = if shot_path.is_none() {
            tools.clone().map(|t| spawn_worker(t, res_tx, cc.egui_ctx.clone()))
        } else {
            None
        };
        let (prev_res_tx, preview_rx) = mpsc::channel();
        let preview_tx = tools.clone().map(|t| spawn_preview_worker(t, prev_res_tx, cc.egui_ctx.clone()));
        let fast_hold_speed = s.fast_speed;
        let mut app = Self {
            s,
            system_dark,
            tools,
            audio,
            in_player: false,
            items: Vec::new(),
            scan_rx: None,
            scan_seen: HashSet::new(),
            work_tx,
            work_rx,
            folders_tab: true,
            folder_filter: None,
            explorer_dir: None,
            drive_filter: None,
            show_sort_menu: false,
            flat_limit: 240,
            search: String::new(),
            url: String::new(),
            show_url: false,
            show_new_folder: false,
            new_folder_name: String::new(),
            current: None,
            video: None,
            pending: None,
            shown: None,
            tex: None,
            frames_since_restart: 0,
            video_eof: false,
            waiting_since: None,
            clock: Clock { rate: 1.0, ..Default::default() },
            playing: false,
            ended: false,
            speed: 1.0,
            fast_hold: false,
            fast_hold_speed,
            muted: false,
            audio_track: 0,
            audio_delay: 0.0,
            external_audio: None,
            video_off: false,
            subs: Vec::new(),
            sub_name: String::new(),
            sub_delay: 0.0,
            sub_speed: 1.0,
            subs_visible: true,
            sub_rx: None,
            aspect: Aspect::Fit,
            zoom: 1.0,
            pan: Vec2::ZERO,
            tune: VideoTune::default(),
            ab: (None, None),
            canvas: Rect::from_min_size(Pos2::ZERO, vec2(800.0, 600.0)),
            sub_rect: None,
            sub_area_top: None,
            src_size: vec2(demo::WIDTH, demo::HEIGHT),
            last_live_seek: Instant::now(),
            ambient: [22.0, 22.0, 24.0],
            ambient_target: [22.0, 22.0, 24.0],
            last_sheet: Sheet::Settings,
            fade_next_start: false,
            preview_tx,
            preview_rx,
            previews: std::collections::HashMap::new(),
            preview_source: String::new(),
            preview_asked: None,
            lib_shown_at: Instant::now(),
            hud_visible: true,
            show_quick_tools: false,
            settings_tab: 0,
            last_activity: Instant::now(),
            locked: false,
            sheet: None,
            osd: None,
            toast: None,
            gesture: Gesture::default(),
            pending_tap: None,
            tap_double_done: false,
            tap_seek: None,
            scrub: None,
            show_remaining: false,
            fullscreen: false,
            mini: false,
            normal_size: None,
            sleep_until: None,
            sleep_minutes: 0,
            sleep_finish_pending: false,
            last_resume_save: Instant::now(),
            boost_hint_shown: false,
            shot_path,
            frame_count: 0,
            shot_sent: false,
            snapshot_pending: false,
            jam: DesktopJamController::new(),
            show_home_jam_sheet: false,
        };
        app.rescan();
        if let Some(p) = open {
            app.open_path(&p);
        } else if demo_mode {
            app.open_demo();
            app.set_playing(false);
        }
        if let Some(sh) = initial_sheet.as_deref() {
            app.sheet = match sh {
                "speed" => Some(Sheet::Speed),
                "audio" => Some(Sheet::Audio),
                "subtitles" | "subs" => Some(Sheet::Subtitles),
                "info" => Some(Sheet::Info),
                "jam" => Some(Sheet::Jam),
                "settings" => Some(Sheet::Settings),
                _ => None,
            };
        }
        app
    }

    // ---------- library ----------

    pub(crate) fn rescan(&mut self) {
        let folders = self.s.folders.clone();
        let entire_device = !self.s.scan_custom_only;
        let show_hidden = self.s.show_hidden;
        self.scan_seen.clear();
        let (tx, rx) = mpsc::channel();
        std::thread::spawn(move || {
            media::scan_folders_streaming(&folders, entire_device, show_hidden, tx);
        });
        self.scan_rx = Some(rx);
    }

    fn sort_items(&mut self) {
        let desc = self.s.sort_desc;
        let mode = self.s.sort;
        let folder_counts: HashMap<PathBuf, usize> = if mode == SortMode::Count {
            let mut m = HashMap::new();
            for it in &self.items {
                *m.entry(it.folder.clone()).or_insert(0) += 1;
            }
            m
        } else {
            HashMap::new()
        };
        self.items.sort_by(|a, b| {
            let ord = match mode {
                SortMode::Name => media::natural_cmp(&a.name, &b.name),
                SortMode::Date => b.modified.cmp(&a.modified),
                SortMode::Size => b.size.cmp(&a.size),
                SortMode::Length => {
                    let d = |i: &MediaItem| i.info.as_ref().map_or(0.0, |x| x.duration);
                    d(b).partial_cmp(&d(a)).unwrap_or(std::cmp::Ordering::Equal)
                }
                SortMode::Type => {
                    let ext = |i: &MediaItem| {
                        i.path.extension().map(|e| e.to_string_lossy().to_lowercase()).unwrap_or_default()
                    };
                    ext(a).cmp(&ext(b)).then_with(|| media::natural_cmp(&a.name, &b.name))
                }
                SortMode::Resolution => {
                    let px = |i: &MediaItem| i.info.as_ref().map_or(0u64, |x| x.width as u64 * x.height as u64);
                    px(b).cmp(&px(a)).then_with(|| b.size.cmp(&a.size)).then_with(|| media::natural_cmp(&a.name, &b.name))
                }
                SortMode::DrivePath => {
                    media::natural_cmp(&a.key, &b.key)
                }
                SortMode::Count => {
                    let ca = folder_counts.get(&a.folder).copied().unwrap_or(0);
                    let cb = folder_counts.get(&b.folder).copied().unwrap_or(0);
                    cb.cmp(&ca)
                        .then_with(|| media::natural_cmp(&a.folder.to_string_lossy(), &b.folder.to_string_lossy()))
                        .then_with(|| media::natural_cmp(&a.name, &b.name))
                }
            };
            if desc { ord.reverse() } else { ord }
        });
    }

    fn poll_background(&mut self, ctx: &egui::Context) {
        let mut got_batch = false;
        let mut scan_done = false;
        if let Some(rx) = &self.scan_rx {
            loop {
                match rx.try_recv() {
                    Ok(entries) => {
                        let mut existing: HashMap<String, usize> = self
                            .items
                            .iter()
                            .enumerate()
                            .map(|(i, it)| (it.key.clone(), i))
                            .collect();
                        for e in entries {
                            let key = e.path.to_string_lossy().to_string();
                            self.scan_seen.insert(key.clone());
                            if let Some(&idx) = existing.get(&key) {
                                self.items[idx].size = e.size;
                                self.items[idx].modified = e.modified;
                                self.items[idx].has_subs = e.has_subs;
                            } else {
                                let idx = self.items.len();
                                existing.insert(key.clone(), idx);
                                self.items.push(MediaItem {
                                    name: e.path.file_stem().map(|s| s.to_string_lossy().to_string()).unwrap_or_default(),
                                    folder: e.path.parent().map(Path::to_path_buf).unwrap_or_default(),
                                    key,
                                    path: e.path,
                                    size: e.size,
                                    modified: e.modified,
                                    has_subs: e.has_subs,
                                    info: None,
                                    thumb: None,
                                    requested: false,
                                });
                            }
                        }
                        got_batch = true;
                    }
                    Err(TryRecvError::Empty) => break,
                    Err(TryRecvError::Disconnected) => {
                        scan_done = true;
                        break;
                    }
                }
            }
        }
        if scan_done {
            self.items.retain(|it| self.scan_seen.contains(&it.key));
            self.scan_rx = None;
            self.sort_items();
            self.lib_shown_at = Instant::now();
        } else if got_batch {
            self.sort_items();
            self.lib_shown_at = Instant::now();
        }
        while let Ok((path, info, thumb)) = self.work_rx.try_recv() {
            if let Some(item) = self.items.iter_mut().find(|i| i.path == path) {
                item.info = info;
                item.thumb = thumb.map(|img| ctx.load_texture(format!("thumb-{}", item.key), img, TextureOptions::LINEAR));
            }
        }
        while let Ok((src, bucket, img)) = self.preview_rx.try_recv() {
            if src == self.preview_source {
                if self.previews.len() > 150 {
                    self.previews.clear();
                }
                let tex = ctx.load_texture(format!("preview-{bucket}"), img, TextureOptions::LINEAR);
                self.previews.insert(bucket, tex);
            }
        }
        if let Some(rx) = &self.sub_rx {
            match rx.try_recv() {
                Ok(Some(text)) => {
                    self.subs = subtitles::parse(&text);
                    self.sub_rx = None;
                    self.toast(format!("Loaded {} subtitle lines", self.subs.len()));
                }
                Ok(None) => {
                    self.sub_rx = None;
                    self.toast("That subtitle track is a picture format and can't be shown".into());
                }
                Err(TryRecvError::Disconnected) => self.sub_rx = None,
                Err(TryRecvError::Empty) => {}
            }
        }
        self.poll_jam(ctx);
    }

    fn poll_jam(&mut self, ctx: &egui::Context) {
        let events = self.jam.poll_events();
        for ev in events {
            match ev {
                JamEvent::ApplyPlay => self.set_playing(true),
                JamEvent::ApplyPause => self.set_playing(false),
                JamEvent::ApplySeek(ms) => self.seek_direct((ms as f64) / 1000.0),
                JamEvent::ApplyRate(rate) => {
                    let target = m::clamp_speed(rate as f64);
                    if (self.speed - target).abs() > 0.002 {
                        self.speed = target;
                        self.apply_rate(false);
                    }
                }
                JamEvent::ModeBStreamReady(path, title) => {
                    self.open_path(&path);
                    if let Some(cur) = &mut self.current {
                        cur.title = title;
                    }
                    self.jam.send(JamCmd::EnterPlayer);
                    self.show_home_jam_sheet = false;
                    self.in_player = true;
                    self.sheet = Some(Sheet::Jam);
                    self.toast("Mode B E2EE stream ready".into());
                }
                JamEvent::Toast(msg) => self.toast(msg),
                _ => {}
            }
        }
        if self.jam.snap.active {
            let pos_ms = (self.pos() * 1000.0) as i64;
            if self.jam.snap.is_host {
                self.jam.send(JamCmd::UpdateHostPlayback {
                    playing: self.playing,
                    pos_ms,
                    rate: self.speed as f32,
                });
            } else {
                self.jam.send(JamCmd::UpdateFollowerPos(pos_ms));
                self.jam.send(JamCmd::LocalBuffering(self.waiting_since.is_some()));
            }
            ctx.request_repaint_after(Duration::from_millis(50));
        }
    }

    pub(crate) fn visible_items(&self) -> Vec<usize> {
        let q = self.search.to_lowercase();
        (0..self.items.len())
            .filter(|&i| {
                let it = &self.items[i];
                let drive_ok = self.folder_filter.is_some()
                    || self.drive_filter.as_ref().is_none_or(|df| media::path_drive_root(&it.folder) == *df);
                drive_ok
                    && (q.is_empty()
                        || it.name.to_lowercase().contains(&q)
                        || it.folder.to_string_lossy().to_lowercase().contains(&q))
                    && self.folder_filter.as_ref().is_none_or(|f| &it.folder == f)
            })
            .collect()
    }

    pub(crate) fn folder_summaries(&self) -> Vec<FolderSummary> {
        let recent_cutoff = SystemTime::now()
            .checked_sub(Duration::from_secs(7 * 86_400))
            .unwrap_or(SystemTime::UNIX_EPOCH);
        let mut map: HashMap<PathBuf, FolderSummary> = HashMap::new();
        for it in &self.items {
            if let Some(df) = &self.drive_filter {
                if media::path_drive_root(&it.folder) != *df {
                    continue;
                }
            }
            let unstarted = !self.s.resume.contains_key(&it.key);
            let is_recent = it.modified >= recent_cutoff && unstarted;
            map.entry(it.folder.clone())
                .and_modify(|e| {
                    e.count += 1;
                    e.total_size = e.total_size.saturating_add(it.size);
                    if it.modified > e.latest_modified {
                        e.latest_modified = it.modified;
                    }
                    e.has_new |= is_recent;
                })
                .or_insert_with(|| {
                    let name = it
                        .folder
                        .file_name()
                        .map(|n| n.to_string_lossy().to_string())
                        .filter(|s| !s.is_empty())
                        .unwrap_or_else(|| it.folder.display().to_string());
                    FolderSummary {
                        path: it.folder.clone(),
                        name,
                        count: 1,
                        total_size: it.size,
                        latest_modified: it.modified,
                        has_new: is_recent,
                    }
                });
        }
        for dir in &self.s.folders {
            if let Some(df) = &self.drive_filter {
                if media::path_drive_root(dir) != *df {
                    continue;
                }
            }
            if dir.is_dir() && !map.contains_key(dir) {
                let name = dir
                    .file_name()
                    .map(|n| n.to_string_lossy().to_string())
                    .filter(|s| !s.is_empty())
                    .unwrap_or_else(|| dir.display().to_string());
                let modified = std::fs::metadata(dir)
                    .and_then(|m| m.modified())
                    .unwrap_or(SystemTime::UNIX_EPOCH);
                map.insert(
                    dir.clone(),
                    FolderSummary {
                        path: dir.clone(),
                        name,
                        count: 0,
                        total_size: 0,
                        latest_modified: modified,
                        has_new: false,
                    },
                );
            }
        }
        let mut out: Vec<FolderSummary> = map.into_values().collect();
        let desc = self.s.sort_desc;
        let mode = self.s.sort;
        out.sort_by(|a, b| {
            let ord = match mode {
                SortMode::Name | SortMode::Type => media::natural_cmp(&a.name, &b.name),
                SortMode::Date => b.latest_modified.cmp(&a.latest_modified),
                SortMode::Size | SortMode::Resolution => b.total_size.cmp(&a.total_size),
                SortMode::Length | SortMode::Count => b.count.cmp(&a.count).then_with(|| b.total_size.cmp(&a.total_size)),
                SortMode::DrivePath => media::natural_cmp(&a.path.to_string_lossy(), &b.path.to_string_lossy()),
            };
            if desc { ord.reverse() } else { ord }
        });
        out
    }

    pub(crate) fn drive_summaries(&self) -> Vec<DriveSummary> {
        let recent_cutoff = SystemTime::now()
            .checked_sub(Duration::from_secs(7 * 86_400))
            .unwrap_or(SystemTime::UNIX_EPOCH);
        struct Acc {
            folders: HashSet<PathBuf>,
            video_count: usize,
            total_size: u64,
            latest_modified: SystemTime,
            has_new: bool,
        }
        let mut map: HashMap<PathBuf, Acc> = HashMap::new();
        if !self.s.scan_custom_only {
            for root in media::mounted_drives() {
                map.entry(root).or_insert_with(|| Acc {
                    folders: HashSet::new(),
                    video_count: 0,
                    total_size: 0,
                    latest_modified: SystemTime::UNIX_EPOCH,
                    has_new: false,
                });
            }
        }
        for it in &self.items {
            let root = media::path_drive_root(&it.path);
            let unstarted = !self.s.resume.contains_key(&it.key);
            let is_recent = it.modified >= recent_cutoff && unstarted;
            let e = map.entry(root).or_insert_with(|| Acc {
                folders: HashSet::new(),
                video_count: 0,
                total_size: 0,
                latest_modified: SystemTime::UNIX_EPOCH,
                has_new: false,
            });
            e.folders.insert(it.folder.clone());
            e.video_count += 1;
            e.total_size = e.total_size.saturating_add(it.size);
            if it.modified > e.latest_modified {
                e.latest_modified = it.modified;
            }
            e.has_new |= is_recent;
        }
        let mut out: Vec<DriveSummary> = map
            .into_iter()
            .map(|(root, acc)| {
                let s = root.to_string_lossy();
                let short_tag = s.trim_end_matches(['\\', '/']).to_string();
                DriveSummary {
                    label: media::drive_display_name(&root),
                    short_tag: if short_tag.is_empty() { "/".into() } else { short_tag },
                    root,
                    folder_count: acc.folders.len(),
                    video_count: acc.video_count,
                    total_size: acc.total_size,
                    latest_modified: acc.latest_modified,
                    has_new: acc.has_new,
                }
            })
            .collect();
        let desc = self.s.sort_desc;
        let mode = self.s.sort;
        out.sort_by(|a, b| {
            let ord = match mode {
                SortMode::Date => b.latest_modified.cmp(&a.latest_modified),
                SortMode::Size | SortMode::Resolution => b.total_size.cmp(&a.total_size),
                SortMode::Count | SortMode::Length => b.video_count.cmp(&a.video_count),
                SortMode::Name | SortMode::Type | SortMode::DrivePath => media::natural_cmp(&a.short_tag, &b.short_tag),
            };
            if desc && !matches!(mode, SortMode::DrivePath) { ord.reverse() } else { ord }
        });
        out
    }

    pub(crate) fn explorer_children(&self, dir: &Path) -> (Vec<ExplorerSubfolder>, Vec<usize>) {
        let recent_cutoff = SystemTime::now()
            .checked_sub(Duration::from_secs(7 * 86_400))
            .unwrap_or(SystemTime::UNIX_EPOCH);
        struct SubAcc {
            sub_folders: HashSet<PathBuf>,
            video_count: usize,
            total_size: u64,
            latest_modified: SystemTime,
            has_new: bool,
        }
        let mut sub_map: HashMap<PathBuf, SubAcc> = HashMap::new();
        let mut direct_videos = Vec::new();
        let q = self.search.to_lowercase();

        for (idx, it) in self.items.iter().enumerate() {
            if it.folder == dir {
                if q.is_empty() || it.name.to_lowercase().contains(&q) {
                    direct_videos.push(idx);
                }
            } else if let Ok(rel) = it.path.strip_prefix(dir) {
                let mut comps = rel.components();
                if let Some(Component::Normal(first_name)) = comps.next() {
                    if comps.next().is_some() {
                        if !q.is_empty()
                            && !it.name.to_lowercase().contains(&q)
                            && !it.folder.to_string_lossy().to_lowercase().contains(&q)
                        {
                            continue;
                        }
                        let sub_path = dir.join(first_name);
                        let unstarted = !self.s.resume.contains_key(&it.key);
                        let is_recent = it.modified >= recent_cutoff && unstarted;
                        let acc = sub_map.entry(sub_path).or_insert_with(|| SubAcc {
                            sub_folders: HashSet::new(),
                            video_count: 0,
                            total_size: 0,
                            latest_modified: SystemTime::UNIX_EPOCH,
                            has_new: false,
                        });
                        acc.sub_folders.insert(it.folder.clone());
                        acc.video_count += 1;
                        acc.total_size = acc.total_size.saturating_add(it.size);
                        if it.modified > acc.latest_modified {
                            acc.latest_modified = it.modified;
                        }
                        acc.has_new |= is_recent;
                    }
                }
            }
        }
        let mut subfolders: Vec<ExplorerSubfolder> = sub_map
            .into_iter()
            .map(|(path, acc)| {
                let name = path
                    .file_name()
                    .map(|n| n.to_string_lossy().to_string())
                    .filter(|s| !s.is_empty())
                    .unwrap_or_else(|| path.display().to_string());
                ExplorerSubfolder {
                    path,
                    name,
                    sub_folder_count: acc.sub_folders.len(),
                    video_count: acc.video_count,
                    total_size: acc.total_size,
                    latest_modified: acc.latest_modified,
                    has_new: acc.has_new,
                }
            })
            .collect();
        let desc = self.s.sort_desc;
        let mode = self.s.sort;
        subfolders.sort_by(|a, b| {
            let ord = match mode {
                SortMode::Name | SortMode::Type => media::natural_cmp(&a.name, &b.name),
                SortMode::Date => b.latest_modified.cmp(&a.latest_modified),
                SortMode::Size | SortMode::Resolution => b.total_size.cmp(&a.total_size),
                SortMode::Count | SortMode::Length => b.video_count.cmp(&a.video_count).then_with(|| b.total_size.cmp(&a.total_size)),
                SortMode::DrivePath => media::natural_cmp(&a.path.to_string_lossy(), &b.path.to_string_lossy()),
            };
            if desc { ord.reverse() } else { ord }
        });
        (subfolders, direct_videos)
    }

    pub(crate) fn quick_access_dirs(&self) -> Vec<(String, PathBuf, usize)> {
        let mut candidates: Vec<PathBuf> = Vec::new();
        if let Some(home) = std::env::var_os("USERPROFILE").or_else(|| std::env::var_os("HOME")).map(PathBuf::from) {
            for sub in ["Videos", "Downloads", "Desktop", "Movies"] {
                let p = home.join(sub);
                if p.is_dir() && !candidates.contains(&p) {
                    candidates.push(p);
                }
            }
        }
        for f in &self.s.folders {
            if f.is_dir() && !candidates.contains(f) {
                candidates.push(f.clone());
            }
        }
        candidates
            .into_iter()
            .filter_map(|dir| {
                let count = self.items.iter().filter(|it| it.path.starts_with(&dir)).count();
                if count > 0 {
                    let name = dir
                        .file_name()
                        .map(|n| n.to_string_lossy().to_string())
                        .unwrap_or_else(|| dir.display().to_string());
                    Some((name, dir, count))
                } else {
                    None
                }
            })
            .collect()
    }

    fn go_home(&mut self) {
        self.save_resume();
        self.set_playing(false);
        self.sheet = None;
        self.in_player = false;
    }

    // ---------- opening ----------

    pub(crate) fn open_demo(&mut self) {
        self.open_source(demo::SOURCE.into(), demo::TITLE.into(), None, true);
    }

    pub(crate) fn create_new_folder(&mut self, raw_name: &str) {
        let clean: String = raw_name
            .trim()
            .chars()
            .map(|c| if matches!(c, '\\' | '/' | ':' | '*' | '?' | '"' | '<' | '>' | '|') { '_' } else { c })
            .collect();
        if clean.is_empty() {
            return;
        }
        let base = self
            .explorer_dir
            .clone()
            .filter(|p| p.is_dir())
            .or_else(|| self.s.folders.first().filter(|p| p.is_dir()).cloned())
            .or_else(|| crate::settings::default_folders().into_iter().next())
            .unwrap_or_else(std::env::temp_dir);
        let target = base.join(&clean);
        match std::fs::create_dir_all(&target) {
            Ok(()) => {
                if !self.s.folders.iter().any(|f| f == &target) {
                    self.s.folders.push(target.clone());
                    self.s.save();
                }
                self.toast(format!("Created folder \"{}\"", clean));
                self.rescan();
            }
            Err(e) => {
                self.toast(format!("Couldn't create folder: {e}"));
            }
        }
    }

    pub(crate) fn open_path(&mut self, p: &Path) {
        if p.is_dir() {
            if !self.s.folders.iter().any(|f| f == p) {
                self.s.folders.push(p.to_path_buf());
                self.s.save();
            }
            self.rescan();
            self.toast(format!("Added folder {}", p.display()));
        } else if media::has_ext(p, media::SUB_EXTS) {
            self.load_subtitle_file(p);
        } else {
            let title = p.file_stem().map(|s| s.to_string_lossy().to_string()).unwrap_or_default();
            self.open_media(p.to_string_lossy().to_string(), title);
        }
    }

    pub(crate) fn open_media(&mut self, source: String, title: String) {
        let Some(tools) = self.tools.clone() else {
            self.toast("Install FFmpeg to play your own videos (the demo works without it)".into());
            return;
        };
        let cached = self.items.iter().find(|i| i.key == source).and_then(|i| i.info.clone());
        let Some(info) = cached.or_else(|| media::probe(&tools, &source)) else {
            self.toast(format!("Couldn't open \"{title}\""));
            return;
        };
        self.open_source(source, title, Some(info), false);
    }

    fn open_source(&mut self, source: String, title: String, info: Option<MediaInfo>, demo: bool) {
        self.save_resume();
        self.video = None;
        if let Some(a) = &mut self.audio {
            a.stop();
        }
        self.subs.clear();
        self.sub_name.clear();
        self.sub_delay = 0.0;
        self.sub_speed = 1.0;
        self.ab = (None, None);
        self.audio_track = 0;
        self.external_audio = None;
        self.zoom = 1.0;
        self.pan = Vec2::ZERO;
        self.tex = None;
        self.shown = None;
        if demo {
            self.subs = demo::cues();
            self.sub_name = "Demo guide".into();
        } else if let Some(side) = media::find_sidecar(Path::new(&source)) {
            if let Some(c) = subtitles::load(&side) {
                self.subs = c;
                self.sub_name = side.file_name().map(|n| n.to_string_lossy().to_string()).unwrap_or_default();
            }
        }
        let resume = if self.s.resume_enabled && !demo { self.s.resume.get(&source).copied().unwrap_or(0.0) } else { 0.0 };
        self.previews.clear();
        self.preview_asked = None;
        self.preview_source = source.clone();
        self.fade_next_start = self.s.audio_fade_in;
        self.current = Some(Current { source, title, info, demo });
        self.in_player = true;
        self.playing = true;
        self.restart_at(resume);
        if resume > 1.0 {
            self.toast(format!("Resumed at {}", k::fmt_time(resume)));
        }
        self.wake();
    }

    pub(crate) fn load_subtitle_file(&mut self, p: &Path) {
        match subtitles::load(p) {
            Some(c) => {
                self.toast(format!("Loaded {} subtitle lines", c.len()));
                self.subs = c;
                self.sub_name = p.file_name().map(|n| n.to_string_lossy().to_string()).unwrap_or_default();
                self.subs_visible = true;
            }
            None => self.toast("No subtitle lines found in that file".into()),
        }
    }

    // ---------- playback engine ----------

    pub(crate) fn is_demo(&self) -> bool {
        self.current.as_ref().is_some_and(|c| c.demo)
    }

    pub(crate) fn info(&self) -> Option<&MediaInfo> {
        self.current.as_ref().and_then(|c| c.info.as_ref())
    }

    pub(crate) fn duration(&self) -> f64 {
        if self.is_demo() {
            demo::DURATION
        } else {
            self.info().map_or(0.0, |i| i.duration)
        }
    }

    fn fps(&self) -> f64 {
        if self.is_demo() {
            demo::FPS
        } else {
            self.info().map_or(30.0, |i| i.fps)
        }
    }

    pub(crate) fn pos(&self) -> f64 {
        let d = self.duration();
        let p = self.clock.pos().max(0.0);
        if d > 0.0 {
            p.min(d)
        } else {
            p
        }
    }

    fn effective_speed(&self) -> f64 {
        if self.fast_hold {
            self.fast_hold_speed
        } else {
            self.speed
        }
    }

    fn effective_volume(&self) -> f32 {
        if self.muted {
            0.0
        } else {
            self.s.volume_pct / 100.0
        }
    }

    fn output_size(&self, info: &MediaInfo) -> (usize, usize) {
        let (mut w, mut h) = (info.width.max(2) as f64, info.height.max(2) as f64);
        if self.tune.rotate % 180 == 90 {
            std::mem::swap(&mut w, &mut h);
        }
        let f = (1280.0 / w).min(1280.0 / h).min(1.0);
        let even = |v: f64| (((v * f) / 2.0).round() as usize * 2).max(2);
        (even(w), even(h))
    }

    fn video_filters(&self) -> String {
        let t = &self.tune;
        let mut f: Vec<String> = Vec::new();
        if t.deinterlace {
            f.push("yadif".into());
        }
        if self.s.denoise {
            f.push("hqdn3d=3:2:5:4".into());
        }
        if self.s.sharpen {
            f.push("unsharp=5:5:0.7:5:5:0.0".into());
        }
        match t.rotate {
            90 => f.push("transpose=1".into()),
            180 => f.push("hflip,vflip".into()),
            270 => f.push("transpose=2".into()),
            _ => {}
        }
        if t.mirror {
            f.push("hflip".into());
        }
        if t.flip {
            f.push("vflip".into());
        }
        let d = VideoTune::default();
        if (t.brightness, t.contrast, t.saturation, t.gamma) != (d.brightness, d.contrast, d.saturation, d.gamma) {
            f.push(format!(
                "eq=brightness={:.2}:contrast={:.2}:saturation={:.2}:gamma={:.2}",
                t.brightness, t.contrast, t.saturation, t.gamma
            ));
        }
        f.join(",")
    }

    /// Stops the decoders and starts them again at `pos`; the clock waits until the first
    /// frame and the first sound are ready.
    pub(crate) fn restart_at(&mut self, pos: f64) {
        self.video = None;
        self.pending = None;
        self.video_eof = false;
        self.ended = false;
        self.frames_since_restart = 0;
        if let Some(a) = &mut self.audio {
            a.stop();
        }
        self.clock.base = pos.max(0.0);
        self.clock.since = None;
        self.clock.rate = self.effective_speed();
        let Some(cur) = &self.current else { return };
        if cur.demo {
            if self.playing {
                self.clock.run();
            }
            return;
        }
        let (Some(tools), Some(info)) = (self.tools.clone(), cur.info.clone()) else { return };
        if info.width > 0 && !self.video_off {
            let (w, h) = self.output_size(&info);
            let params = VideoParams {
                source: cur.source.clone(),
                start: pos,
                width: w,
                height: h,
                fps: info.fps,
                hw: self.s.hw_decode,
                filters: self.video_filters(),
                hq: self.s.hq_scaling,
            };
            self.video = VideoDecoder::start(&tools, &params);
        }
        if !info.audio.is_empty() {
            self.start_audio(pos);
        }
        self.waiting_since = Some(Instant::now());
    }

    fn start_audio(&mut self, pos: f64) {
        let (Some(tools), Some(cur)) = (self.tools.clone(), self.current.as_ref()) else { return };
        let start = pos - self.audio_delay;
        let audio_source = self.external_audio.clone().unwrap_or_else(|| cur.source.clone());
        let audio_track = if self.external_audio.is_some() { 0 } else { self.audio_track };
        let params = AudioParams {
            source: audio_source,
            start: start.max(0.0),
            pad: (-start).max(0.0),
            speed: self.effective_speed(),
            track: audio_track,
            eq: self.s.eq_enabled.then_some(self.s.eq_gains),
            bass: self.s.bass_boost,
            night: self.s.night_mode,
            fade_in: std::mem::take(&mut self.fade_next_start),
            dialogue: self.s.dialogue_boost,
            spatial: self.s.spatial_audio,
            mono: self.s.mono_audio,
            reverse_stereo: self.s.reverse_stereo,
            reverb: self.s.reverb_preset,
            normalize: self.s.normalize_audio,
        };
        let vol = self.effective_volume();
        if let Some(a) = &mut self.audio {
            a.set_volume(vol);
            a.start(&tools, &params);
        }
    }

    /// Restarts only the sound (after speed, equalizer or track changes) and waits for it.
    pub(crate) fn restart_audio(&mut self) {
        let has_audio = self.info().is_some_and(|i| !i.audio.is_empty());
        if self.is_demo() || !has_audio {
            return;
        }
        let pos = self.clock.pos();
        self.clock.hold();
        self.start_audio(pos);
        self.waiting_since = Some(Instant::now());
    }

    fn set_playing(&mut self, on: bool) {
        if on && self.ended {
            self.playing = true;
            self.seek(0.0);
            return;
        }
        self.playing = on;
        if on {
            if self.waiting_since.is_none() {
                self.clock.run();
                if let Some(a) = &self.audio {
                    a.play();
                }
            }
        } else {
            self.clock.hold();
            if let Some(a) = &self.audio {
                a.pause();
            }
            self.save_resume();
            self.s.save();
        }
        self.wake();
    }

    fn toggle_play(&mut self) {
        if self.jam.snap.active {
            if self.jam.snap.is_host || self.jam.snap.control_mode == JamControlMode::EVERYONE {
                let pos_ms = (self.pos() * 1000.0) as i64;
                if self.playing {
                    self.jam.send(JamCmd::ReqPause(pos_ms));
                } else {
                    self.jam.send(JamCmd::ReqPlay(pos_ms));
                }
            } else {
                self.toast("Host-only playback control".into());
            }
            return;
        }
        self.set_playing(!self.playing);
        let (icon, text) = if self.playing { (Icon::Play, "Play") } else { (Icon::Pause, "Paused") };
        self.show_osd(icon, text, String::new(), None);
    }

    pub(crate) fn seek(&mut self, to: f64) {
        if self.jam.snap.active {
            if self.jam.snap.is_host || self.jam.snap.control_mode == JamControlMode::EVERYONE {
                self.jam.send(JamCmd::ReqSeek((to.max(0.0) * 1000.0) as i64));
            } else {
                self.toast("Host-only playback control".into());
            }
            return;
        }
        self.seek_direct(to);
    }

    pub(crate) fn seek_direct(&mut self, to: f64) {
        let d = self.duration();
        let to = if d > 0.0 { to.clamp(0.0, (d - 0.05).max(0.0)) } else { to.max(0.0) };
        self.ended = false;
        if self.is_demo() {
            self.clock.set(to);
            if self.playing {
                self.clock.run();
            }
        } else {
            self.restart_at(to);
        }
    }

    fn seek_by(&mut self, delta: f64) {
        let p = self.pos();
        self.seek(p + delta);
        let sign = if delta >= 0.0 { "+" } else { "−" };
        self.show_osd(
            if delta >= 0.0 { Icon::Forward } else { Icon::Rewind },
            &format!("{sign}{}s", delta.abs().round()),
            k::fmt_time(p + delta),
            None,
        );
    }

    pub(crate) fn set_speed(&mut self, s: f64, restart_audio: bool) {
        if self.jam.snap.active {
            if self.jam.snap.is_host || self.jam.snap.control_mode == JamControlMode::EVERYONE {
                self.jam.send(JamCmd::ReqRate(m::clamp_speed(s) as f32));
            }
            return;
        }
        self.speed = m::clamp_speed(s);
        self.apply_rate(restart_audio);
        self.show_osd(Icon::Speed, "Speed", format!("{:.2}×", self.speed), None);
    }

    pub(crate) fn apply_rate(&mut self, restart_audio: bool) {
        self.clock.set_rate(self.effective_speed());
        if restart_audio {
            self.restart_audio();
        }
    }

    pub(crate) fn set_volume(&mut self, v: f32) {
        self.s.volume_pct = v.clamp(0.0, m::VOLUME_MAX_PERCENT).round();
        self.muted = false;
        let vol = self.effective_volume();
        if let Some(a) = &mut self.audio {
            a.set_volume(vol);
        }
        let title = if self.s.volume_pct > 100.0 { "Volume boost" } else { "Volume" };
        self.show_osd(Icon::Volume, title, format!("{:.0}%", self.s.volume_pct), Some(self.s.volume_pct / 200.0));
    }

    pub(crate) fn toggle_mute(&mut self) {
        self.muted = !self.muted;
        let vol = self.effective_volume();
        if let Some(a) = &mut self.audio {
            a.set_volume(vol);
        }
        let (i, t) = if self.muted { (Icon::Mute, "Muted") } else { (Icon::Volume, "Sound on") };
        self.show_osd(i, t, String::new(), None);
    }

    fn set_brightness(&mut self, level: f32) {
        self.s.brightness_level = level.clamp(0.0, m::BRIGHTNESS_STEPS as f32);
        let b = m::brightness_curve(self.s.brightness_level.round(), m::BRIGHTNESS_STEPS, m::BRIGHTNESS_MIN);
        self.show_osd(Icon::Sun, "Brightness", format!("{:.0}%", b * 100.0), Some(b as f32));
    }

    fn pump_video(&mut self, ctx: &egui::Context) {
        let Some(dec) = &self.video else { return };
        let pos = self.clock.pos();
        let mut latest: Option<VideoFrame> = None;
        loop {
            if self.pending.is_none() {
                match dec.rx.try_recv() {
                    Ok(f) => self.pending = Some(f),
                    Err(TryRecvError::Empty) => break,
                    Err(TryRecvError::Disconnected) => {
                        self.video_eof = true;
                        break;
                    }
                }
            }
            match &self.pending {
                Some(f) if f.pts <= pos + 0.008 => latest = self.pending.take(),
                _ => break,
            }
        }
        if let Some(f) = latest {
            self.show_frame(ctx, f);
        }
    }

    fn show_frame(&mut self, ctx: &egui::Context, f: VideoFrame) {
        let img = ColorImage::from_rgba_unmultiplied([f.w, f.h], &f.rgba);
        match &mut self.tex {
            Some(t) => t.set(img, TextureOptions::LINEAR),
            None => self.tex = Some(ctx.load_texture("video", img, TextureOptions::LINEAR)),
        }
        // Average colour for the ambient light: sample a coarse grid instead of every pixel.
        let (mut sum, mut n) = ([0.0f32; 3], 0.0f32);
        let step = (f.w * f.h / 400).max(1) * 4;
        for px in f.rgba.chunks_exact(4).step_by(step / 4) {
            sum[0] += px[0] as f32;
            sum[1] += px[1] as f32;
            sum[2] += px[2] as f32;
            n += 1.0;
        }
        if n > 0.0 {
            self.ambient_target = [sum[0] / n, sum[1] / n, sum[2] / n];
        }
        self.frames_since_restart += 1;
        self.shown = Some(f);
    }

    fn frame_step(&mut self, ctx: &egui::Context, forward: bool) {
        if self.playing {
            self.set_playing(false);
        }
        let step = 1.0 / self.fps();
        if !forward {
            let p = self.pos();
            self.seek(p - step);
        } else if self.is_demo() {
            self.clock.base = (self.clock.base + step).min(self.duration());
        } else if let Some(dec) = &self.video {
            let f = self.pending.take().or_else(|| dec.rx.recv_timeout(ms(1500)).ok());
            if let Some(f) = f {
                self.clock.base = f.pts;
                self.show_frame(ctx, f);
            }
        }
        let label = if forward { "Next frame" } else { "Previous frame" };
        self.show_osd(Icon::Next, label, k::fmt_time(self.pos()), None);
    }

    fn tick(&mut self, ctx: &egui::Context) {
        let now = Instant::now();
        if let Some(since) = self.waiting_since {
            let video_ok = self.video.is_none() || self.pending.is_some() || self.frames_since_restart > 0 || self.video_eof;
            let audio_ok = self.audio.as_ref().is_none_or(|a| a.ready());
            if (video_ok && audio_ok) || since.elapsed() > Duration::from_secs(4) {
                self.waiting_since = None;
                if self.playing {
                    self.clock.run();
                    if let Some(a) = &self.audio {
                        a.play();
                    }
                }
            }
        }
        self.pump_video(ctx);

        if let Some(t) = self.pending_tap {
            if t.elapsed() >= ms(m::DOUBLE_TAP_MS) {
                self.pending_tap = None;
                if !std::mem::take(&mut self.tap_double_done) {
                    self.hud_visible = !self.hud_visible;
                    self.last_activity = now;
                }
            }
        }
        if self.tap_seek.as_ref().is_some_and(|t| t.at.elapsed() > ms(m::TAP_SEEK_RESET_MS)) {
            self.tap_seek = None;
        }
        let auto_hide = ms(m::auto_hide_ms(self.s.auto_hide_index));
        if self.hud_visible
            && self.playing
            && self.sheet.is_none()
            && self.scrub.is_none()
            && !self.show_quick_tools
            && self.shot_path.is_none()
            && !self.show_url
            && self.last_activity.elapsed() > auto_hide
        {
            self.hud_visible = false;
            self.show_quick_tools = false;
        }

        // A-B repeat and the end of the media.
        let pos = self.clock.pos();
        if let (Some(a), Some(b)) = self.ab {
            if b > a && pos >= b {
                self.seek(a);
                return;
            }
        }
        let dur = self.duration();
        if self.playing && self.waiting_since.is_none() && self.current.is_some() {
            let decoded_out = self.video.is_some()
                && self.video_eof
                && self.pending.is_none()
                && self.frames_since_restart > 0
                && !self.audio.as_ref().is_some_and(|a| a.busy());
            if (dur > 0.0 && pos >= dur - 0.02) || decoded_out {
                self.on_end();
            }
        }
        if let Some(t) = self.sleep_until {
            if now >= t {
                self.sleep_until = None;
                self.sleep_minutes = 0;
                if self.s.sleep_finish_current && self.playing {
                    self.sleep_finish_pending = true;
                    self.toast("Sleep timer: pausing after current video".into());
                } else {
                    self.sleep_finish_pending = false;
                    self.set_playing(false);
                    self.toast("Sleep timer: playback paused".into());
                }
            }
        }
        if self.playing && self.last_resume_save.elapsed() > Duration::from_secs(5) {
            self.save_resume();
            self.last_resume_save = now;
        }
    }

    fn on_end(&mut self) {
        if self.sleep_finish_pending {
            self.sleep_finish_pending = false;
            self.sleep_minutes = 0;
            self.set_playing(false);
            self.ended = true;
            self.hud_visible = true;
            self.toast("Sleep timer: video ended, playback paused".into());
            return;
        }
        if self.is_demo() || self.s.loop_mode == LoopMode::One {
            self.seek(0.0);
            return;
        }
        if self.s.loop_mode == LoopMode::All && self.play_neighbour(1) {
            return;
        }
        if let Some(c) = &self.current {
            let key = c.source.clone();
            self.s.resume.remove(&key);
        }
        self.clock.hold();
        self.clock.base = self.duration();
        if let Some(a) = &self.audio {
            a.pause();
        }
        self.playing = false;
        self.ended = true;
        self.hud_visible = true;
        self.s.save();
    }

    /// Plays the next (+1) or previous (-1) video in the library list.
    fn play_neighbour(&mut self, dir: i32) -> bool {
        let Some(i) = self.neighbour(dir) else { return false };
        let (src, name) = (self.items[i].key.clone(), self.items[i].name.clone());
        self.open_media(src, name);
        true
    }

    /// The library item before (-1) or after (+1) the current one in the visible list.
    fn neighbour(&self, dir: i32) -> Option<usize> {
        let list = self.visible_items();
        if list.is_empty() {
            return None;
        }
        let cur = self.current.as_ref().map(|c| c.source.as_str()).unwrap_or_default();
        let idx = list.iter().position(|&i| self.items[i].key == cur);
        let n = list.len() as i32;
        if self.s.shuffle && list.len() > 1 {
            let nanos = SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .map(|d| d.subsec_nanos() as usize)
                .unwrap_or(1);
            let mut pick = nanos % list.len();
            if Some(pick) == idx {
                pick = (pick + 1) % list.len();
            }
            return Some(list[pick]);
        }
        let next = match idx {
            Some(i) => {
                let j = i as i32 + dir;
                if j < 0 || j >= n {
                    if self.s.loop_mode == LoopMode::All {
                        j.rem_euclid(n)
                    } else {
                        return None;
                    }
                } else {
                    j
                }
            }
            None => 0,
        };
        Some(list[next as usize])
    }

    fn save_resume(&mut self) {
        let Some(c) = &self.current else { return };
        if c.demo {
            return;
        }
        let key = c.source.clone();
        let (pos, dur) = (self.pos(), self.duration());
        if pos > 5.0 && dur > 30.0 && pos < dur - 5.0 {
            self.s.resume.insert(key, pos);
        } else {
            self.s.resume.remove(&key);
        }
    }

    fn mark_ab(&mut self) {
        let p = self.pos();
        self.ab = match self.ab {
            (None, _) => (Some(p), None),
            (Some(a), None) if p > a + 0.2 => (Some(a), Some(p)),
            (Some(a), None) => (Some(p.min(a)), None),
            _ => (None, None),
        };
        let text = match self.ab {
            (Some(a), None) => format!("A set at {} — press again for B", k::fmt_time(a)),
            (Some(a), Some(b)) => format!("Repeating {} – {}", k::fmt_time(a), k::fmt_time(b)),
            _ => "A-B repeat off".into(),
        };
        self.toast(text);
    }

    fn snapshot(&mut self, ctx: &egui::Context) {
        if self.is_demo() || self.shown.is_none() {
            self.snapshot_pending = true;
            ctx.send_viewport_cmd(ViewportCommand::Screenshot(Default::default()));
            return;
        }
        let title = self.current.as_ref().map_or("GX Player".to_string(), |c| c.title.clone());
        let safe: String = title.chars().map(|c| if c.is_alphanumeric() || c == '-' || c == '_' { c } else { '_' }).collect();
        let stamp = SystemTime::now().duration_since(SystemTime::UNIX_EPOCH).map_or(0, |d| d.as_secs());
        let path = media::snapshot_dir().join(format!("{safe}_{}_{stamp}.png", k::fmt_time(self.pos()).replace(':', "-")));
        let result = match &self.shown {
            Some(f) => media::save_png(&path, f.w, f.h, &f.rgba),
            None => return,
        };
        match result {
            Ok(()) => self.toast(format!("Snapshot saved to {}", path.display())),
            Err(e) => self.toast(format!("Couldn't save the snapshot: {e}")),
        }
    }

    fn toggle_fullscreen(&mut self, ctx: &egui::Context) {
        self.fullscreen = !self.fullscreen;
        ctx.send_viewport_cmd(ViewportCommand::Fullscreen(self.fullscreen));
    }

    fn toggle_mini(&mut self, ctx: &egui::Context) {
        self.mini = !self.mini;
        if self.mini {
            self.normal_size = ctx.input(|i| i.viewport().inner_rect.map(|r| r.size()));
            ctx.send_viewport_cmd(ViewportCommand::InnerSize(vec2(560.0, 315.0)));
            ctx.send_viewport_cmd(ViewportCommand::WindowLevel(egui::WindowLevel::AlwaysOnTop));
            self.sheet = None;
        } else {
            ctx.send_viewport_cmd(ViewportCommand::InnerSize(self.normal_size.unwrap_or(vec2(1360.0, 820.0))));
            ctx.send_viewport_cmd(ViewportCommand::WindowLevel(egui::WindowLevel::Normal));
        }
    }

    fn wake(&mut self) {
        self.hud_visible = true;
        self.last_activity = Instant::now();
    }

    pub(crate) fn toast(&mut self, text: String) {
        self.toast = Some((text, Instant::now()));
    }

    fn show_osd(&mut self, icon: Icon, title: &str, value: String, fraction: Option<f32>) {
        self.osd = Some(Osd { icon, title: title.to_string(), value, fraction, at: Instant::now() });
    }

    fn toggle_sheet(&mut self, s: Sheet) {
        self.show_quick_tools = false;
        self.sheet = if self.sheet == Some(s) { None } else { Some(s) };
        self.wake();
    }

    // ---------- input ----------

    fn handle_dropped(&mut self, ctx: &egui::Context) {
        let dropped: Vec<PathBuf> = ctx.input(|i| i.raw.dropped_files.iter().filter_map(|f| f.path.clone()).collect());
        for p in dropped {
            self.open_path(&p);
        }
    }

    fn handle_keys(&mut self, ctx: &egui::Context) {
        if ctx.wants_keyboard_input() {
            return;
        }
        if !self.in_player {
            if ctx.input(|i| i.key_pressed(Key::Escape)) {
                if self.show_sort_menu {
                    self.show_sort_menu = false;
                } else if self.show_url {
                    self.show_url = false;
                } else if self.folder_filter.is_some() {
                    self.folder_filter = None;
                } else if let Some(dir) = self.explorer_dir.clone() {
                    let root = media::path_drive_root(&dir);
                    if dir == root {
                        self.explorer_dir = None;
                    } else {
                        self.explorer_dir = dir.parent().map(Path::to_path_buf);
                    }
                }
            }
            return;
        }
        let keys: Vec<(Key, egui::Modifiers)> = ctx.input(|i| {
            i.events
                .iter()
                .filter_map(|e| match e {
                    egui::Event::Key { key, pressed: true, modifiers, .. } => Some((*key, *modifiers)),
                    _ => None,
                })
                .collect()
        });
        let step = self.s.seek_step;
        for (key, mods) in keys {
            if self.locked && key != Key::L {
                continue;
            }
            match key {
                Key::Space | Key::K => self.toggle_play(),
                Key::ArrowLeft => self.seek_by(if mods.shift { -60.0 } else { -step }),
                Key::ArrowRight => self.seek_by(if mods.shift { 60.0 } else { step }),
                Key::ArrowUp => self.set_volume(self.s.volume_pct + m::VOLUME_STEP_PERCENT),
                Key::ArrowDown => self.set_volume(self.s.volume_pct - m::VOLUME_STEP_PERCENT),
                Key::OpenBracket | Key::Minus => self.set_speed(self.speed - m::SPEED_STEP, true),
                Key::CloseBracket | Key::Plus => self.set_speed(self.speed + m::SPEED_STEP, true),
                Key::Backspace | Key::Equals => self.set_speed(1.0, true),
                Key::Period => self.frame_step(ctx, true),
                Key::Comma => self.frame_step(ctx, false),
                Key::A => self.mark_ab(),
                Key::S => self.snapshot(ctx),
                Key::F | Key::F11 => self.toggle_fullscreen(ctx),
                Key::Escape => {
                    if self.fullscreen {
                        self.toggle_fullscreen(ctx);
                    } else if self.mini {
                        self.toggle_mini(ctx);
                    } else if self.sheet.is_some() {
                        self.sheet = None;
                    } else {
                        self.go_home();
                    }
                }
                Key::M => self.toggle_mute(),
                Key::L => {
                    self.locked = !self.locked;
                    self.wake();
                    let t = if self.locked { "Controls locked — press L to unlock" } else { "Controls unlocked" };
                    self.toast(t.into());
                }
                Key::C => {
                    self.subs_visible = !self.subs_visible;
                    let t = if self.subs_visible { "Subtitles on" } else { "Subtitles off" };
                    self.toast(t.into());
                }
                Key::Z => self.nudge_sub_delay(-0.1),
                Key::X => self.nudge_sub_delay(0.1),
                Key::Q => self.subtitle_scroll(false),
                Key::W => self.subtitle_scroll(true),
                Key::N => {
                    self.play_neighbour(1);
                }
                Key::P => {
                    self.play_neighbour(-1);
                }
                Key::B => self.s.show_library = !self.s.show_library,
                Key::I => self.toggle_sheet(Sheet::Info),
                Key::E => self.toggle_sheet(Sheet::Audio),
                Key::H => {
                    self.s.hw_decode = !self.s.hw_decode;
                    let p = self.pos();
                    self.restart_at(p);
                    let t = if self.s.hw_decode { "Hardware decoding" } else { "Software decoding" };
                    self.toast(t.into());
                }
                Key::Num0
                | Key::Num1
                | Key::Num2
                | Key::Num3
                | Key::Num4
                | Key::Num5
                | Key::Num6
                | Key::Num7
                | Key::Num8
                | Key::Num9 => {
                    let n = key.name().parse::<f64>().unwrap_or(0.0);
                    let d = self.duration();
                    self.seek(d * n / 10.0);
                }
                _ => {}
            }
        }
    }

    pub(crate) fn nudge_sub_delay(&mut self, d: f64) {
        self.sub_delay = ((self.sub_delay + d) * 10.0).round() / 10.0;
        self.toast(format!("Subtitle delay {:+.1} s", self.sub_delay));
    }

    /// MX "subtitle scroll": jump to the previous or next subtitle line.
    pub(crate) fn subtitle_scroll(&mut self, forward: bool) {
        let target = if forward {
            subtitles::next_start_scaled(&self.subs, self.pos(), self.sub_speed, self.sub_delay)
        } else {
            subtitles::prev_start_scaled(&self.subs, self.pos(), self.sub_speed, self.sub_delay)
        };
        if let Some(s) = target {
            self.seek(s);
        }
    }

    pub(crate) fn add_bookmark(&mut self) {
        let Some(cur) = &self.current else { return };
        let p = self.pos();
        let entry = self.s.bookmarks.entry(cur.source.clone()).or_default();
        let label = format!("Scene {} ({})", entry.len() + 1, k::fmt_time(p));
        entry.push(Bookmark { pos: p, label });
        entry.sort_by(|a, b| a.pos.partial_cmp(&b.pos).unwrap_or(std::cmp::Ordering::Equal));
        self.s.save();
        self.toast(format!("Bookmarked {}", k::fmt_time(p)));
    }

    fn handle_canvas_input(&mut self, ctx: &egui::Context, resp: &egui::Response, canvas: Rect) {
        let now = Instant::now();
        let (hover, moved, scroll, mods, press_origin, primary_down) = ctx.input(|i| {
            (
                i.pointer.hover_pos(),
                i.pointer.delta(),
                i.raw_scroll_delta,
                i.modifiers,
                i.pointer.press_origin(),
                i.pointer.primary_down(),
            )
        });
        if resp.hovered() && moved.length_sq() > 0.5 {
            self.wake();
        }
        if resp.hovered() && !self.hud_visible && self.playing {
            ctx.set_cursor_icon(CursorIcon::None);
        }
        if self.locked {
            if resp.clicked() {
                self.hud_visible = !self.hud_visible;
                self.last_activity = now;
            }
            return;
        }

        if resp.hovered() && scroll.y != 0.0 {
            if mods.alt && self.s.has(bits::SUBTITLE_ZOOM) {
                // P5+0x0206: subtitle pinch keeps the text size within 16..60 sp.
                let (lo, hi) = (m::SUB_PINCH_MIN_SP / m::SUB_BASE_SP, m::SUB_PINCH_MAX_SP / m::SUB_BASE_SP);
                self.s.sub_scale = (self.s.sub_scale * (1.0 + scroll.y * 0.002)).clamp(lo, hi);
                let sp = self.s.sub_scale * m::SUB_BASE_SP;
                self.show_osd(Icon::Subs, "Subtitle size", format!("{sp:.0} sp"), None);
            } else if mods.ctrl && (self.s.has(bits::PINCH_ZOOM) || self.s.has(bits::ZOOM_AND_PAN)) {
                self.zoom = m::clamp_zoom(self.zoom * (1.0 + scroll.y * 0.0015));
                self.show_osd(Icon::Zoom, "Zoom", format!("{:.0}%", self.zoom * 100.0), None);
            } else if self.s.has(bits::VOLUME) {
                self.set_volume(self.s.volume_pct + scroll.y / 50.0 * m::VOLUME_STEP_PERCENT);
            }
        }

        // Long press: fast speed while held.
        if resp.is_pointer_button_down_on() && primary_down {
            if self.gesture.press_at.is_none() {
                // P5+0x0a7c: pressing on subtitle text (with subtitle-move on) highlights it.
                let on_text = press_origin.zip(self.sub_rect).is_some_and(|(p, r)| r.contains(p));
                self.gesture.on_sub_text = on_text && self.subs_visible && self.s.has(bits::SUBTITLE_MOVE);
            }
            let started = *self.gesture.press_at.get_or_insert(now);
            let still = press_origin.zip(hover).is_none_or(|(a, b)| (a.distance(b) as f64) < m::TOUCH_SLOP);
            if still
                && !self.gesture.long_fired
                && matches!(self.gesture.mode, GMode::Idle | GMode::Undecided)
                && started.elapsed() >= ms(m::LONG_PRESS_MS)
                && self.s.has(bits::LONG_PRESS_FAST)
                && self.playing
            {
                self.gesture.long_fired = true;
                self.gesture.last_step_x = hover.or(press_origin).map_or(canvas.center().x, |p| p.x);
                self.pending_tap = None;
                self.fast_hold = true;
                self.fast_hold_speed = self.s.fast_speed;
                self.apply_rate(true);
            } else if self.gesture.long_fired {
                // `l3f.b` / `l3f.e`: horizontal drag during long-press steps speed presets.
                if let Some(cur) = hover {
                    let dx = (cur.x - self.gesture.last_step_x) as f64;
                    if dx.abs() >= m::TOUCH_SLOP {
                        let step = if dx > 0.0 { 1 } else { -1 };
                        let next = m::step_long_press_speed(self.fast_hold_speed, step);
                        self.gesture.last_step_x = cur.x;
                        if (next - self.fast_hold_speed).abs() > 1e-6 {
                            self.fast_hold_speed = next;
                            self.apply_rate(false);
                        }
                    }
                }
            }
        }

        if resp.drag_started() {
            let start = press_origin.unwrap_or(canvas.center());
            let start_pos = self.clock.pos();
            let g = &mut self.gesture;
            g.mode = GMode::Undecided;
            g.start = start;
            g.start_pos = start_pos;
            g.start_vol = self.s.volume_pct;
            g.start_bri = self.s.brightness_level;
            g.start_speed = self.speed;
            g.start_pan = self.pan;
            g.start_sub = self.s.sub_bottom;
            g.preview = start_pos;
            g.secondary = resp.dragged_by(egui::PointerButton::Secondary);
            g.pan_only = resp.dragged_by(egui::PointerButton::Middle) || mods.shift;
            let subs_on = self.subs_visible && !self.subs.is_empty();
            g.in_sub_area = subs_on && self.sub_area_top.is_some_and(|top| start.y >= top);
        }
        if resp.dragged() && self.gesture.mode != GMode::Idle && !self.gesture.long_fired {
            let cur = hover.unwrap_or(self.gesture.start);
            let start = self.gesture.start;
            if self.gesture.mode == GMode::Undecided {
                let dir = m::direction(start.x, start.y, cur.x, cur.y, m::TOUCH_SLOP);
                let g = &self.gesture;
                let s = &self.s;
                let mode = if g.pan_only {
                    if s.has(bits::PAN) || s.has(bits::ZOOM_AND_PAN) || self.zoom > 1.0 {
                        GMode::Pan
                    } else {
                        GMode::Undecided
                    }
                } else {
                    match dir {
                        // P5+0x051d: a sideways drag that starts on the subtitles scrolls lines.
                        Direction::Left | Direction::Right
                            if !g.secondary && g.in_sub_area && s.has(bits::SUBTITLE_SCROLL) =>
                        {
                            GMode::SubScroll
                        }
                        Direction::Left | Direction::Right if !g.secondary && s.has(bits::SEEK) => GMode::Seek,
                        Direction::Up | Direction::Down if g.secondary && s.has(bits::SPEED_DRAG) => GMode::Speed,
                        // P5+0x0569: an up/down drag that starts on subtitle text moves it.
                        Direction::Up | Direction::Down if !g.secondary && g.on_sub_text && s.has(bits::SUBTITLE_MOVE) => {
                            GMode::SubMove
                        }
                        Direction::Up | Direction::Down if !g.secondary => {
                            match m::vertical_target(start.x - canvas.left(), canvas.width(), s.gestures) {
                                Some(m::VerticalTarget::Brightness) => GMode::Brightness,
                                Some(m::VerticalTarget::Volume) => GMode::Volume,
                                None => GMode::Undecided,
                            }
                        }
                        _ => GMode::Undecided,
                    }
                };
                self.gesture.mode = mode;
                if mode != GMode::Undecided {
                    self.pending_tap = None;
                }
            }
            let dy_up = start.y - cur.y;
            match self.gesture.mode {
                GMode::Seek => {
                    let delta = m::drag_seek_seconds(cur.x - start.x);
                    let d = self.duration();
                    let preview = (self.gesture.start_pos + delta).clamp(0.0, if d > 0.0 { d } else { f64::MAX });
                    // P5+0x04ae: MX seeks while the finger moves. Restarting FFmpeg costs time,
                    // so real files follow at most every 150 ms; the release seeks exactly.
                    let changed = (preview - self.gesture.preview).abs() > 1e-3;
                    self.gesture.preview = preview;
                    if changed && (self.is_demo() || self.last_live_seek.elapsed() >= ms(150)) {
                        self.last_live_seek = Instant::now();
                        self.seek(preview);
                    }
                    let shown = preview - self.gesture.start_pos;
                    let sign = if shown >= 0.0 { "+" } else { "−" };
                    let frac = if d > 0.0 { Some((preview / d) as f32) } else { None };
                    self.show_osd(
                        if shown >= 0.0 { Icon::Forward } else { Icon::Rewind },
                        &format!("{sign}{}", k::fmt_time(shown.abs())),
                        k::fmt_time(preview),
                        frac,
                    );
                }
                GMode::Volume => {
                    let steps = m::vertical_steps(dy_up, m::VOLUME_STEPS);
                    let mut target = self.gesture.start_vol + steps * m::VOLUME_STEP_PERCENT;
                    // SoundBar.setValue(int, int): dragging across 100% from below stops at 100% and shows the boost hint.
                    if self.gesture.start_vol < 100.0 && target > 100.0 {
                        target = 100.0;
                        if !self.boost_hint_shown {
                            self.boost_hint_shown = true;
                            self.toast("Drag up again for software boost (up to 200%)".into());
                        }
                    }
                    self.set_volume(target);
                }
                GMode::Brightness => {
                    let steps = m::vertical_steps(dy_up, m::BRIGHTNESS_STEPS);
                    self.set_brightness(self.gesture.start_bri + steps);
                }
                GMode::Speed => {
                    let sp = m::speed_drag(self.gesture.start_speed, dy_up);
                    if (sp - self.speed).abs() > 1e-9 {
                        self.set_speed(sp, false);
                    } else {
                        self.show_osd(Icon::Speed, "Speed", format!("{:.2}×", self.speed), None);
                    }
                }
                GMode::Pan => self.pan = self.gesture.start_pan + (cur - start),
                GMode::SubMove => {
                    // P5+0x0381: padding = start + dy (in dp), clamped at 0 below; the top limit
                    // (lhh.A) is read at run time, so 80% of the picture height stands in for it.
                    self.s.sub_bottom = (self.gesture.start_sub + dy_up).clamp(0.0, canvas.height() * 0.8);
                }
                GMode::SubScroll => {
                    let step = m::subtitle_scroll_step(cur.x - start.x);
                    let text = match step {
                        -1 => "Release for the previous line",
                        1 => "Release for the next line",
                        _ => "Swipe 0.6 cm to change line",
                    };
                    self.show_osd(Icon::Subs, "Subtitles", text.into(), None);
                }
                GMode::Idle | GMode::Undecided => {}
            }
        }
        if resp.drag_stopped() {
            match self.gesture.mode {
                GMode::Seek => {
                    let p = self.gesture.preview;
                    self.seek(p);
                }
                GMode::Speed => self.apply_rate(true),
                GMode::Volume | GMode::Brightness | GMode::SubMove => self.s.save(),
                GMode::SubScroll => {
                    let dx = hover.map_or(0.0, |p| p.x - self.gesture.start.x);
                    match m::subtitle_scroll_step(dx) {
                        -1 => self.subtitle_scroll(false),
                        1 => self.subtitle_scroll(true),
                        _ => {}
                    }
                }
                _ => {}
            }
            self.gesture.mode = GMode::Idle;
            self.gesture.on_sub_text = false;
        }

        if resp.clicked() && !self.gesture.long_fired {
            let p = resp.interact_pointer_pos().unwrap_or(canvas.center());
            self.handle_tap(p, canvas, now);
        }

        if !resp.is_pointer_button_down_on() {
            if self.gesture.long_fired {
                self.fast_hold = false;
                self.apply_rate(true);
            }
            self.gesture.press_at = None;
            self.gesture.long_fired = false;
            if self.gesture.mode == GMode::Idle {
                self.gesture.on_sub_text = false;
            }
        }
    }

    fn handle_tap(&mut self, p: Pos2, canvas: Rect, now: Instant) {
        let zone = m::tap_zone(p.x - canvas.left(), canvas.width(), self.s.gestures);
        // P5+0x0902: with no double-tap gesture on, a tap acts at once.
        if self.s.gestures & m::DOUBLE_TAP_BITS == 0 {
            self.hud_visible = !self.hud_visible;
            self.last_activity = now;
            return;
        }
        // P5+0x090c: every tap within 300 ms of the first tap (H3) is a double-tap action;
        // H3 only moves on a fresh single tap, so quick extra taps keep adding.
        if let Some(t) = self.pending_tap {
            if t.elapsed() <= ms(m::DOUBLE_TAP_MS) {
                self.tap_double_done = true;
                // P5+0x0915: double-tap zoom takes priority over the play/seek zones.
                if self.s.has(bits::DOUBLE_TAP_ZOOM) {
                    self.double_tap_zoom(p, canvas);
                    return;
                }
                match zone {
                    Some(TapZone::Rewind) => self.do_tap_seek(false),
                    Some(TapZone::Forward) => self.do_tap_seek(true),
                    Some(TapZone::PlayPause) => self.toggle_play(),
                    None => {}
                }
                return;
            }
        }
        self.pending_tap = Some(now);
        self.tap_double_done = false;
    }

    /// P5+0x091b..0x09b1: zoom back out if zoomed, otherwise show the picture at twice its
    /// fitted size, moved so the tapped point heads to the centre, edges kept on screen.
    fn double_tap_zoom(&mut self, p: Pos2, canvas: Rect) {
        if (self.zoom - 1.0).abs() > 1e-3 || self.pan != Vec2::ZERO {
            self.zoom = 1.0;
            self.pan = Vec2::ZERO;
            self.show_osd(Icon::Zoom, "Zoom", "100%".into(), None);
            return;
        }
        let (z, ppp) = (m::DOUBLE_TAP_ZOOM, 1.0);
        self.zoom = 1.0;
        let fitted = self.video_rect(canvas, self.src_size.x, self.src_size.y, ppp).size() * z;
        let bound = ((fitted - canvas.size()) / 2.0).max(Vec2::ZERO);
        let off = (canvas.center() - p) * z;
        self.pan = vec2(off.x.clamp(-bound.x, bound.x), off.y.clamp(-bound.y, bound.y));
        self.zoom = z;
        self.show_osd(Icon::Zoom, "Zoom", format!("{:.0}%", z * 100.0), None);
    }

    fn do_tap_seek(&mut self, forward: bool) {
        let step = self.s.seek_step;
        let total = match &self.tap_seek {
            Some(t) if t.forward == forward => t.total + step,
            _ => step,
        };
        let p = self.pos();
        self.seek(if forward { p + step } else { p - step });
        self.tap_seek = Some(TapSeek { forward, total, at: Instant::now() });
    }

    // ---------- drawing: home & library ----------

    pub(crate) fn pick_open_file(&mut self) {
        let mut exts: Vec<&str> = media::VIDEO_EXTS.to_vec();
        exts.extend_from_slice(media::AUDIO_EXTS);
        if let Some(p) = rfd::FileDialog::new()
            .add_filter("Videos and music", &exts)
            .add_filter("Subtitles", media::SUB_EXTS)
            .add_filter("All files", &["*"])
            .pick_file()
        {
            self.open_path(&p);
        }
    }

    pub(crate) fn url_dialog_card(&mut self, ui: &mut Ui) {
        if !self.show_url {
            return;
        }
        k::bento_frame().show(ui, |ui| {
            ui.label(RichText::new("Play from a web address").strong().color(k::text()));
            let edit = ui.add(
                egui::TextEdit::singleline(&mut self.url)
                    .hint_text(RichText::new("https://example.com/video.m3u8").color(k::text2()))
                    .desired_width(f32::INFINITY),
            );
            let enter = edit.lost_focus() && ui.input(|i| i.key_pressed(Key::Enter));
            if !self.s.recent_streams.is_empty() {
                let mut picked: Option<String> = None;
                ui.horizontal_wrapped(|ui| {
                    for prev in self.s.recent_streams.iter().take(5) {
                        let label = prev.rsplit('/').next().filter(|s| !s.is_empty()).unwrap_or(prev.as_str());
                        if k::chip(ui, label, false).clicked() {
                            picked = Some(prev.clone());
                        }
                    }
                });
                if let Some(p) = picked {
                    self.url = p;
                }
            }
            ui.horizontal(|ui| {
                if (k::chip(ui, "Play", true).clicked() || enter) && !self.url.trim().is_empty() {
                    let u = self.url.trim().to_string();
                    self.s.recent_streams.retain(|x| x != &u);
                    self.s.recent_streams.insert(0, u.clone());
                    self.s.recent_streams.truncate(12);
                    self.s.save();
                    let title = u.rsplit('/').next().unwrap_or("Stream").to_string();
                    self.show_url = false;
                    self.open_media(u, title);
                }
                if k::chip(ui, "Cancel", false).clicked() {
                    self.show_url = false;
                }
            });
        });
    }

    pub(crate) fn request_item_meta(&mut self, idx: usize) {
        if !self.items[idx].requested {
            if let Some(tx) = &self.work_tx {
                let _ = tx.send(self.items[idx].path.clone());
            }
            self.items[idx].requested = true;
        }
    }

    pub(crate) fn set_sort_mode(&mut self, mode: SortMode) {
        self.s.sort = mode;
        self.sort_items();
        self.s.save();
    }

    pub(crate) fn toggle_sort_dir(&mut self) {
        self.s.sort_desc = !self.s.sort_desc;
        self.sort_items();
        self.s.save();
    }

    pub(crate) fn go_explorer_dir(&mut self, dir: Option<PathBuf>) {
        self.explorer_dir = dir;
        self.s.home_view = HomeViewTab::Explorer;
        self.flat_limit = 240;
    }

    fn library_ui(&mut self, ui: &mut Ui) {
        ui.horizontal(|ui| {
            ui.label(RichText::new("Library").size(22.0).family(k::semibold()).color(k::text()));
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                if k::icon_button(ui, Icon::Plus, 30.0, false, "Add a folder to the library").clicked() {
                    if let Some(dir) = rfd::FileDialog::new().pick_folder() {
                        self.open_path(&dir);
                    }
                }
                let spin = if self.scan_rx.is_some() && !self.s.reduce_motion {
                    (ui.input(|i| i.time) as f32 * 5.0) % (2.0 * std::f32::consts::PI)
                } else {
                    -1.0
                };
                if k::icon_button_live(ui, Icon::Refresh, 30.0, self.scan_rx.is_some(), "Scan again", spin).clicked() {
                    self.rescan();
                }
            });
        });
        let folders = self.folder_summaries();
        let n = self.items.len();
        ui.horizontal(|ui| {
            ui.spacing_mut().item_spacing.x = 4.0;
            let meta_w = (ui.available_width() - 96.0).max(80.0);
            ui.allocate_ui_with_layout(vec2(meta_w, 24.0), Layout::left_to_right(Align::Center), |ui| {
                ui.add(
                    egui::Label::new(
                        RichText::new(format!("{n} videos · {} folders", folders.len()))
                            .size(11.5)
                            .monospace()
                            .color(k::text3()),
                    )
                    .truncate(),
                );
            });
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                let dir_glyph = if self.s.sort_desc { "↓" } else { "↑" };
                if k::chip(ui, dir_glyph, self.s.sort_desc).on_hover_text("Flip sort direction").clicked() {
                    self.s.sort_desc = !self.s.sort_desc;
                    self.sort_items();
                    self.s.save();
                }
                if k::chip(ui, self.s.sort.label(), false).on_hover_text("Change the sort order").clicked() {
                    self.s.sort = self.s.sort.next();
                    self.sort_items();
                    self.s.save();
                }
            });
        });
        ui.add_space(10.0);

        let btn_w = ((ui.available_width() - 8.0) * 0.5).floor();
        ui.horizontal(|ui| {
            ui.spacing_mut().item_spacing.x = 8.0;
            if k::pill_button(ui, Some(Icon::Folder), "Open File", true).clicked() {
                self.pick_open_file();
            }
            if k::pill_button(ui, Some(Icon::Link), "Stream URL", false).clicked() {
                self.show_url = !self.show_url;
            }
            let _ = btn_w;
        });
        self.url_dialog_card(ui);
        if self.tools.is_none() {
            k::bento_frame().show(ui, |ui| {
                ui.label(RichText::new("Video engine not found").strong().color(k::text()));
                ui.label(
                    RichText::new(
                        "Install FFmpeg (for example: winget install Gyan.FFmpeg) to play your own files. The demo works without it.",
                    )
                    .color(k::text2()),
                );
            });
        }
        ui.add_space(8.0);

        let folders_label = format!("Folders ({})", folders.len());
        let all_label = format!("Videos ({n})");
        if let Some(next_tab) = k::segmented_tabs(
            ui,
            Id::new("player-lib-tabs"),
            self.folders_tab,
            &[(true, folders_label.as_str()), (false, all_label.as_str())],
            34.0,
        ) {
            self.folders_tab = next_tab;
        }
        if !self.folders_tab {
            ui.add(
                egui::TextEdit::singleline(&mut self.search)
                    .hint_text(RichText::new("Search videos").color(k::text2()))
                    .desired_width(f32::INFINITY)
                    .margin(vec2(10.0, 6.0)),
            );
            if let Some(f) = self.folder_filter.clone() {
                ui.horizontal(|ui| {
                    let name = f.file_name().map(|n| n.to_string_lossy().to_string()).unwrap_or_default();
                    ui.label(RichText::new(format!("In {name}")).color(k::text2()));
                    if k::chip(ui, "Show all", false).clicked() {
                        self.folder_filter = None;
                    }
                });
            }
        }
        ui.add_space(4.0);

        let cur = self.current.as_ref().map(|c| c.source.clone()).unwrap_or_default();
        egui::ScrollArea::vertical().id_salt("library").auto_shrink([false, false]).show(ui, |ui| {
            if self.folders_tab {
                for f in &folders {
                    let meta = format!("{} video{}", f.count, if f.count == 1 { "" } else { "s" });
                    if folder_row(ui, &f.name, &meta).clicked() {
                        self.folder_filter = Some(f.path.clone());
                        self.folders_tab = false;
                    }
                }
                ui.add_space(8.0);
                k::section(ui, "Scanned locations");
                let mut remove: Option<PathBuf> = None;
                for f in &self.s.folders {
                    ui.horizontal(|ui| {
                        ui.label(RichText::new(k::ellipsize(&f.display().to_string(), 34)).color(k::text2()));
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            if k::icon_button(ui, Icon::Close, 24.0, false, "Stop scanning this folder").clicked() {
                                remove = Some(f.clone());
                            }
                        });
                    });
                }
                if let Some(r) = remove {
                    self.s.folders.retain(|f| *f != r);
                    self.s.save();
                    self.rescan();
                }
            } else {
        let mut open: Option<(String, String)> = None;
                let elapsed = self.lib_shown_at.elapsed().as_secs_f32();
                let reduce = self.s.reduce_motion;
                let row_alpha = |idx: usize| -> f32 {
                    if reduce {
                        1.0
                    } else {
                        let delay = (idx.min(12) as f32) * 0.03;
                        k::ease_out(((elapsed - delay) / 0.22).clamp(0.0, 1.0))
                    }
                };
                ui.scope(|ui| {
                    ui.multiply_opacity(row_alpha(0));
                    if media_row(ui, demo::TITLE, "01:00", Some("720p"), true, None, 0.0, cur == demo::SOURCE).clicked() {
                        open = Some((demo::SOURCE.into(), demo::TITLE.into()));
                    }
                });
                let list = self.visible_items();
                if list.is_empty() && self.scan_rx.is_none() {
                    ui.add_space(10.0);
                    ui.label(
                        RichText::new("No videos found yet. Open a file, add a folder with +, or drop videos onto the window.")
                            .color(k::text2()),
                    );
                }
                for (row_i, idx) in list.into_iter().enumerate() {
                    if !self.items[idx].requested {
                        if let Some(tx) = &self.work_tx {
                            let _ = tx.send(self.items[idx].path.clone());
                        }
                        self.items[idx].requested = true;
                    }
                    let it = &self.items[idx];
                    let dur = it.info.as_ref().map_or(0.0, |i| i.duration);
                    let meta = if dur > 0.0 {
                        format!("{}  •  {}", k::fmt_time(dur), k::fmt_size(it.size))
                    } else {
                        k::fmt_size(it.size)
                    };
                    let res = it.info.as_ref().and_then(|i| i.resolution_label());
                    let cc = it.has_subs || it.info.as_ref().is_some_and(|i| !i.subtitles.is_empty());
                    let progress = self.s.resume.get(&it.key).map_or(0.0, |p| if dur > 0.0 { (p / dur) as f32 } else { 0.0 });
                    ui.scope(|ui| {
                        ui.multiply_opacity(row_alpha(row_i + 1));
                        if media_row(ui, &it.name, &meta, res.as_deref(), cc, it.thumb.as_ref(), progress, it.key == cur).clicked() {
                            open = Some((it.key.clone(), it.name.clone()));
                        }
                    });
                }
                if let Some((src, name)) = open {
                    if src == demo::SOURCE {
                        self.open_demo();
                    } else {
                        self.open_media(src, name);
                    }
                }
            }
        });
    }

    // ---------- drawing: player ----------

    fn player_ui(&mut self, ui: &mut Ui) {
        let canvas = ui.max_rect();
        self.canvas = canvas;
        let resp = ui.interact(canvas, Id::new("video-canvas"), Sense::click_and_drag());
        let painter = ui.painter_at(canvas);
        painter.rect_filled(canvas, 0.0, Color32::BLACK);
        let pos = self.scrub.unwrap_or_else(|| self.pos());
        let demo = self.is_demo();
        let (sw, sh) = if demo {
            (demo::WIDTH, demo::HEIGHT)
        } else if let Some(f) = &self.shown {
            (f.w as f32, f.h as f32)
        } else {
            (1280.0, 720.0)
        };
        self.src_size = vec2(sw, sh);
        let rect = self.video_rect(canvas, sw, sh, ui.ctx().pixels_per_point());
        if demo {
            let ph = ((pos * 0.16).sin() * 0.5 + 0.5) as f32;
            self.ambient_target = [18.0 + 6.0 * ph, 18.0 + 6.0 * ph, 20.0 + 6.0 * ph];
        }
        self.paint_ambient(&painter, canvas, rect, ui.ctx());
        let clipped = painter.with_clip_rect(canvas.intersect(rect));
        if self.video_off || (!demo && self.info().is_some_and(|i| i.width == 0)) {
            paint_audio_only(&painter, canvas, self.current.as_ref().map_or("", |c| c.title.as_str()), pos);
        } else if demo {
            demo::paint(&clipped, rect, pos);
        } else if let Some(tex) = &self.tex {
            clipped.image(tex.id(), rect, Rect::from_min_max(pos2(0.0, 0.0), pos2(1.0, 1.0)), Color32::WHITE);
        }

        let b = m::brightness_curve(self.s.brightness_level.round(), m::BRIGHTNESS_STEPS, m::BRIGHTNESS_MIN);
        if b < 0.999 {
            painter.rect_filled(canvas, 0.0, Color32::from_black_alpha(((1.0 - b) * 255.0) as u8));
        }
        (self.sub_rect, self.sub_area_top) = self.paint_subtitles(&painter, canvas, pos);
        self.paint_badges(&painter, canvas);
        self.paint_player_jam_overlay(ui);

        if self.waiting_since.is_some_and(|t| t.elapsed() > ms(350)) {
            let r = Rect::from_center_size(canvas.center(), vec2(44.0, 44.0));
            ui.put(r, egui::Spinner::new().size(44.0).color(Color32::WHITE));
        }
        self.handle_canvas_input(ui.ctx(), &resp, canvas);
    }

    /// "Ambient light": the picture's average colour spills softly into the black bars around
    /// it, easing between scenes so it never flickers.
    fn paint_ambient(&mut self, painter: &egui::Painter, canvas: Rect, video: Rect, ctx: &egui::Context) {
        if !self.s.ambient_light || (self.tex.is_none() && !self.is_demo()) {
            return;
        }
        let dt = ctx.input(|i| i.stable_dt).min(0.1);
        let k_ease = 1.0 - (-dt * 2.5).exp();
        for c in 0..3 {
            self.ambient[c] += (self.ambient_target[c] - self.ambient[c]) * k_ease;
        }
        let [r, g, b] = self.ambient.map(|v| v.clamp(0.0, 255.0) as u8);
        for (grow, alpha) in [(18.0, 46u8), (46.0, 30), (90.0, 18), (150.0, 10), (230.0, 5)] {
            let rr = video.expand(grow).intersect(canvas.expand(40.0));
            painter.rect_filled(rr, grow + 20.0, Color32::from_rgba_unmultiplied(r, g, b, alpha));
        }
    }

    fn video_rect(&self, canvas: Rect, w: f32, h: f32, ppp: f32) -> Rect {
        let area = canvas.size();
        let fit = |a: f32| if area.x / area.y > a { vec2(area.y * a, area.y) } else { vec2(area.x, area.x / a) };
        let src = w / h.max(1.0);
        let size = match self.aspect {
            Aspect::Fit => fit(src),
            Aspect::Fill => {
                if area.x / area.y > src {
                    vec2(area.x, area.x / src)
                } else {
                    vec2(area.y * src, area.y)
                }
            }
            Aspect::Stretch => area,
            Aspect::R16x9 => fit(16.0 / 9.0),
            Aspect::R4x3 => fit(4.0 / 3.0),
            Aspect::Original => {
                let (ow, oh) = self.info().map_or((w, h), |i| (i.width as f32, i.height as f32));
                vec2(ow, oh) / ppp
            }
        };
        Rect::from_center_size(canvas.center() + self.pan, size * self.zoom)
    }

    /// Draws the active subtitle lines; returns the text's box and the top of the subtitle area
    /// (two lines high when nothing is showing, like MX's SubView).
    fn paint_subtitles(&self, painter: &egui::Painter, canvas: Rect, pos: f64) -> (Option<Rect>, Option<f32>) {
        if !self.subs_visible || self.subs.is_empty() {
            return (None, None);
        }
        let size = (m::SUB_BASE_SP * self.s.sub_scale * 1.5).clamp(8.0, 160.0);
        let lift = if self.hud_visible && !self.locked { 168.0 } else { 30.0 };
        let bottom = canvas.bottom() - lift - self.s.sub_bottom;
        let empty_top = bottom - size * 2.6;
        let text: Vec<&str> = subtitles::active_scaled(&self.subs, pos, self.sub_speed, self.sub_delay)
            .map(|c| c.text.as_str())
            .collect();
        if text.is_empty() {
            return (None, Some(empty_top));
        }
        let font = FontId::proportional(size);
        let [r, g, b] = self.s.sub_color;
        let color = Color32::from_rgb(r, g, b);
        let wrap = canvas.width() * 0.86;
        let lines: Vec<String> = text.join("\n").lines().map(str::to_string).collect();
        let galleys: Vec<_> = lines.iter().map(|l| (painter.layout(l.clone(), font.clone(), color, wrap), l)).collect();
        let total_h: f32 = galleys.iter().map(|(g, _)| g.size().y).sum();
        let max_w = galleys.iter().map(|(g, _)| g.size().x).fold(0.0, f32::max);
        let x_for = |w: f32| match self.s.sub_alignment {
            1 => canvas.left() + canvas.width() * 0.07,
            5 => canvas.right() - canvas.width() * 0.07 - w,
            _ => canvas.center().x - w / 2.0,
        };
        let text_rect = Rect::from_min_size(pos2(x_for(max_w), bottom - total_h), vec2(max_w, total_h)).expand2(vec2(16.0, 8.0));
        if self.gesture.on_sub_text {
            let [_, r, g, b] = m::SUBTITLE_PRESS_ARGB.to_be_bytes();
            let a = (m::SUBTITLE_PRESS_ARGB >> 24) as u8;
            painter.rect_filled(text_rect, 12.0, Color32::from_rgba_unmultiplied(r, g, b, a));
        } else if self.s.sub_background {
            painter.rect_filled(text_rect, 12.0, Color32::from_black_alpha(165));
        }
        let outline = (self.s.sub_border * 10.0).clamp(0.0, 8.0);
        let mut y = bottom - total_h;
        for (g, line) in galleys {
            let top_left = pos2(x_for(g.size().x), y);
            if outline > 0.3 {
                let dark = painter.layout(line.clone(), font.clone(), Color32::BLACK, wrap);
                for i in 0..8 {
                    let a = i as f32 * std::f32::consts::PI / 4.0;
                    painter.galley(top_left + vec2(a.cos(), a.sin()) * outline, dark.clone(), Color32::BLACK);
                }
            }
            y += g.size().y;
            painter.galley(top_left, g, color);
        }
        (Some(text_rect), Some(text_rect.top().min(empty_top)))
    }

    fn paint_badges(&self, painter: &egui::Painter, canvas: Rect) {
        if let Some(ts) = &self.tap_seek {
            let fade = 1.0 - (ts.at.elapsed().as_secs_f32() / (m::TAP_SEEK_RESET_MS as f32 / 1000.0)).clamp(0.0, 1.0);
            let cx = if ts.forward { canvas.right() - canvas.width() / 6.0 } else { canvas.left() + canvas.width() / 6.0 };
            let c = pos2(cx, canvas.center().y);
            painter.circle_filled(c, canvas.height() * 0.22, Color32::from_white_alpha((36.0 * fade) as u8));
            let icon = Rect::from_center_size(c - vec2(0.0, 18.0), vec2(34.0, 34.0));
            let col = Color32::WHITE.gamma_multiply(fade);
            k::paint_icon(painter, if ts.forward { Icon::Forward } else { Icon::Rewind }, icon, col);
            let label = format!("{} {} s", if ts.forward { "+" } else { "−" }, ts.total);
            painter.text(c + vec2(0.0, 22.0), Align2::CENTER_CENTER, label, FontId::proportional(18.0), col);
        }
        if self.fast_hold {
            let r = Rect::from_center_size(pos2(canvas.center().x, canvas.top() + 104.0), vec2(158.0, 38.0));
            painter.rect_filled(r, 19.0, k::CINEMA_GLASS);
            painter.rect_stroke(r, 19.0, Stroke::new(1.0_f32, k::CINEMA_BORDER_SUBTLE), StrokeKind::Inside);
            let label = format!("{:.2}×  ▶▶", self.fast_hold_speed);
            painter.text(r.center(), Align2::CENTER_CENTER, label, FontId::proportional(17.0), k::CINEMA_INK);
        }
        if self.tools.is_none() && !self.is_demo() {
            let msg = "Install FFmpeg to play this file";
            painter.text(canvas.center(), Align2::CENTER_CENTER, msg, FontId::proportional(18.0), k::CINEMA_INK2);
        }
    }

    // ---------- drawing: floating controls ----------

    fn overlays(&mut self, ctx: &egui::Context) {
        let cv = self.canvas;
        let reduce = self.s.reduce_motion;
        let show_hud = (self.hud_visible || !self.playing) && !self.locked;
        // Spring-driven HUD visibility (critically damped, zero overshoot)
        let hud = k::spring_bool(ctx, Id::new("hud-spring"), show_hud, 0.26, 1.0, reduce).clamp(0.0, 1.0);
        if hud > 0.01 {
            // Cinema protective edge scrims so monochrome controls stay legible over bright scenes
            let scrim_painter = ctx.layer_painter(egui::LayerId::new(egui::Order::Middle, Id::new("cinema-scrim")));
            let top_scrim = Rect::from_min_size(cv.min, vec2(cv.width(), 120.0));
            let bot_scrim = Rect::from_min_size(pos2(cv.left(), cv.bottom() - 170.0), vec2(cv.width(), 170.0));
            k::paint_vertical_scrim(&scrim_painter, top_scrim, true, (150.0 * hud) as u8);
            k::paint_vertical_scrim(&scrim_painter, bot_scrim, false, (185.0 * hud) as u8);

            let top_w = (cv.width() - 32.0).max(260.0);
            let dock_w = (cv.width() - 40.0).clamp(300.0, 880.0);
            let slide = if reduce { 0.0 } else { (1.0 - hud) * 18.0 };
            egui::Area::new(Id::new("top-bar"))
                .order(egui::Order::Foreground)
                .interactable(show_hud)
                .fixed_pos(pos2(cv.left() + 16.0, cv.top() + 12.0 - slide))
                .show(ctx, |ui| {
                    ui.multiply_opacity(hud);
                    self.top_bar(ui, top_w)
                });
            if self.show_quick_tools {
                egui::Area::new(Id::new("quick-tools-scrim"))
                    .order(egui::Order::Middle)
                    .fixed_pos(cv.min)
                    .show(ctx, |ui| {
                        let (_, r) = ui.allocate_exact_size(cv.size(), Sense::click());
                        ui.painter().rect_filled(cv, 0.0, Color32::from_black_alpha((112.0 * hud) as u8));
                        if r.clicked() {
                            self.show_quick_tools = false;
                        }
                    });
                egui::Area::new(Id::new("shortcuts-bar"))
                    .order(egui::Order::Foreground)
                    .interactable(show_hud)
                    .pivot(Align2::RIGHT_TOP)
                    .fixed_pos(pos2(cv.right() - 16.0, cv.top() + 72.0 - slide))
                    .show(ctx, |ui| {
                        ui.multiply_opacity(hud);
                        self.shortcuts_bar(ui, 336.0_f32.min((cv.width() - 32.0).max(240.0)));
                    });
            }
            egui::Area::new(Id::new("bottom-bar"))
                .order(egui::Order::Foreground)
                .interactable(show_hud)
                .pivot(Align2::CENTER_BOTTOM)
                .fixed_pos(pos2(cv.center().x, cv.bottom() - 16.0 + slide))
                .show(ctx, |ui| {
                    ui.multiply_opacity(hud);
                    self.bottom_bar(ui, dock_w)
                });
        }
        self.up_next_card(ctx, cv, hud);
        if self.locked && self.hud_visible {
            egui::Area::new(Id::new("lock"))
                .order(egui::Order::Foreground)
                .pivot(Align2::LEFT_CENTER)
                .fixed_pos(pos2(cv.left() + 24.0, cv.center().y))
                .show(ctx, |ui| {
                    k::cinema_glass_frame().corner_radius(30.0).inner_margin(Margin::same(6)).show(ui, |ui| {
                        if k::cinema_icon_button(ui, Icon::Lock, 48.0, true, "Unlock the controls (L)").clicked() {
                            self.locked = false;
                            self.wake();
                        }
                    });
                });
        }
        // Inspector: dock cleanly as right SidePanel on standard desktop widths so video & bottom dock never collide;
        // fall back to floating overlay sheet only in fullscreen/mini/narrow windows.
        let win_w = ctx.input(|i| i.viewport().inner_rect).map_or(1360.0, |r| r.width());
        let dock_inspector = win_w >= 860.0 && !self.fullscreen && !self.mini;
        if let Some(s) = self.sheet {
            self.last_sheet = s;
        }
        let open = self.sheet.is_some() && !self.locked;
        let raw = k::spring_bool(ctx, Id::new("sheet-spring"), open, 0.28, 0.90, reduce);
        let alpha = raw.clamp(0.0, 1.0);
        if alpha > 0.01 && !dock_inspector {
            if open {
                egui::Area::new(Id::new("sheet-scrim"))
                    .order(egui::Order::Middle)
                    .fixed_pos(cv.min)
                    .show(ctx, |ui| {
                        let (_, r) = ui.allocate_exact_size(cv.size(), Sense::click());
                        ui.painter().rect_filled(cv, 0.0, Color32::from_black_alpha((96.0 * alpha) as u8));
                        if r.clicked() {
                            self.sheet = None;
                        }
                    });
            }
            let sheet = self.last_sheet;
            let offset_x = if reduce { 0.0 } else { (1.0 - raw) * 72.0 };
            let sheet_top = cv.top() + 72.0;
            let sheet_h = (cv.bottom() - 134.0 - sheet_top).max(220.0);
            egui::Area::new(Id::new("sheet"))
                .order(egui::Order::Foreground)
                .interactable(open)
                .default_size(vec2(396.0, sheet_h))
                .pivot(Align2::RIGHT_TOP)
                .fixed_pos(pos2(cv.right() - 16.0 + offset_x, sheet_top))
                .show(ctx, |ui| {
                    ui.multiply_opacity(alpha);
                    self.inspector_ui(ui, sheet, sheet_h, false)
                });
        }
        if let Some(o) = &self.osd {
            let age = o.at.elapsed().as_secs_f32();
            if age < 0.9 {
                let appear = if self.s.reduce_motion { 1.0 } else { k::ease_back((age / 0.18).min(1.0)) };
                let alpha = ((0.9 - age) / 0.25).clamp(0.0, 1.0);
                let phase = match o.icon {
                    Icon::Volume => self.s.volume_pct / 100.0,
                    Icon::Speed => self.speed as f32,
                    _ => -1.0,
                };
                egui::Area::new(Id::new("osd"))
                    .order(egui::Order::Tooltip)
                    .interactable(false)
                    .pivot(Align2::CENTER_CENTER)
                    .fixed_pos(cv.center())
                    .show(ctx, |ui| {
                        ui.multiply_opacity(alpha);
                        let scale = 0.92 + 0.08 * appear;
                        k::cinema_glass_frame().corner_radius(24.0).inner_margin(Margin::symmetric(28, 18)).show(ui, |ui| {
                            ui.set_min_width(204.0 * scale);
                            ui.vertical_centered(|ui| {
                                let (r, _) = ui.allocate_exact_size(vec2(34.0, 34.0) * scale, Sense::hover());
                                k::paint_icon_live(ui.painter(), o.icon, r, k::CINEMA_INK, phase);
                                ui.label(RichText::new(&o.title).size(14.5).color(k::CINEMA_INK2));
                                if !o.value.is_empty() {
                                    ui.label(RichText::new(&o.value).size(28.0 * scale).family(k::semibold()).color(k::CINEMA_INK));
                                }
                                if let Some(f) = o.fraction {
                                    let (r, _) = ui.allocate_exact_size(vec2(180.0, 6.0), Sense::hover());
                                    ui.painter().rect_filled(r, 3.0, Color32::from_white_alpha(40));
                                    let shown = k::spring_f32(ui.ctx(), Id::new("osd-bar-spring"), f.clamp(0.0, 1.0), 0.16, 1.0, reduce);
                                    let filled = Rect::from_min_size(r.min, vec2(r.width() * shown.clamp(0.0, 1.0), r.height()));
                                    ui.painter().rect_filled(filled, 3.0, k::CINEMA_INK);
                                }
                            });
                        });
                    });
            }
        }
        if let Some((text, at)) = &self.toast {
            let age = at.elapsed().as_secs_f32();
            if age < 2.6 {
                // Rises into place, then sinks and fades.
                let t_in = k::ease_out((age / 0.25).min(1.0));
                let alpha = (t_in * ((2.6 - age) / 0.3).clamp(0.0, 1.0)).clamp(0.0, 1.0);
                let rise = if self.s.reduce_motion { 0.0 } else { (1.0 - t_in) * 18.0 };
                let toast_y = if hud > 0.5 { cv.bottom() - 148.0 } else { cv.bottom() - 48.0 };
                egui::Area::new(Id::new("toast"))
                    .order(egui::Order::Tooltip)
                    .interactable(false)
                    .pivot(Align2::CENTER_BOTTOM)
                    .fixed_pos(pos2(cv.center().x, toast_y + rise))
                    .show(ctx, |ui| {
                        ui.multiply_opacity(alpha);
                        k::cinema_glass_frame().corner_radius(20.0).inner_margin(Margin::symmetric(18, 10)).show(ui, |ui| {
                            ui.label(RichText::new(text).size(14.5).color(k::CINEMA_INK));
                        });
                    });
            }
        }
    }

    /// "Up next": in the last 10 seconds of a file, a card offers the next video.
    fn up_next_card(&mut self, ctx: &egui::Context, cv: Rect, hud: f32) {
        if self.is_demo() || !self.playing || self.s.loop_mode == LoopMode::One {
            return;
        }
        let (dur, pos) = (self.duration(), self.pos());
        let Some(next) = self.neighbour(1) else { return };
        let show = dur > 30.0 && dur - pos < 10.0;
        let t = k::ease_out(ctx.animate_bool_with_time(Id::new("upnext-anim"), show, 0.3));
        if t < 0.01 {
            return;
        }
        let (src, name) = (self.items[next].key.clone(), self.items[next].name.clone());
        let thumb = self.items[next].thumb.clone();
        let left = (dur - pos).max(0.0).ceil();
        let lift = if hud > 0.5 { 150.0 } else { 24.0 };
        let mut go = false;
        egui::Area::new(Id::new("up-next"))
            .order(egui::Order::Foreground)
            .pivot(Align2::RIGHT_BOTTOM)
            .fixed_pos(pos2(cv.right() - 20.0 + (1.0 - t) * 40.0, cv.bottom() - lift))
            .show(ctx, |ui| {
                ui.multiply_opacity(t);
                k::cinema_glass_frame().corner_radius(20.0).inner_margin(Margin::same(12)).show(ui, |ui| {
                    ui.horizontal(|ui| {
                        let (r, _) = ui.allocate_exact_size(vec2(96.0, 54.0), Sense::hover());
                        match &thumb {
                            Some(tex) => {
                                ui.painter().image(tex.id(), r, Rect::from_min_max(pos2(0.0, 0.0), pos2(1.0, 1.0)), Color32::WHITE);
                            }
                            None => {
                                ui.painter().rect_filled(r, 10.0, Color32::from_rgb(24, 24, 26));
                            }
                        }
                        ui.vertical(|ui| {
                            ui.label(RichText::new(format!("Up next in {left:.0} s")).size(12.0).color(k::CINEMA_INK2));
                            ui.label(RichText::new(k::ellipsize(&name, 26)).size(15.0).family(k::semibold()).color(k::CINEMA_INK));
                            go = k::cinema_chip(ui, "Play now", true).clicked();
                        });
                    });
                });
            });
        if go {
            self.open_media(src, name);
        }
    }

    fn shortcuts_bar(&mut self, ui: &mut Ui, width: f32) {
        let resp = k::cinema_glass_frame().corner_radius(20.0).inner_margin(Margin::same(14)).show(ui, |ui| {
            ui.set_width((width - 28.0).max(240.0));
            ui.vertical(|ui| {
                ui.spacing_mut().item_spacing.y = 7.0;
                ui.horizontal(|ui| {
                    ui.label(RichText::new("PLAYER CONTROLS").size(10.5).monospace().color(k::CINEMA_INK2));
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        ui.spacing_mut().item_spacing.x = 5.0;
                        if k::cinema_chip(ui, "Settings", false).on_hover_text("Open organized Player Settings").clicked() {
                            self.show_quick_tools = false;
                            self.sheet = Some(Sheet::Settings);
                        }
                        if k::cinema_chip(ui, "+1f", false).on_hover_text("Next frame (.)").clicked() {
                            self.frame_step(ui.ctx(), true);
                        }
                        if k::cinema_chip(ui, "-1f", false).on_hover_text("Previous frame (,)").clicked() {
                            self.frame_step(ui.ctx(), false);
                        }
                    });
                });

                let (d1, _) = ui.allocate_exact_size(vec2(ui.available_width(), 1.0), Sense::hover());
                ui.painter().hline(d1.x_range(), d1.center().y, Stroke::new(1.0_f32, k::CINEMA_BORDER_SUBTLE));

                ui.label(RichText::new("PLAYBACK").size(9.5).monospace().color(k::CINEMA_INK2));
                ui.horizontal_wrapped(|ui| {
                    ui.spacing_mut().item_spacing = vec2(6.0, 6.0);
                    if k::cinema_chip(ui, if self.muted { "Unmute" } else { "Mute" }, self.muted).clicked() {
                        self.toggle_mute();
                    }
                    let ab = match self.ab {
                        (Some(_), Some(_)) => "A-B ✓",
                        (Some(_), None) => "A → B",
                        _ => "A-B",
                    };
                    if k::cinema_chip(ui, ab, self.ab.0.is_some()).on_hover_text("A-B repeat (A)").clicked() {
                        self.mark_ab();
                    }
                    if k::cinema_chip(ui, self.s.loop_mode.label(), self.s.loop_mode != LoopMode::Off).clicked() {
                        self.s.loop_mode = self.s.loop_mode.next();
                        self.s.save();
                    }
                    if k::cinema_chip(ui, "Shuffle", self.s.shuffle).clicked() {
                        self.s.shuffle = !self.s.shuffle;
                        self.s.save();
                    }
                });

                ui.label(RichText::new("PICTURE & AUDIO").size(9.5).monospace().color(k::CINEMA_INK2));
                ui.horizontal_wrapped(|ui| {
                    ui.spacing_mut().item_spacing = vec2(6.0, 6.0);
                    if k::cinema_chip(ui, "Night", self.s.night_mode).clicked() {
                        self.s.night_mode = !self.s.night_mode;
                        self.s.save();
                        self.restart_audio();
                    }
                    let rot_lbl = if self.tune.rotate != 0 { format!("Rotate {}°", self.tune.rotate) } else { "Rotate".into() };
                    if k::cinema_chip(ui, &rot_lbl, self.tune.rotate != 0).clicked() {
                        self.tune.rotate = (self.tune.rotate + 90) % 360;
                        let p = self.pos();
                        self.restart_at(p);
                    }
                    if k::cinema_chip(ui, "Mirror", self.tune.mirror).clicked() {
                        self.tune.mirror = !self.tune.mirror;
                        let p = self.pos();
                        self.restart_at(p);
                    }
                    if k::cinema_chip(ui, "Flip V", self.tune.flip).clicked() {
                        self.tune.flip = !self.tune.flip;
                        let p = self.pos();
                        self.restart_at(p);
                    }
                    if k::cinema_chip(ui, if self.video_off { "Video On" } else { "Audio Only" }, self.video_off).clicked() {
                        self.video_off = !self.video_off;
                        let p = self.pos();
                        self.restart_at(p);
                    }
                });

                let (d1, _) = ui.allocate_exact_size(vec2(ui.available_width(), 1.0), Sense::hover());
                ui.painter().hline(d1.x_range(), d1.center().y, Stroke::new(1.0_f32, k::CINEMA_BORDER_SUBTLE));

                ui.label(RichText::new("VIEW & CAPTURE").size(9.5).monospace().color(k::CINEMA_INK2));
                ui.horizontal_wrapped(|ui| {
                    ui.spacing_mut().item_spacing = vec2(6.0, 6.0);
                    if k::cinema_chip(ui, "Info", self.sheet == Some(Sheet::Info)).clicked() {
                        self.toggle_sheet(Sheet::Info);
                    }
                    if k::cinema_chip(ui, "Mini", self.mini).clicked() {
                        self.toggle_mini(ui.ctx());
                        self.show_quick_tools = false;
                    }
                    if k::cinema_chip(ui, "+Bookmark", false).clicked() {
                        self.add_bookmark();
                        self.show_quick_tools = false;
                    }
                    if k::cinema_chip(ui, "Snapshot", false).clicked() {
                        self.snapshot(ui.ctx());
                        self.show_quick_tools = false;
                    }
                });
            });
        });
        k::paint_specular_rim(ui.painter(), resp.response.rect, 20.0);
    }

    fn top_bar(&mut self, ui: &mut Ui, width: f32) {
        let resp = k::cinema_glass_frame().corner_radius(22.0).inner_margin(Margin::symmetric(14, 7)).show(ui, |ui| {
            ui.set_width((width - 28.0).max(240.0));
            ui.horizontal(|ui| {
                ui.set_height(38.0);
                if k::cinema_chip(ui, "‹ Home", false).on_hover_text("Back to Home workspace (Esc)").clicked() {
                    self.go_home();
                }
                if k::cinema_icon_button(ui, Icon::Sidebar, 36.0, self.s.show_library, "Show or hide sidebar (B)").clicked() {
                    self.s.show_library = !self.s.show_library;
                    if self.fullscreen && self.s.show_library {
                        self.toggle_fullscreen(ui.ctx());
                    }
                }
                let compact = width < 640.0;
                let icons = if compact { 3.0 } else { 5.0 };
                let telemetry_w = if compact { 0.0 } else { 90.0 };
                let title_w = (ui.available_width() - icons * 44.0 - 134.0 - telemetry_w).max(40.0);
                let title = self.current.as_ref().map_or(String::new(), |c| c.title.clone());
                ui.allocate_ui_with_layout(vec2(title_w, 38.0), Layout::left_to_right(Align::Center), |ui| {
                    let (dot_r, _) = ui.allocate_exact_size(vec2(8.0, 18.0), Sense::hover());
                    ui.painter().circle_filled(dot_r.center(), 3.0, if self.playing { k::CINEMA_INK } else { k::CINEMA_INK2 });
                    ui.add(egui::Label::new(RichText::new(title).size(15.5).family(k::semibold()).color(k::CINEMA_INK)).truncate());
                });
                if !compact {
                    if let Some(info) = self.info() {
                        if info.width > 0 && info.height > 0 {
                            ui.label(
                                RichText::new(format!("{}×{}", info.width, info.height))
                                    .size(11.0)
                                    .monospace()
                                    .color(k::CINEMA_INK2),
                            );
                        }
                    }
                }
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    if DesktopJamController::is_configured()
                        && k::cinema_chip(ui, "Jam", self.sheet == Some(Sheet::Jam) || self.jam.snap.active)
                            .on_hover_text("GX Jam · E2EE Watch Together")
                            .clicked()
                    {
                        self.toggle_sheet(Sheet::Jam);
                    }
                    if k::cinema_icon_button(ui, Icon::Tune, 36.0, self.sheet == Some(Sheet::Settings), "Inspector & settings").clicked() {
                        self.toggle_sheet(Sheet::Settings);
                    }
                    if k::cinema_chip(ui, "Tools", self.show_quick_tools)
                        .on_hover_text("Quick playback, transform & capture tools")
                        .clicked()
                    {
                        self.show_quick_tools = !self.show_quick_tools;
                        if self.show_quick_tools {
                            self.sheet = None;
                        }
                        self.wake();
                    }
                    if k::cinema_icon_button(ui, Icon::Mini, 36.0, self.mini, "Mini player, always on top").clicked() {
                        self.toggle_mini(ui.ctx());
                    }
                    if !compact
                        && k::cinema_icon_button(ui, Icon::Info, 36.0, self.sheet == Some(Sheet::Info), "Media properties (I)")
                            .clicked()
                    {
                        self.toggle_sheet(Sheet::Info);
                    }
                    if k::cinema_icon_button(ui, Icon::Subs, 36.0, self.sheet == Some(Sheet::Subtitles), "Subtitles").clicked() {
                        self.toggle_sheet(Sheet::Subtitles);
                    }
                    if !compact
                        && k::cinema_icon_button(ui, Icon::Eq, 36.0, self.sheet == Some(Sheet::Audio), "Sound & equalizer (E)")
                            .clicked()
                    {
                        self.toggle_sheet(Sheet::Audio);
                    }
                    let hw = if self.s.hw_decode { "HW" } else { "SW" };
                    if k::cinema_chip(ui, hw, self.s.hw_decode)
                        .on_hover_text("Hardware / software decoding (H)")
                        .clicked()
                    {
                        self.s.hw_decode = !self.s.hw_decode;
                        let p = self.pos();
                        self.restart_at(p);
                        self.s.save();
                    }
                });
            });
        });
        k::paint_specular_rim(ui.painter(), resp.response.rect, 22.0);
    }

    fn bottom_bar(&mut self, ui: &mut Ui, width: f32) {
        let resp = k::cinema_glass_frame().corner_radius(24.0).inner_margin(Margin::symmetric(18, 12)).show(ui, |ui| {
            let w = (width - 36.0).max(260.0);
            ui.set_width(w);
            let dur = self.duration();
            let pos = self.scrub.unwrap_or_else(|| self.pos());
            ui.horizontal(|ui| {
                ui.set_height(26.0);
                ui.allocate_ui_with_layout(vec2(54.0, 26.0), Layout::left_to_right(Align::Center), |ui| {
                    ui.label(RichText::new(k::fmt_time(pos)).size(12.5).monospace().color(k::CINEMA_INK));
                });
                let sw = (ui.available_width() - 62.0).max(40.0);
                self.scrubber(ui, sw, dur);
                let right = if self.show_remaining { format!("-{}", k::fmt_time(dur - pos)) } else { k::fmt_time(dur) };
                ui.allocate_ui_with_layout(vec2(54.0, 26.0), Layout::right_to_left(Align::Center), |ui| {
                    let label = egui::Label::new(RichText::new(right).size(12.5).monospace().color(k::CINEMA_INK2)).sense(Sense::click());
                    if ui.add(label).on_hover_text("Show remaining time").clicked() {
                        self.show_remaining = !self.show_remaining;
                    }
                });
            });
            let (row, _) = ui.allocate_exact_size(vec2(w, 52.0), Sense::hover());
            let compact = w < 520.0;
            let show_prev_next = w >= 590.0;
            let mid_w = if show_prev_next { 40.0 * 4.0 + 50.0 + 32.0 } else { 40.0 * 2.0 + 50.0 + 16.0 };
            let mid = Rect::from_center_size(row.center(), vec2(mid_w, 52.0));
            let left = Rect::from_min_max(row.min, pos2(mid.left() - 8.0, row.max.y));
            let right = Rect::from_min_max(pos2(mid.right() + 8.0, row.min.y), row.max);

            let mut lu = ui.new_child(UiBuilder::new().max_rect(left).layout(Layout::left_to_right(Align::Center)));
            let lock_icon = if self.locked { Icon::Lock } else { Icon::Unlock };
            if k::cinema_icon_button(&mut lu, lock_icon, 36.0, false, "Lock controls (L)").clicked() {
                self.locked = true;
                self.show_quick_tools = false;
                self.sheet = None;
                self.toast("Controls locked — click the lock or press L".into());
            }
            let speed_text = if self.fast_hold { format!("{:.1}×", self.s.fast_speed) } else { format!("{:.2}×", self.speed) };
            let speed_on = (self.speed - 1.0).abs() > 1e-3 || self.fast_hold;
            if k::cinema_chip(&mut lu, &speed_text, speed_on)
                .on_hover_text("Playback speed")
                .clicked()
            {
                self.toggle_sheet(Sheet::Speed);
            }
            if !compact {
                if k::cinema_chip(&mut lu, self.aspect.label(), self.aspect != Aspect::Fit).on_hover_text("Aspect ratio").clicked() {
                    self.aspect = self.aspect.next();
                    self.zoom = 1.0;
                    self.pan = Vec2::ZERO;
                }
                if self.ab.0.is_some() && left.width() >= 220.0 {
                    let ab = match self.ab {
                        (Some(_), Some(_)) => "A-B ✓",
                        (Some(_), None) => "A → B",
                        _ => "A-B",
                    };
                    if k::cinema_chip(&mut lu, ab, true)
                        .on_hover_text("A-B repeat (A)")
                        .clicked()
                    {
                        self.mark_ab();
                    }
                }
            }

            let mut mu = ui.new_child(UiBuilder::new().max_rect(mid).layout(Layout::left_to_right(Align::Center)));
            if show_prev_next && k::cinema_icon_button(&mut mu, Icon::Prev, 38.0, false, "Previous video (P)").clicked() {
                self.play_neighbour(-1);
            }
            let step = self.s.seek_step;
            if k::cinema_icon_button(&mut mu, Icon::Rewind, 38.0, false, &format!("Back {step:.0} s (←)")).clicked() {
                self.seek_by(-step);
            }
            if k::cinema_play_button(&mut mu, self.playing, 50.0, "Play / pause (Space)").clicked() {
                self.toggle_play();
            }
            if k::cinema_icon_button(&mut mu, Icon::Forward, 38.0, false, &format!("Forward {step:.0} s (→)")).clicked() {
                self.seek_by(step);
            }
            if show_prev_next && k::cinema_icon_button(&mut mu, Icon::Next, 38.0, false, "Next video (N)").clicked() {
                self.play_neighbour(1);
            }

            let mut ru = ui.new_child(UiBuilder::new().max_rect(right).layout(Layout::right_to_left(Align::Center)));
            if k::cinema_icon_button(&mut ru, Icon::Fullscreen, 36.0, self.fullscreen, "Full screen (F)").clicked() {
                self.toggle_fullscreen(ui.ctx());
            }
            if !compact {
                let vol = if self.muted { "Muted".to_string() } else { format!("{:.0}%", self.s.volume_pct) };
                let boosted = self.s.volume_pct > 100.0 && !self.muted;
                if k::cinema_chip(&mut ru, &vol, self.muted || boosted)
                    .on_hover_text("Click to mute (M); scroll on video to adjust")
                    .clicked()
                {
                    self.toggle_mute();
                }
                if right.width() >= 195.0 && k::cinema_chip(&mut ru, self.s.loop_mode.label(), self.s.loop_mode != LoopMode::Off).clicked() {
                    self.s.loop_mode = self.s.loop_mode.next();
                    self.s.save();
                }
            }
            if k::cinema_icon_button(&mut ru, Icon::Camera, 36.0, false, "Save snapshot (S)").clicked() {
                self.snapshot(ui.ctx());
            }
        });
        k::paint_specular_rim(ui.painter(), resp.response.rect, 24.0);
    }

    fn scrubber(&mut self, ui: &mut Ui, width: f32, dur: f64) {
        let (rect, resp) = ui.allocate_exact_size(vec2(width.max(40.0), 26.0), Sense::click_and_drag());
        let p = ui.painter().clone();
        let active = resp.hovered() || resp.dragged();
        // The track swells and the knob grows smoothly while the pointer is on it.
        let grow = ui.ctx().animate_bool_with_time(resp.id.with("grow"), active, 0.16);
        let th = 4.0 + 4.0 * grow;
        let track = Rect::from_center_size(rect.center(), vec2(rect.width(), th));
        p.rect_filled(track, th / 2.0, Color32::from_white_alpha(46));
        let x_of = |t: f64| track.left() + track.width() * if dur > 0.0 { (t / dur).clamp(0.0, 1.0) as f32 } else { 0.0 };
        let t_at = |x: f32| ((x - track.left()) / track.width()).clamp(0.0, 1.0) as f64 * dur;
        let shown = self.scrub.unwrap_or_else(|| self.pos());
        if let Some(hp) = resp.hover_pos() {
            // Hover "ghost" fill up to the pointer.
            let r = Rect::from_min_max(track.min, pos2(hp.x.clamp(track.left(), track.right()), track.max.y));
            p.rect_filled(r, th / 2.0, Color32::from_white_alpha(40));
        }
        p.rect_filled(Rect::from_min_max(track.min, pos2(x_of(shown), track.max.y)), th / 2.0, Color32::WHITE);
        if let Some(a) = self.ab.0 {
            let bx = self.ab.1.map_or(x_of(a) + 2.0, x_of);
            let r = Rect::from_min_max(pos2(x_of(a), track.top() - 3.0), pos2(bx, track.bottom() + 3.0));
            p.rect_filled(r, 3.0, Color32::from_white_alpha(200));
        }
        if let Some(info) = self.info() {
            for ch in &info.chapters {
                if ch.start > 0.0 && dur > 0.0 {
                    p.circle_filled(pos2(x_of(ch.start), track.center().y), 2.5, Color32::from_white_alpha(160));
                }
            }
        }
        if let Some(cur) = &self.current {
            if let Some(bms) = self.s.bookmarks.get(&cur.source) {
                for bm in bms {
                    p.circle_filled(pos2(x_of(bm.pos), track.center().y), 3.4, Color32::WHITE);
                }
            }
        }
        let knob = pos2(x_of(shown), track.center().y);
        p.circle_filled(knob, 10.0 + 8.0 * grow, Color32::from_white_alpha((28.0 * grow) as u8));
        p.circle_filled(knob, 6.0 + 3.5 * grow, Color32::WHITE);
        if let Some(hp) = resp.hover_pos() {
            self.paint_seek_preview(&p, rect, hp.x, t_at(hp.x));
        }
        if resp.dragged() || resp.drag_started() {
            if let Some(pp) = resp.interact_pointer_pos() {
                self.scrub = Some(t_at(pp.x));
            }
        }
        if resp.drag_stopped() {
            if let Some(t) = self.scrub.take() {
                self.seek(t);
            }
        } else if resp.clicked() {
            if let Some(pp) = resp.interact_pointer_pos() {
                self.seek(t_at(pp.x));
            }
        }
        if active {
            self.wake();
        }
    }

    /// Thumbnail and time above the timeline at the pointer (like scrubbing on Apple TV):
    /// the demo is drawn live; files get frames from a background FFmpeg worker.
    fn paint_seek_preview(&mut self, p: &egui::Painter, bar: Rect, x: f32, t: f64) {
        let size = vec2(192.0, 108.0);
        let screen = p.clip_rect();
        let cx = x.clamp(screen.left() + size.x / 2.0 + 8.0, screen.right() - size.x / 2.0 - 8.0);
        let label_rect = Rect::from_center_size(pos2(cx, bar.top() - 18.0), vec2(70.0, 24.0));
        let mut drew_thumb = false;
        if self.s.seek_preview {
            let frame = Rect::from_center_size(pos2(cx, label_rect.top() - 6.0 - size.y / 2.0), size);
            if self.is_demo() {
                p.rect_filled(frame.expand(3.0), 14.0, Color32::from_black_alpha(160));
                demo::paint(&p.with_clip_rect(frame), frame, t);
                drew_thumb = true;
            } else if let Some(tx) = &self.preview_tx {
                let bucket = (t / 2.0).floor().max(0.0) as u64;
                if self.preview_asked != Some(bucket) && !self.previews.contains_key(&bucket) {
                    let _ = tx.send((self.preview_source.clone(), bucket));
                    self.preview_asked = Some(bucket);
                }
                let near = (0..6u64).find_map(|d| self.previews.get(&bucket.saturating_sub(d)).or(self.previews.get(&(bucket + d))));
                if let Some(tex) = near {
                    let ts = tex.size_vec2();
                    let fit = Rect::from_center_size(frame.center(), ts * (size.x / ts.x).min(size.y / ts.y));
                    p.rect_filled(fit.expand(3.0), 14.0, Color32::from_black_alpha(160));
                    p.image(tex.id(), fit, Rect::from_min_max(pos2(0.0, 0.0), pos2(1.0, 1.0)), Color32::WHITE);
                    p.rect_stroke(fit, 10.0, Stroke::new(1.5_f32, Color32::from_white_alpha(70)), StrokeKind::Outside);
                    drew_thumb = true;
                }
            }
        }
        let g = p.layout_no_wrap(k::fmt_time(t), FontId::new(13.5, k::semibold()), Color32::WHITE);
        let r = Rect::from_center_size(label_rect.center(), g.size() + vec2(16.0, 8.0));
        p.rect_filled(r, r.height() / 2.0, Color32::from_black_alpha(if drew_thumb { 220 } else { 200 }));
        p.galley(r.center() - g.size() / 2.0, g, Color32::WHITE);
    }

    fn screenshot_mode(&mut self, ctx: &egui::Context) {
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
        for img in shots {
            if let Some(path) = self.shot_path.clone() {
                let bytes: Vec<u8> = img.pixels.iter().flat_map(|c| c.to_srgba_unmultiplied()).collect();
                let _ = media::save_png(&path, img.size[0], img.size[1], &bytes);
                ctx.send_viewport_cmd(ViewportCommand::Close);
            } else if self.snapshot_pending {
                self.snapshot_pending = false;
                let part = img.region(&self.canvas, Some(ctx.pixels_per_point()));
                let bytes: Vec<u8> = part.pixels.iter().flat_map(|c| c.to_srgba_unmultiplied()).collect();
                let stamp = SystemTime::now().duration_since(SystemTime::UNIX_EPOCH).map_or(0, |d| d.as_secs());
                let path = media::snapshot_dir().join(format!("PlayX_{stamp}.png"));
                match media::save_png(&path, part.size[0], part.size[1], &bytes) {
                    Ok(()) => self.toast(format!("Snapshot saved to {}", path.display())),
                    Err(e) => self.toast(format!("Couldn't save the snapshot: {e}")),
                }
            }
        }
        if self.shot_path.is_some() {
            self.frame_count += 1;
            self.hud_visible = true;
            self.last_activity = Instant::now();
            let ready = (self.frame_count >= 120 && self.scan_rx.is_none()) || self.frame_count >= 420;
            if ready && !self.shot_sent {
                self.shot_sent = true;
                ctx.send_viewport_cmd(ViewportCommand::Screenshot(Default::default()));
            }
            ctx.request_repaint();
        }
    }
}

pub(crate) fn committed(r: &egui::Response) -> bool {
    r.drag_stopped() || (r.changed() && !r.dragged())
}

fn paint_audio_only(p: &egui::Painter, canvas: Rect, title: &str, t: f64) {
    let c = canvas.center();
    for i in 0..3 {
        let r = 70.0 + i as f32 * 36.0 + ((t * 2.0 + i as f64).sin() as f32) * 6.0;
        p.circle_stroke(c, r, Stroke::new(1.5_f32, Color32::from_white_alpha(((0.35 - i as f32 * 0.10) * 255.0) as u8)));
    }
    p.circle_filled(c, 56.0, k::CINEMA_CHIP);
    p.circle_stroke(c, 56.0, Stroke::new(1.0_f32, k::CINEMA_BORDER_SUBTLE));
    k::paint_icon(p, Icon::Volume, Rect::from_center_size(c, vec2(48.0, 48.0)), k::CINEMA_INK);
    p.text(c + vec2(0.0, 170.0), Align2::CENTER_CENTER, title, FontId::proportional(20.0), k::CINEMA_INK);
}

impl eframe::App for PlayerApp {
    fn update(&mut self, ctx: &egui::Context, _frame: &mut eframe::Frame) {
        let dark = match self.s.theme_mode {
            ThemeMode::White => false,
            ThemeMode::Dark => true,
            ThemeMode::System => self.system_dark,
        };
        k::apply_theme(ctx, dark);
        k::set_reduce_motion(ctx, self.s.reduce_motion);
        self.poll_background(ctx);
        self.handle_dropped(ctx);
        self.handle_keys(ctx);
        self.tick(ctx);
        if self.in_player {
            let show_side = self.s.show_library && !self.fullscreen && !self.mini;
            let side_t = k::spring_bool(ctx, Id::new("player-sidebar-spring"), show_side, 0.28, 1.0, self.s.reduce_motion);
            if side_t > 0.02 {
                egui::SidePanel::left("library")
                    .exact_width((300.0 * side_t).clamp(1.0, 300.0))
                    .resizable(false)
                    .frame(
                        egui::Frame::new()
                            .fill(k::sidebar())
                            .stroke(Stroke::new(0.8_f32, k::border_subtle()))
                            .inner_margin(Margin { left: 16, right: 14, top: 18, bottom: 12 }),
                    )
                    .show(ctx, |ui| {
                        ui.multiply_opacity(side_t.clamp(0.0, 1.0));
                        self.library_ui(ui);
                    });
            }
            let win_w = ctx.input(|i| i.viewport().inner_rect).map_or(1360.0, |r| r.width());
            let dock_inspector = win_w >= 860.0 && !self.fullscreen && !self.mini;
            if dock_inspector {
                if let Some(s) = self.sheet {
                    self.last_sheet = s;
                }
                let open = self.sheet.is_some() && !self.locked;
                let insp_t = k::spring_bool(ctx, Id::new("sheet-spring"), open, 0.28, 0.90, self.s.reduce_motion).clamp(0.0, 1.0);
                if insp_t > 0.02 {
                    let sheet = self.last_sheet;
                    egui::SidePanel::right("inspector")
                        .exact_width((368.0 * insp_t).clamp(1.0, 368.0))
                        .resizable(false)
                        .frame(
                            egui::Frame::new()
                                .fill(k::sidebar())
                                .stroke(Stroke::new(0.8_f32, k::border_subtle()))
                                .inner_margin(Margin { left: 16, right: 16, top: 18, bottom: 14 }),
                        )
                        .show(ctx, |ui| {
                            ui.multiply_opacity(insp_t);
                            let avail_h = ui.available_height();
                            self.inspector_ui(ui, sheet, avail_h, true);
                        });
                }
            }
            egui::CentralPanel::default().frame(egui::Frame::new().fill(k::PITCH)).show(ctx, |ui| self.player_ui(ui));
            self.overlays(ctx);
        } else {
            let wide = ctx.input(|i| i.viewport().inner_rect).map_or(1360.0, |r| r.width()) >= 920.0;
            if wide {
                egui::SidePanel::left("home-rail")
                    .exact_width(240.0)
                    .resizable(false)
                    .frame(
                        egui::Frame::new()
                            .fill(k::sidebar())
                            .stroke(Stroke::new(1.0_f32, k::border_subtle()))
                            .inner_margin(Margin { left: 16, right: 14, top: 20, bottom: 14 }),
                    )
                    .show(ctx, |ui| self.home_rail_ui(ui));
            }
            egui::CentralPanel::default().frame(egui::Frame::new().fill(k::bg())).show(ctx, |ui| self.home_ui(ui, wide));
        }
        // Subtle GRAVIT drag-and-drop overlay when files hover over the window
        let dragging_files = ctx.input(|i| !i.raw.hovered_files.is_empty());
        if dragging_files {
            let screen = ctx.screen_rect();
            let p = ctx.layer_painter(egui::LayerId::new(egui::Order::Foreground, Id::new("drop-overlay")));
            p.rect_filled(screen, 0.0, Color32::from_black_alpha(if k::is_dark() { 170 } else { 90 }));
            let card = Rect::from_center_size(screen.center(), vec2(360.0, 120.0));
            p.rect_filled(card, 20.0, k::glass());
            p.rect_stroke(card, 20.0, Stroke::new(1.5_f32, k::border()), StrokeKind::Inside);
            p.text(
                card.center() - vec2(0.0, 10.0),
                Align2::CENTER_CENTER,
                "Drop video, folder, or subtitle",
                FontId::new(17.0, k::semibold()),
                k::text(),
            );
            p.text(
                card.center() + vec2(0.0, 16.0),
                Align2::CENTER_CENTER,
                "GX Player opens files and playlists immediately",
                FontId::proportional(13.0),
                k::text2(),
            );
        }
        self.screenshot_mode(ctx);
        let busy = self.playing
            || self.waiting_since.is_some()
            || self.scan_rx.is_some()
            || (!self.s.reduce_motion && self.lib_shown_at.elapsed() < ms(650))
            || self.osd.as_ref().is_some_and(|o| o.at.elapsed() < ms(1000))
            || self.toast.as_ref().is_some_and(|t| t.1.elapsed() < ms(2700))
            || self.tap_seek.is_some()
            || self.pending_tap.is_some()
            || self.gesture.press_at.is_some();
        if busy {
            ctx.request_repaint();
        } else {
            ctx.request_repaint_after(ms(250));
        }
    }
}

impl Drop for PlayerApp {
    fn drop(&mut self) {
        self.save_resume();
        self.s.save();
    }
}
