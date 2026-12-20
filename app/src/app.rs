//! The player window: library on the left, video with floating controls on the right.

use crate::ambient::{self, AmbientLightState};
use crate::demo;
use crate::home_ui::{folder_row, media_row};
use crate::jam::{DesktopJamController, JamCmd, JamEvent};
use crate::mechanics::{self as m, bits, Direction, TapZone};
use crate::media::{
    self, AudioOut, AudioParams, MediaInfo, ScanEntry, Tools, VideoDecoder, VideoFrame, VideoParams,
};
use crate::player::{
    mpv::{self, MpvEngine},
    AudioEffectsConfig, EngineEvent, EngineKind, OpenMediaRequest, PlayerEngine,
    SubtitleRenderConfig, VideoTransformConfig,
};
use crate::settings::{
    Bookmark, HomeViewTab, LibraryCategory, LoopMode, Settings, SortMode, ThemeMode,
};
use crate::shoot::ShootController;
use crate::subtitles::{self, Cue};
use crate::ui_kit::{self as k, Icon};
use crate::update::{self, UpdateEvent, WindowsUpdateInfo};
use eframe::egui::{
    self, pos2, vec2, Align, Align2, Color32, ColorImage, CursorIcon, FontId, Id, Key, Layout,
    Margin, Pos2, Rect, RichText, Sense, Stroke, TextureHandle, TextureOptions, Ui, Vec2,
    ViewportCommand,
};
use std::collections::{HashMap, HashSet};
use std::path::{Component, Path, PathBuf};
use std::sync::mpsc::{self, Receiver, Sender, TryRecvError};
use std::time::{Duration, Instant, SystemTime};

const fn ms(v: u64) -> Duration {
    Duration::from_millis(v)
}

pub(crate) fn eye_comfort_tint(brightness: f32, night_enabled: bool, strength: f32) -> Color32 {
    let b = brightness.clamp(0.0, 1.0);
    let (r_scale, g_scale, b_scale) = if night_enabled {
        let s = strength.clamp(0.05, 0.65);
        (
            1.0_f32,
            (1.0 - 0.46 * s).clamp(0.55, 1.0),
            (1.0 - 1.15 * s).clamp(0.18, 1.0),
        )
    } else {
        (1.0, 1.0, 1.0)
    };
    Color32::from_rgb(
        (255.0 * b * r_scale).round().clamp(0.0, 255.0) as u8,
        (255.0 * b * g_scale).round().clamp(0.0, 255.0) as u8,
        (255.0 * b * b_scale).round().clamp(0.0, 255.0) as u8,
    )
}

/// Multiplies a premultiplied `Color32` by `tint` while preserving its alpha channel.
pub(crate) fn multiply_color(c: Color32, tint: Color32) -> Color32 {
    if tint == Color32::WHITE {
        return c;
    }
    let [r, g, b, a] = c.to_array();
    let [tr, tg, tb, _] = tint.to_array();
    let mul = |v: u8, t: u8| -> u8 { ((v as u16 * t as u16 + 127) / 255) as u8 };
    Color32::from_rgba_premultiplied(mul(r, tr), mul(g, tg), mul(b, tb), a)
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
        self.base
            + self
                .since
                .map_or(0.0, |s| s.elapsed().as_secs_f64() * self.rate)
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

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub(crate) enum Sheet {
    Play,
    Audio,
    Subtitles,
    More,
    Jam,
}

#[derive(Clone, Copy, PartialEq, Eq, Default)]
pub(crate) enum SettingsPage {
    #[default]
    Overview,
    Appearance,
    Playback,
    AudioSubs,
    Gestures,
    Storage,
    Privacy,
    About,
}

impl SettingsPage {
    pub(crate) fn title(self) -> &'static str {
        match self {
            SettingsPage::Overview => "Settings",
            SettingsPage::Appearance => "Appearance",
            SettingsPage::Playback => "Playback & Decoder",
            SettingsPage::AudioSubs => "Audio & Subtitles",
            SettingsPage::Gestures => "Gestures",
            SettingsPage::Storage => "Library & Storage",
            SettingsPage::Privacy => "Watch Together",
            SettingsPage::About => "About GX Player",
        }
    }
}

#[derive(Clone, Copy, PartialEq, Eq, Default)]
pub(crate) enum Aspect {
    #[default]
    Fit,
    Fill,
    Stretch,
    R16x9,
    R4x3,
    R21x9,
    Original,
}

impl Aspect {
    pub(crate) const ALL: [Aspect; 7] = [
        Aspect::Fit,
        Aspect::Fill,
        Aspect::Stretch,
        Aspect::R16x9,
        Aspect::R4x3,
        Aspect::R21x9,
        Aspect::Original,
    ];
    pub(crate) fn label(self) -> &'static str {
        match self {
            Aspect::Fit => "Fit",
            Aspect::Fill => "Crop",
            Aspect::Stretch => "Stretch",
            Aspect::R16x9 => "16:9",
            Aspect::R4x3 => "4:3",
            Aspect::R21x9 => "21:9",
            Aspect::Original => "100%",
        }
    }
    #[allow(dead_code)]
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
        Self {
            brightness: 0.0,
            contrast: 1.0,
            saturation: 1.0,
            gamma: 1.0,
            rotate: 0,
            mirror: false,
            flip: false,
            deinterlace: false,
        }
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

pub(crate) struct Osd {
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

#[derive(Clone)]
pub(crate) struct DriveSummary {
    pub(crate) root: PathBuf,
    pub(crate) label: String,
    pub(crate) short_tag: String,
    pub(crate) folder_count: usize,
    pub(crate) video_count: usize,
    pub(crate) total_size: u64,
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
    pub(crate) engine_kind: EngineKind,
    pub(crate) mpv: Option<MpvEngine>,
    pub(crate) last_ambient_sample_at: Instant,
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
    pub(crate) home_category: LibraryCategory,
    pub(crate) settings_page: SettingsPage,
    pub(crate) settings_query: String,
    pub(crate) show_sort_menu: bool,
    pub(crate) show_actions_menu: bool,
    pub(crate) show_search: bool,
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
    ambient: AmbientLightState,
    last_sheet: Sheet,
    fade_next_start: bool,
    pub(crate) preview_tx: Option<Sender<(String, u64)>>,
    preview_rx: Receiver<(String, u64, ColorImage)>,
    previews: std::collections::HashMap<u64, TextureHandle>,
    preview_source: String,
    preview_asked: Option<u64>,
    lib_shown_at: Instant,
    pub(crate) hud_visible: bool,
    pub(crate) show_speed_picker: bool,
    pub(crate) show_resolution_picker: bool,
    pub(crate) last_activity: Instant,
    pub(crate) locked: bool,
    pub(crate) sheet: Option<Sheet>,
    pub(crate) osd: Option<Osd>,
    pub(crate) volume_hud_at: Option<Instant>,
    pub(crate) brightness_hud_at: Option<Instant>,
    toast: Option<(String, Instant)>,
    gesture: Gesture,
    pending_tap: Option<Instant>,
    tap_double_done: bool,
    tap_seek: Option<TapSeek>,
    scrub: Option<f64>,
    fullscreen: bool,
    fullscreen_changed_at: Option<Instant>,
    pub(crate) mini: bool,
    normal_size: Option<Vec2>,
    pub(crate) sleep_until: Option<Instant>,
    pub(crate) sleep_minutes: u32,
    pub(crate) sleep_finish_pending: bool,
    last_resume_save: Instant,
    boost_hint_shown: bool,
    // screenshots / showcase / shoot
    pub(crate) showcase: bool,
    pub(crate) shoot: Option<ShootController>,
    pub(crate) shoot_cursor: Option<Pos2>,
    pub(crate) shoot_hover_t: Option<f64>,
    pub(crate) shoot_scrubber_rect: Option<Rect>,
    pub(crate) shoot_inspector_scroll_bottom: bool,
    shot_path: Option<PathBuf>,
    frame_count: u32,
    shot_sent: bool,
    snapshot_pending: bool,
    // GX Jam (Phase 6 & 7)
    pub(crate) jam: DesktopJamController,
    pub(crate) show_home_jam_sheet: bool,
    pub(crate) show_player_jam_popup: bool,
    pub(crate) jam_shared_subtitle: Option<(String, String)>,
    pub(crate) jam_opening_resolved_link: bool,
    // GitHub OTA Updates
    pub(crate) update_rx: Option<Receiver<UpdateEvent>>,
    pub(crate) update_checking: bool,
    pub(crate) update_downloading: bool,
    pub(crate) update_progress: f32,
    pub(crate) update_status: Option<String>,
    pub(crate) update_error: Option<String>,
    pub(crate) update_available: Option<WindowsUpdateInfo>,
    pub(crate) current_release: WindowsUpdateInfo,
    pub(crate) show_update_dialog: bool,
    pub(crate) show_current_update: bool,
    // Windows Explorer File Icons & Associations
    pub(crate) win_assoc_status: crate::win_assoc::AssocStatus,
    pub(crate) win_assoc_note: Option<String>,
    pub(crate) win_media: crate::win_smtc::WinMediaBridge,
    // Network Shares (SMB v2/v3, WebDAV, DLNA/UPnP)
    pub(crate) active_http_headers: Vec<String>,
    pub(crate) pending_http_headers: Option<Vec<String>>,
    pub(crate) net_shares: NetSharesUiState,
    // Private Folder Vault (Windows Hello + DPAPI encrypted thumbnails)
    pub(crate) private_vault_unlocked: bool,
    pub(crate) private_vault_checking: bool,
    pub(crate) private_vault_entries: Vec<crate::private_vault::PrivateVaultEntry>,
    pub(crate) private_vault_thumbs: std::collections::HashMap<String, TextureHandle>,
    pub(crate) private_vault_error: Option<String>,
    pub(crate) private_vault_auth_rx: Option<Receiver<Result<(), String>>>,
    // Transcript Search Index (sidecar + AI subtitles -> exact timestamp)
    pub(crate) transcript_index: crate::transcript_index::TranscriptIndex,
    pub(crate) transcript_query: String,
    pub(crate) pending_open_seek_s: Option<f64>,
    pub(crate) transcript_rx: Option<Receiver<crate::transcript_index::TranscriptIndex>>,
    // Display HDR capability
    pub(crate) display_hdr_capable: bool,
    // Offline AI Subtitles (whisper.cpp)
    pub(crate) ai_sub_worker: crate::whisper_subtitles::AiSubtitleWorker,
    // Recycle Bin (Phase 8-1)
    pub(crate) recycle_bin_entries: Vec<crate::recycle_bin::RecycleBinEntry>,
    // Folder & Multi-item Selection (Phase 8-2)
    pub(crate) selection_mode: bool,
    pub(crate) selected_folders: std::collections::BTreeSet<PathBuf>,
    pub(crate) selected_videos: std::collections::BTreeSet<String>,
    pub(crate) show_selection_properties: bool,
    // Playlist Link Detection & Universal Link Downloader (Phase 8-3 & 8-5)
    pub(crate) downloader_url_input: String,
    pub(crate) downloader_mode: crate::link_downloader::DownloadMode,
    pub(crate) downloader_quality: crate::link_downloader::DownloadQuality,
    pub(crate) downloader_selected_video_idx: usize,
    pub(crate) downloader_audio_preset: crate::link_downloader::AudioQualityPreset,
    pub(crate) downloader_selected_audio_idx: usize,
    pub(crate) downloader_audio_format: crate::link_downloader::AudioOutputFormat,
    pub(crate) downloader_video_format: crate::link_downloader::VideoOutputFormat,
    pub(crate) downloader_inspecting: bool,
    pub(crate) downloader_inspect_rx:
        Option<Receiver<Result<crate::link_downloader::UrlInspectionResult, String>>>,
    pub(crate) detected_playlist: Option<crate::link_downloader::UrlInspectionResult>,
    pub(crate) downloader_error: Option<String>,
    pub(crate) download_jobs: Vec<crate::link_downloader::DownloadJob>,
    pub(crate) download_event_rx: Option<Receiver<crate::link_downloader::DownloadEvent>>,
    pub(crate) download_event_tx: Option<mpsc::Sender<crate::link_downloader::DownloadEvent>>,
    pub(crate) yt_dlp_available: bool,
    pub(crate) downloader_last_auto_url: String,
    pub(crate) downloader_input_changed_at: Option<Instant>,
    pub(crate) downloader_clip_candidate: Option<String>,
    pub(crate) downloader_clip_dismissed: Option<String>,
    pub(crate) downloader_last_clip_check: Option<Instant>,
    pub(crate) downloader_auto_clipboard_enabled: bool,
    pub(crate) downloader_thumb: Option<TextureHandle>,
    pub(crate) downloader_thumb_rx: Option<Receiver<Option<Vec<u8>>>>,
    pub(crate) downloader_preview_active: bool,
    pub(crate) downloader_preview_source: Option<String>,
    pub(crate) downloader_preview_decoder: Option<VideoDecoder>,
    pub(crate) downloader_preview_pending: Option<VideoFrame>,
    pub(crate) downloader_preview_tex: Option<TextureHandle>,
    pub(crate) downloader_preview_started_at: Option<Instant>,
    pub(crate) downloader_preview_muted: bool,
    pub(crate) downloader_preview_audio: Option<AudioOut>,
    pub(crate) downloader_preview_audio_started: bool,
    pub(crate) pending_external_audio: Option<String>,
    pub(crate) downloader_tab_browser: bool,
    pub(crate) downloader_asset_filter: Option<crate::link_downloader::MediaAssetKind>,
    pub(crate) browser_url_input: String,
    pub(crate) browser_webview: crate::browser_webview::DesktopBrowser,
    pub(crate) browser_captured_assets: Vec<crate::link_downloader::DetectedAsset>,
    pub(crate) browser_asset_filter: Option<crate::link_downloader::MediaAssetKind>,
    pub(crate) browser_cookies: std::collections::HashMap<String, String>,
    // Hidden Media & Status Savers (Phase 8-4)
    pub(crate) hidden_media_items: Vec<crate::hidden_status::HiddenMediaItem>,
    pub(crate) status_items: Vec<crate::hidden_status::StatusItem>,
    pub(crate) status_dirs: Vec<(String, PathBuf)>,
    pub(crate) hidden_status_scanning: bool,
    pub(crate) hidden_status_rx: Option<Receiver<crate::hidden_status::HiddenStatusScanResult>>,
    pub(crate) home_rail_force_open: bool,
}

#[derive(Default)]
pub(crate) struct NetSharesUiState {
    pub active_server_id: Option<String>,
    pub nav_stack: Vec<(String, String)>,
    pub entries: Vec<crate::network_shares::NetworkEntry>,
    pub browsing: bool,
    pub browse_error: Option<String>,
    pub browse_rx: Option<Receiver<Result<Vec<crate::network_shares::NetworkEntry>, String>>>,
    pub show_add_modal: bool,
    pub discovering: bool,
    pub discovered: Vec<crate::network_shares::DiscoveredServer>,
    pub discover_rx: Option<Receiver<Vec<crate::network_shares::DiscoveredServer>>>,
    pub form_name: String,
    pub form_protocol: crate::network_shares::NetworkProtocol,
    pub form_host: String,
    pub form_port: String,
    pub form_share: String,
    pub form_use_tls: bool,
    pub form_username: String,
    pub form_password: String,
    pub form_error: Option<String>,
}

fn spawn_worker(
    tools: Option<Tools>,
    results: Sender<WorkResult>,
    ctx: egui::Context,
) -> Sender<PathBuf> {
    let (tx, rx) = mpsc::channel::<PathBuf>();
    std::thread::spawn(move || {
        while let Ok(path) = rx.recv() {
            let src = path.to_string_lossy().to_string();
            let info = match &tools {
                Some(t) => media::probe(t, &src).or_else(|| mpv::probe_with_mpv(&src, None)),
                None => mpv::probe_with_mpv(&src, None),
            };
            let thumb = info.as_ref().filter(|i| i.width > 0).and_then(|i| {
                let at = (i.duration * 0.1).min(20.0);
                match &tools {
                    Some(t) => {
                        media::thumbnail(t, &src, at).or_else(|| mpv::thumbnail_with_mpv(&src, at))
                    }
                    None => mpv::thumbnail_with_mpv(&src, at),
                }
            });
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
fn spawn_preview_worker(
    tools: Option<Tools>,
    results: Sender<(String, u64, ColorImage)>,
    ctx: egui::Context,
) -> Sender<(String, u64)> {
    let (tx, rx) = mpsc::channel::<(String, u64)>();
    std::thread::spawn(move || {
        while let Ok(mut req) = rx.recv() {
            while let Ok(newer) = rx.try_recv() {
                req = newer;
            }
            let (src, bucket) = req;
            let at = bucket as f64 * 2.0;
            let thumb = match &tools {
                Some(t) => {
                    media::thumbnail(t, &src, at).or_else(|| mpv::thumbnail_with_mpv(&src, at))
                }
                None => mpv::thumbnail_with_mpv(&src, at),
            };
            if let Some(img) = thumb {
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
    pub fn new_for_test(ctx: &egui::Context) -> Self {
        k::setup_style(ctx);
        k::apply_theme(ctx, true);
        let (_, work_rx) = mpsc::channel();
        let (_, preview_rx) = mpsc::channel();
        let s = Settings::default();
        let fast_hold_speed = s.fast_speed;
        let jam_display_name = s.jam_display_name.clone();
        let jam_presence_enabled = s.jam_presence_enabled;
        Self {
            s,
            system_dark: true,
            tools: None,
            audio: None,
            engine_kind: EngineKind::Legacy,
            mpv: None,
            last_ambient_sample_at: Instant::now(),
            in_player: false,
            items: Vec::new(),
            scan_rx: None,
            scan_seen: HashSet::new(),
            work_tx: None,
            work_rx,
            folders_tab: true,
            folder_filter: None,
            explorer_dir: None,
            drive_filter: None,
            home_category: LibraryCategory::All,
            settings_page: SettingsPage::Overview,
            settings_query: String::new(),
            show_sort_menu: false,
            show_actions_menu: false,
            show_search: false,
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
            clock: Clock {
                rate: 1.0,
                ..Default::default()
            },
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
            ambient: AmbientLightState::new(),
            last_sheet: Sheet::Play,
            fade_next_start: false,
            preview_tx: None,
            preview_rx,
            previews: std::collections::HashMap::new(),
            preview_source: String::new(),
            preview_asked: None,
            lib_shown_at: Instant::now(),
            hud_visible: true,
            show_speed_picker: false,
            show_resolution_picker: false,
            last_activity: Instant::now(),
            locked: false,
            sheet: None,
            osd: None,
            volume_hud_at: None,
            brightness_hud_at: None,
            toast: None,
            gesture: Gesture::default(),
            pending_tap: None,
            tap_double_done: false,
            tap_seek: None,
            scrub: None,
            fullscreen: false,
            fullscreen_changed_at: None,
            mini: false,
            normal_size: None,
            sleep_until: None,
            sleep_minutes: 0,
            sleep_finish_pending: false,
            last_resume_save: Instant::now(),
            boost_hint_shown: false,
            showcase: false,
            shoot: None,
            shoot_cursor: None,
            shoot_hover_t: None,
            shoot_scrubber_rect: None,
            shoot_inspector_scroll_bottom: false,
            shot_path: None,
            frame_count: 0,
            shot_sent: false,
            snapshot_pending: false,
            jam: {
                let mut j = DesktopJamController::new();
                if !jam_display_name.trim().is_empty() {
                    j.display_name_input = jam_display_name.clone();
                }
                j.send(JamCmd::SetPresenceEnabled(jam_presence_enabled));
                j
            },
            show_home_jam_sheet: false,
            show_player_jam_popup: false,
            jam_shared_subtitle: None,
            jam_opening_resolved_link: false,
            update_rx: None,
            update_checking: false,
            update_downloading: false,
            update_progress: 0.0,
            update_status: None,
            update_error: None,
            update_available: None,
            current_release: update::bundled_current_release(),
            show_update_dialog: false,
            show_current_update: false,
            win_assoc_status: crate::win_assoc::AssocStatus::default(),
            win_assoc_note: None,
            win_media: crate::win_smtc::WinMediaBridge::new(),
            active_http_headers: Vec::new(),
            pending_http_headers: None,
            net_shares: NetSharesUiState::default(),
            private_vault_unlocked: false,
            private_vault_checking: false,
            private_vault_entries: Vec::new(),
            private_vault_thumbs: std::collections::HashMap::new(),
            private_vault_error: None,
            private_vault_auth_rx: None,
            transcript_index: crate::transcript_index::TranscriptIndex::default(),
            transcript_query: String::new(),
            pending_open_seek_s: None,
            transcript_rx: None,
            display_hdr_capable: false,
            ai_sub_worker: crate::whisper_subtitles::AiSubtitleWorker::new(),
            recycle_bin_entries: Vec::new(),
            selection_mode: false,
            selected_folders: std::collections::BTreeSet::new(),
            selected_videos: std::collections::BTreeSet::new(),
            show_selection_properties: false,
            downloader_url_input: String::new(),
            downloader_mode: crate::link_downloader::DownloadMode::Video,
            downloader_quality: crate::link_downloader::DownloadQuality::Best,
            downloader_selected_video_idx: 0,
            downloader_audio_preset: crate::link_downloader::AudioQualityPreset::Best,
            downloader_selected_audio_idx: 0,
            downloader_audio_format: crate::link_downloader::AudioOutputFormat::M4a,
            downloader_video_format: crate::link_downloader::VideoOutputFormat::Mp4,
            downloader_inspecting: false,
            downloader_inspect_rx: None,
            detected_playlist: None,
            downloader_error: None,
            download_jobs: Vec::new(),
            download_event_rx: None,
            download_event_tx: None,
            yt_dlp_available: false,
            downloader_last_auto_url: String::new(),
            downloader_input_changed_at: None,
            downloader_clip_candidate: None,
            downloader_clip_dismissed: None,
            downloader_last_clip_check: None,
            downloader_auto_clipboard_enabled: false,
            downloader_thumb: None,
            downloader_thumb_rx: None,
            downloader_preview_active: false,
            downloader_preview_source: None,
            downloader_preview_decoder: None,
            downloader_preview_pending: None,
            downloader_preview_tex: None,
            downloader_preview_started_at: None,
            downloader_preview_muted: false,
            downloader_preview_audio: None,
            downloader_preview_audio_started: false,
            pending_external_audio: None,
            hidden_media_items: Vec::new(),
            status_items: Vec::new(),
            status_dirs: Vec::new(),
            hidden_status_scanning: false,
            hidden_status_rx: None,
            home_rail_force_open: false,
            downloader_tab_browser: false,
            downloader_asset_filter: None,
            browser_url_input: "https://duckduckgo.com".to_string(),
            browser_webview: crate::browser_webview::DesktopBrowser::new(),
            browser_captured_assets: Vec::new(),
            browser_asset_filter: None,
            browser_cookies: std::collections::HashMap::new(),
        }
    }

    #[allow(clippy::too_many_arguments)]
    pub fn new(
        cc: &eframe::CreationContext<'_>,
        shot_path: Option<PathBuf>,
        shoot_out: Option<PathBuf>,
        open: Option<PathBuf>,
        demo_mode: bool,
        showcase: bool,
        initial_sheet: Option<String>,
        initial_theme: Option<ThemeMode>,
    ) -> Self {
        Self::new_with_engine(
            cc,
            shot_path,
            shoot_out,
            open,
            demo_mode,
            showcase,
            initial_sheet,
            initial_theme,
            false,
        )
    }

    #[allow(clippy::too_many_arguments)]
    pub fn new_with_engine(
        cc: &eframe::CreationContext<'_>,
        shot_path: Option<PathBuf>,
        shoot_out: Option<PathBuf>,
        open: Option<PathBuf>,
        demo_mode: bool,
        showcase: bool,
        initial_sheet: Option<String>,
        initial_theme: Option<ThemeMode>,
        legacy_cli: bool,
    ) -> Self {
        let system_dark = cc.egui_ctx.global_style().visuals.dark_mode;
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
        k::set_accent_color(s.accent_color);
        k::set_card_color(s.card_color);
        k::apply_theme(&cc.egui_ctx, init_dark);
        #[allow(unused_mut)]
        let mut win_media = crate::win_smtc::WinMediaBridge::new();
        #[allow(unused_mut)]
        let mut browser_webview = crate::browser_webview::DesktopBrowser::new();
        #[cfg(windows)]
        {
            use raw_window_handle::{HasWindowHandle, RawWindowHandle};
            if let Ok(handle) = cc.window_handle() {
                if let RawWindowHandle::Win32(h) = handle.as_raw() {
                    crate::win_frame::install(h.hwnd.get(), init_dark);
                    win_media.attach_hwnd(h.hwnd.get());
                    browser_webview.attach_parent(h.hwnd.get(), cc.egui_ctx.clone());
                }
            }
        }
        let use_legacy = legacy_cli || s.legacy_engine;
        let tools = media::find_tools_with_discovery(use_legacy);
        let shoot = shoot_out.map(|out_mp4| {
            let ff = tools
                .as_ref()
                .map_or_else(|| PathBuf::from("ffmpeg"), |t| t.ffmpeg.clone());
            ShootController::new(out_mp4, ff)
        });
        let mpv = if !use_legacy {
            if let Some(gpa) = cc.get_proc_address.clone() {
                MpvEngine::new_with_glow(gpa, cc.egui_ctx.clone()).ok()
            } else {
                MpvEngine::new_headless(shoot.is_some()).ok()
            }
        } else {
            None
        };
        let engine_kind = if mpv.is_some() && !use_legacy {
            EngineKind::Mpv
        } else {
            EngineKind::Legacy
        };
        let mut audio = if shoot.is_some() || engine_kind == EngineKind::Mpv {
            None
        } else {
            AudioOut::new()
        };
        if let Some(a) = &mut audio {
            a.set_volume(s.volume_pct / 100.0);
        }
        let (res_tx, work_rx) = mpsc::channel();
        let work_tx = if shot_path.is_none() && (mpv.is_some() || tools.is_some()) {
            Some(spawn_worker(tools.clone(), res_tx, cc.egui_ctx.clone()))
        } else {
            None
        };
        let (prev_res_tx, preview_rx) = mpsc::channel();
        let preview_tx = if mpv.is_some() || tools.is_some() {
            Some(spawn_preview_worker(
                tools.clone(),
                prev_res_tx,
                cc.egui_ctx.clone(),
            ))
        } else {
            None
        };
        let fast_hold_speed = s.fast_speed;
        let jam_display_name = s.jam_display_name.clone();
        let jam_presence_enabled = s.jam_presence_enabled;
        let recycle_bin_enabled = s.recycle_bin_enabled;
        let recycle_bin_retention_days = s.recycle_bin_retention_days;
        let mut app = Self {
            s,
            system_dark,
            tools,
            audio,
            engine_kind,
            mpv,
            last_ambient_sample_at: Instant::now(),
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
            home_category: LibraryCategory::All,
            settings_page: SettingsPage::Overview,
            settings_query: String::new(),
            show_sort_menu: false,
            show_actions_menu: false,
            show_search: false,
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
            clock: Clock {
                rate: 1.0,
                ..Default::default()
            },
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
            ambient: AmbientLightState::new(),
            last_sheet: Sheet::Play,
            fade_next_start: false,
            preview_tx,
            preview_rx,
            previews: std::collections::HashMap::new(),
            preview_source: String::new(),
            preview_asked: None,
            lib_shown_at: Instant::now(),
            hud_visible: true,
            show_speed_picker: false,
            show_resolution_picker: false,
            last_activity: Instant::now(),
            locked: false,
            sheet: None,
            osd: None,
            volume_hud_at: None,
            brightness_hud_at: None,
            toast: None,
            gesture: Gesture::default(),
            pending_tap: None,
            tap_double_done: false,
            tap_seek: None,
            scrub: None,
            fullscreen: false,
            fullscreen_changed_at: None,
            mini: false,
            normal_size: None,
            sleep_until: None,
            sleep_minutes: 0,
            sleep_finish_pending: false,
            last_resume_save: Instant::now(),
            boost_hint_shown: false,
            showcase,
            shoot,
            shoot_cursor: None,
            shoot_hover_t: None,
            shoot_scrubber_rect: None,
            shoot_inspector_scroll_bottom: false,
            shot_path,
            frame_count: 0,
            shot_sent: false,
            snapshot_pending: false,
            jam: {
                let mut j = DesktopJamController::new();
                if !jam_display_name.trim().is_empty() {
                    j.display_name_input = jam_display_name.clone();
                }
                j.send(JamCmd::SetPresenceEnabled(jam_presence_enabled));
                j
            },
            show_home_jam_sheet: false,
            show_player_jam_popup: false,
            jam_shared_subtitle: None,
            jam_opening_resolved_link: false,
            update_rx: None,
            update_checking: false,
            update_downloading: false,
            update_progress: 0.0,
            update_status: None,
            update_error: None,
            update_available: None,
            current_release: update::bundled_current_release(),
            show_update_dialog: false,
            show_current_update: false,
            win_assoc_status: crate::win_assoc::AssocStatus::default(),
            win_assoc_note: None,
            win_media,
            active_http_headers: Vec::new(),
            pending_http_headers: None,
            net_shares: NetSharesUiState::default(),
            private_vault_unlocked: false,
            private_vault_checking: false,
            private_vault_entries: Vec::new(),
            private_vault_thumbs: std::collections::HashMap::new(),
            private_vault_error: None,
            private_vault_auth_rx: None,
            transcript_index: crate::transcript_index::TranscriptIndex::load(
                &crate::transcript_index::default_index_file(),
            ),
            transcript_query: String::new(),
            pending_open_seek_s: None,
            transcript_rx: None,
            display_hdr_capable: crate::hdr::detect_display_hdr_support(),
            ai_sub_worker: crate::whisper_subtitles::AiSubtitleWorker::new(),
            recycle_bin_entries: {
                let bin_dir = crate::recycle_bin::default_bin_dir();
                if recycle_bin_enabled && recycle_bin_retention_days > 0 {
                    crate::recycle_bin::purge_expired(
                        &bin_dir,
                        recycle_bin_retention_days,
                        crate::recycle_bin::now_millis(),
                    );
                }
                crate::recycle_bin::load_index(&bin_dir)
            },
            selection_mode: false,
            selected_folders: std::collections::BTreeSet::new(),
            selected_videos: std::collections::BTreeSet::new(),
            show_selection_properties: false,
            downloader_url_input: String::new(),
            downloader_mode: crate::link_downloader::DownloadMode::Video,
            downloader_quality: crate::link_downloader::DownloadQuality::Best,
            downloader_selected_video_idx: 0,
            downloader_audio_preset: crate::link_downloader::AudioQualityPreset::Best,
            downloader_selected_audio_idx: 0,
            downloader_audio_format: crate::link_downloader::AudioOutputFormat::M4a,
            downloader_video_format: crate::link_downloader::VideoOutputFormat::Mp4,
            downloader_inspecting: false,
            downloader_inspect_rx: None,
            detected_playlist: None,
            downloader_error: None,
            download_jobs: Vec::new(),
            download_event_rx: None,
            download_event_tx: None,
            yt_dlp_available: crate::link_downloader::find_yt_dlp().is_some(),
            downloader_last_auto_url: String::new(),
            downloader_input_changed_at: None,
            downloader_clip_candidate: None,
            downloader_clip_dismissed: None,
            downloader_last_clip_check: None,
            downloader_auto_clipboard_enabled: true,
            downloader_thumb: None,
            downloader_thumb_rx: None,
            downloader_preview_active: false,
            downloader_preview_source: None,
            downloader_preview_decoder: None,
            downloader_preview_pending: None,
            downloader_preview_tex: None,
            downloader_preview_started_at: None,
            downloader_preview_muted: false,
            downloader_preview_audio: None,
            downloader_preview_audio_started: false,
            pending_external_audio: None,
            hidden_media_items: Vec::new(),
            status_items: Vec::new(),
            status_dirs: Vec::new(),
            hidden_status_scanning: false,
            hidden_status_rx: None,
            home_rail_force_open: false,
            downloader_tab_browser: false,
            downloader_asset_filter: None,
            browser_url_input: "https://duckduckgo.com".to_string(),
            browser_webview,
            browser_captured_assets: Vec::new(),
            browser_asset_filter: None,
            browser_cookies: std::collections::HashMap::new(),
        };
        app.win_media.sync_jump_list(&app.s.recent_files);
        app.rescan();
        if app.shot_path.is_none() && !app.showcase {
            crate::win_assoc::sync_on_startup();
            app.win_assoc_status = crate::win_assoc::query_status();
            app.check_for_updates(false);
        }
        if let Some(p) = open {
            app.open_path(&p);
        } else if demo_mode {
            app.open_demo();
            app.set_playing(false);
        }
        if let Some(sh) = initial_sheet.as_deref() {
            app.sheet = match sh {
                "speed" => {
                    app.show_speed_picker = true;
                    Some(Sheet::Play)
                }
                "audio" => Some(Sheet::Audio),
                "subtitles" | "subs" => Some(Sheet::Subtitles),
                "info" | "more" => Some(Sheet::More),
                "jam" => Some(Sheet::Jam),
                "settings" | "play" | "controls" => Some(Sheet::Play),
                _ => None,
            };
        }
        app
    }

    // ---------- library ----------

    pub(crate) fn rescan(&mut self) {
        let folders = self.s.folders.clone();
        let entire_device = !self.s.scan_custom_only && !self.showcase;
        let show_hidden = self.s.show_hidden;
        self.scan_seen.clear();
        let (tx, rx) = mpsc::channel();
        std::thread::spawn(move || {
            if entire_device {
                media::refresh_drive_caches();
            }
            media::scan_folders_streaming(&folders, entire_device, show_hidden, tx);
        });
        self.scan_rx = Some(rx);
    }

    fn sort_items(&mut self) {
        let desc = self.s.sort_desc;
        let mode = self.s.sort;
        self.items.sort_by(|a, b| {
            let ord = match mode {
                SortMode::Name => media::natural_cmp(&a.name, &b.name),
                SortMode::Date => b.modified.cmp(&a.modified),
                SortMode::Size => b.size.cmp(&a.size),
                SortMode::Length => {
                    let d = |i: &MediaItem| i.info.as_ref().map_or(0.0, |x| x.duration);
                    d(b).partial_cmp(&d(a)).unwrap_or(std::cmp::Ordering::Equal)
                }
            }
            .then_with(|| media::natural_cmp(&a.key, &b.key));
            if desc {
                ord.reverse()
            } else {
                ord
            }
        });
    }

    fn poll_background(&mut self, ctx: &egui::Context) {
        let was_empty = self.items.is_empty();
        let mut got_batch = false;
        let mut scan_done = false;
        if let Some(rx) = &self.scan_rx {
            let mut existing: Option<HashMap<String, usize>> = None;
            loop {
                match rx.try_recv() {
                    Ok(entries) => {
                        let existing_map = existing.get_or_insert_with(|| {
                            self.items
                                .iter()
                                .enumerate()
                                .map(|(i, it)| (it.key.clone(), i))
                                .collect()
                        });
                        for e in entries {
                            let key = e.path.to_string_lossy().to_string();
                            self.scan_seen.insert(key.clone());
                            if let Some(&idx) = existing_map.get(&key) {
                                self.items[idx].size = e.size;
                                self.items[idx].modified = e.modified;
                                self.items[idx].has_subs = e.has_subs;
                            } else {
                                let idx = self.items.len();
                                existing_map.insert(key.clone(), idx);
                                let raw_name = e
                                    .path
                                    .file_stem()
                                    .map(|s| s.to_string_lossy().to_string())
                                    .unwrap_or_default();
                                let name = if self.showcase {
                                    clean_showcase_title(&raw_name)
                                } else {
                                    raw_name
                                };
                                self.items.push(MediaItem {
                                    name,
                                    folder: e
                                        .path
                                        .parent()
                                        .map(Path::to_path_buf)
                                        .unwrap_or_default(),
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
            self.rebuild_transcript_index(ctx);
            ctx.request_repaint();
        } else if got_batch {
            self.sort_items();
            if was_empty && !self.items.is_empty() {
                self.lib_shown_at = Instant::now();
            }
            ctx.request_repaint();
        }
        while let Ok((path, info, thumb)) = self.work_rx.try_recv() {
            if let Some(item) = self.items.iter_mut().find(|i| i.path == path) {
                item.info = info;
                item.thumb = thumb.map(|img| {
                    ctx.load_texture(format!("thumb-{}", item.key), img, TextureOptions::LINEAR)
                });
            }
        }
        while let Ok((src, bucket, img)) = self.preview_rx.try_recv() {
            if src == self.preview_source {
                if self.previews.len() > 150 {
                    self.previews.clear();
                }
                let tex =
                    ctx.load_texture(format!("preview-{bucket}"), img, TextureOptions::LINEAR);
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
        self.poll_updates(ctx);
        self.poll_net_shares();
        self.poll_private_vault(ctx);
        self.poll_ai_subtitles(ctx);
        self.poll_link_downloader(ctx);
        self.poll_hidden_status();
    }

    fn poll_ai_subtitles(&mut self, ctx: &egui::Context) {
        if let Some((video_source, srt_path)) = self.ai_sub_worker.take_completed() {
            if self
                .current
                .as_ref()
                .is_some_and(|c| c.source == video_source)
            {
                self.load_subtitle_file(&srt_path);
            }
            self.rebuild_transcript_index(ctx);
            self.toast(format!(
                "AI subtitles saved: {}",
                srt_path
                    .file_name()
                    .and_then(|n| n.to_str())
                    .unwrap_or("subtitles.srt")
            ));
        }
    }

    pub(crate) fn lock_private_vault(&mut self) {
        self.private_vault_unlocked = false;
        self.private_vault_entries.clear();
        self.private_vault_thumbs.clear();
        self.private_vault_error = None;
    }

    pub(crate) fn refresh_private_vault_index(&mut self, ctx: &egui::Context) {
        let vault_dir = crate::private_vault::default_vault_dir();
        let entries = crate::private_vault::load_index(&vault_dir);
        self.private_vault_thumbs.clear();
        for entry in &entries {
            if let Some(png) = crate::private_vault::load_decrypted_thumbnail(&vault_dir, &entry.id)
            {
                if let Ok(dyn_img) = ::image::load_from_memory(&png) {
                    let rgba = dyn_img.to_rgba8();
                    let sz = [rgba.width() as usize, rgba.height() as usize];
                    let color_img = ColorImage::from_rgba_unmultiplied(sz, rgba.as_raw());
                    let tex = ctx.load_texture(
                        format!("pv_thumb_{}", entry.id),
                        color_img,
                        egui::TextureOptions::LINEAR,
                    );
                    self.private_vault_thumbs.insert(entry.id.clone(), tex);
                }
            }
        }
        self.private_vault_entries = entries;
    }

    pub(crate) fn request_unlock_private_vault(&mut self, ctx: &egui::Context) {
        if self.private_vault_unlocked || self.private_vault_checking {
            return;
        }
        self.private_vault_checking = true;
        self.private_vault_error = None;
        let (tx, rx) = mpsc::channel();
        self.private_vault_auth_rx = Some(rx);
        let ctx_c = ctx.clone();
        std::thread::spawn(move || {
            let res = crate::private_vault::verify_windows_hello("Unlock GX Player Private folder");
            let _ = tx.send(res);
            ctx_c.request_repaint();
        });
    }

    fn poll_private_vault(&mut self, ctx: &egui::Context) {
        if let Some(rx) = &self.private_vault_auth_rx {
            if let Ok(res) = rx.try_recv() {
                self.private_vault_checking = false;
                self.private_vault_auth_rx = None;
                match res {
                    Ok(()) => {
                        self.private_vault_unlocked = true;
                        self.refresh_private_vault_index(ctx);
                    }
                    Err(e) => {
                        self.private_vault_error = Some(e);
                    }
                }
            }
        }
        self.poll_transcript_index();
    }

    pub(crate) fn rebuild_transcript_index(&mut self, ctx: &egui::Context) {
        let videos: Vec<(PathBuf, String)> = self
            .items
            .iter()
            .filter(|i| i.path.is_file())
            .map(|i| (i.path.clone(), i.name.clone()))
            .collect();
        if videos.is_empty() {
            return;
        }
        let (tx, rx) = mpsc::channel();
        self.transcript_rx = Some(rx);
        let ctx_c = ctx.clone();
        std::thread::spawn(move || {
            let idx = crate::transcript_index::TranscriptIndex::rebuild_from_videos(
                &videos,
                &crate::transcript_index::ai_subtitles_dir(),
            );
            idx.save(&crate::transcript_index::default_index_file());
            let _ = tx.send(idx);
            ctx_c.request_repaint();
        });
    }

    fn poll_transcript_index(&mut self) {
        if let Some(rx) = &self.transcript_rx {
            if let Ok(idx) = rx.try_recv() {
                self.transcript_index = idx;
                self.transcript_rx = None;
            }
        }
    }

    pub(crate) fn move_video_to_private_vault(&mut self, key: &str, ctx: &egui::Context) {
        let path = PathBuf::from(key);
        if !path.is_file() {
            self.toast("Only local video files can be moved into Private folder".into());
            return;
        }
        if self.current.as_ref().is_some_and(|c| c.source == key) {
            self.video = None;
            if let Some(a) = &mut self.audio {
                a.stop();
            }
            if let Some(mpv) = &mut self.mpv {
                mpv.stop();
            }
            self.current = None;
            self.playing = false;
            self.in_player = false;
        }
        let meta = self.items.iter().find(|it| it.key == key);
        let duration_s = meta
            .and_then(|i| i.info.as_ref())
            .map_or(0.0, |m| m.duration);
        let dims = meta
            .and_then(|i| i.info.as_ref())
            .map_or((0, 0), |m| (m.width, m.height));
        let thumb_png =
            mpv::thumbnail_with_mpv(key, (duration_s * 0.1).clamp(0.5, 15.0)).and_then(|cimg| {
                let mut bytes = Vec::new();
                let mut cur = std::io::Cursor::new(&mut bytes);
                let img = ::image::RgbaImage::from_raw(
                    cimg.size[0] as u32,
                    cimg.size[1] as u32,
                    cimg.as_raw().to_vec(),
                )?;
                ::image::DynamicImage::ImageRgba8(img)
                    .write_to(&mut cur, ::image::ImageFormat::Png)
                    .ok()?;
                Some(bytes)
            });
        let vault_dir = crate::private_vault::default_vault_dir();
        match crate::private_vault::move_file_into_vault(
            &vault_dir,
            &path,
            thumb_png.as_deref(),
            duration_s,
            dims,
        ) {
            Ok(_) => {
                self.items.retain(|it| it.key != key);
                self.s.favorites.remove(key);
                self.s.resume.remove(key);
                self.s.recent_files.retain(|p| !p.eq_ignore_ascii_case(key));
                self.s.save();
                if self.private_vault_unlocked {
                    self.refresh_private_vault_index(ctx);
                }
                self.toast("Moved to Private folder".into());
            }
            Err(e) => {
                self.toast(e);
            }
        }
    }

    pub(crate) fn refresh_recycle_bin(&mut self) {
        let bin_dir = crate::recycle_bin::default_bin_dir();
        self.recycle_bin_entries = crate::recycle_bin::load_index(&bin_dir);
    }

    pub(crate) fn move_video_to_recycle_bin(&mut self, key: &str, batch_label: Option<&str>) {
        let path = PathBuf::from(key);
        if !path.is_file() {
            self.toast("Only local video files can be moved to Recycle Bin".into());
            return;
        }
        let (title, duration_s, dims) = self
            .items
            .iter()
            .find(|it| it.key == key)
            .map(|it| {
                let dur = it.info.as_ref().map_or(0.0, |m| m.duration);
                let dm = it.info.as_ref().map_or((0, 0), |m| (m.width, m.height));
                (it.name.clone(), dur, dm)
            })
            .unwrap_or_else(|| {
                let t = path
                    .file_stem()
                    .and_then(|s| s.to_str())
                    .unwrap_or("Video")
                    .to_string();
                (t, 0.0, (0, 0))
            });

        if self.current.as_ref().is_some_and(|c| c.source == key) {
            self.video = None;
            if let Some(a) = &mut self.audio {
                a.stop();
            }
            if let Some(mpv) = &mut self.mpv {
                mpv.stop();
            }
            self.current = None;
            self.playing = false;
            self.in_player = false;
        }

        if !self.s.recycle_bin_enabled {
            match std::fs::remove_file(&path) {
                Ok(()) => {
                    self.items.retain(|it| it.key != key);
                    self.s.favorites.remove(key);
                    self.s.resume.remove(key);
                    self.s.recent_files.retain(|p| !p.eq_ignore_ascii_case(key));
                    self.s.save();
                    self.toast("Deleted permanently".into());
                }
                Err(e) => self.toast(format!("Delete failed: {e}")),
            }
            return;
        }

        let bin_dir = crate::recycle_bin::default_bin_dir();
        match crate::recycle_bin::move_file_to_bin(
            &bin_dir,
            &path,
            &title,
            duration_s,
            dims,
            batch_label,
            crate::recycle_bin::now_millis(),
        ) {
            Ok(_) => {
                self.items.retain(|it| it.key != key);
                self.s.favorites.remove(key);
                self.s.resume.remove(key);
                self.s.recent_files.retain(|p| !p.eq_ignore_ascii_case(key));
                self.s.save();
                self.refresh_recycle_bin();
                self.toast("Moved to Recycle Bin".into());
            }
            Err(e) => self.toast(e),
        }
    }

    pub(crate) fn restore_recycle_bin_entry(&mut self, id: &str) {
        let bin_dir = crate::recycle_bin::default_bin_dir();
        match crate::recycle_bin::restore_entry(&bin_dir, id) {
            Ok(restored_path) => {
                self.refresh_recycle_bin();
                self.rescan();
                let name = restored_path
                    .file_name()
                    .and_then(|n| n.to_str())
                    .unwrap_or("video");
                self.toast(format!("Restored {name}"));
            }
            Err(e) => {
                self.refresh_recycle_bin();
                self.toast(e);
            }
        }
    }

    pub(crate) fn delete_recycle_bin_forever(&mut self, id: &str) {
        let bin_dir = crate::recycle_bin::default_bin_dir();
        match crate::recycle_bin::delete_forever(&bin_dir, id) {
            Ok(()) => {
                self.refresh_recycle_bin();
                self.toast("Deleted forever".into());
            }
            Err(e) => self.toast(e),
        }
    }

    pub(crate) fn empty_recycle_bin(&mut self) {
        let bin_dir = crate::recycle_bin::default_bin_dir();
        match crate::recycle_bin::empty_bin(&bin_dir) {
            Ok(n) => {
                self.refresh_recycle_bin();
                self.toast(format!("Emptied Recycle Bin ({n} items)"));
            }
            Err(e) => self.toast(e),
        }
    }

    pub(crate) fn clear_selection(&mut self) {
        self.selection_mode = false;
        self.selected_folders.clear();
        self.selected_videos.clear();
        self.show_selection_properties = false;
    }

    pub(crate) fn toggle_folder_selected(&mut self, path: &Path) {
        let pb = path.to_path_buf();
        if !self.selected_folders.remove(&pb) {
            self.selected_folders.insert(pb);
        }
        self.selection_mode = !self.selected_folders.is_empty()
            || !self.selected_videos.is_empty()
            || self.selection_mode;
    }

    pub(crate) fn toggle_video_selected(&mut self, key: &str) {
        if !self.selected_videos.remove(key) {
            self.selected_videos.insert(key.to_string());
        }
        self.selection_mode = !self.selected_folders.is_empty()
            || !self.selected_videos.is_empty()
            || self.selection_mode;
    }

    pub(crate) fn is_folder_excluded(&self, folder: &Path) -> bool {
        self.s
            .excluded_folders
            .iter()
            .any(|ex| folder == ex || folder.starts_with(ex))
    }

    pub(crate) fn folder_has_nomedia(folder: &Path) -> bool {
        folder.join(".nomedia").exists()
    }

    pub(crate) fn selected_item_keys(&self) -> Vec<String> {
        let mut keys = Vec::new();
        let mut seen = HashSet::new();
        for it in &self.items {
            let in_sel_folder = self
                .selected_folders
                .iter()
                .any(|f| &it.folder == f || it.path.starts_with(f));
            if (in_sel_folder || self.selected_videos.contains(&it.key))
                && seen.insert(it.key.clone())
            {
                keys.push(it.key.clone());
            }
        }
        keys
    }

    pub(crate) fn play_selected(&mut self) {
        let keys = self.selected_item_keys();
        if let Some(first_key) = keys.first() {
            if let Some(it) = self.items.iter().find(|i| &i.key == first_key) {
                let src = it.key.clone();
                let name = it.name.clone();
                self.clear_selection();
                if src == demo::SOURCE {
                    self.open_demo();
                } else {
                    self.open_media(src, name);
                }
                return;
            }
        }
        self.toast("No playable videos in selection".into());
    }

    pub(crate) fn toggle_hide_selected_folders(&mut self) {
        if self.selected_folders.is_empty() {
            self.toast("Select one or more folders first".into());
            return;
        }
        let folders: Vec<PathBuf> = self.selected_folders.iter().cloned().collect();
        let all_hidden = folders.iter().all(|f| Self::folder_has_nomedia(f));
        let mut changed = 0usize;
        for f in &folders {
            let marker = f.join(".nomedia");
            if all_hidden {
                if marker.exists() && std::fs::remove_file(&marker).is_ok() {
                    changed += 1;
                }
            } else if f.is_dir() && std::fs::write(&marker, b"").is_ok() {
                changed += 1;
            }
        }
        self.clear_selection();
        self.rescan();
        if all_hidden {
            self.toast(format!("Unhid {changed} folder(s)"));
        } else {
            self.toast(format!("Hid {changed} folder(s) with .nomedia"));
        }
    }

    pub(crate) fn move_selected_to_private_vault(&mut self, ctx: &egui::Context) {
        let keys = self.selected_item_keys();
        if keys.is_empty() {
            self.toast("No videos selected".into());
            return;
        }
        for key in &keys {
            if key != demo::SOURCE {
                self.move_video_to_private_vault(key, ctx);
            }
        }
        self.clear_selection();
    }

    pub(crate) fn move_selected_to_recycle_bin(&mut self) {
        let keys = self.selected_item_keys();
        if keys.is_empty() {
            self.toast("No videos selected".into());
            return;
        }
        let label = if self.selected_folders.len() == 1 {
            self.selected_folders
                .iter()
                .next()
                .and_then(|p| p.file_name())
                .map(|n| n.to_string_lossy().to_string())
        } else if self.selected_folders.len() > 1 {
            Some(format!("{} folders", self.selected_folders.len()))
        } else {
            None
        };
        for key in &keys {
            if key != demo::SOURCE {
                self.move_video_to_recycle_bin(key, label.as_deref());
            }
        }
        self.clear_selection();
    }

    pub(crate) fn exclude_selected_folders(&mut self) {
        if self.selected_folders.is_empty() {
            return;
        }
        let mut added = 0usize;
        for f in self.selected_folders.iter() {
            if !self.s.excluded_folders.contains(f) {
                self.s.excluded_folders.push(f.clone());
                added += 1;
            }
            if self
                .folder_filter
                .as_ref()
                .is_some_and(|cur| cur == f || cur.starts_with(f))
            {
                self.folder_filter = None;
            }
            if self
                .explorer_dir
                .as_ref()
                .is_some_and(|cur| cur == f || cur.starts_with(f))
            {
                self.explorer_dir = None;
            }
        }
        self.s.save();
        self.clear_selection();
        self.toast(format!("Excluded {added} folder(s) from library"));
    }

    pub(crate) fn on_downloader_input_changed(&mut self, new_raw: String) {
        let trimmed = new_raw.trim().to_string();
        if let Some(extracted) = crate::link_downloader::extract_first_http_url(&trimmed) {
            let final_val =
                if trimmed.contains(char::is_whitespace) || trimmed.len() > extracted.len() + 10 {
                    extracted
                } else {
                    new_raw
                };
            self.downloader_url_input = final_val;
            self.downloader_input_changed_at = Some(Instant::now());
        } else {
            self.downloader_url_input = new_raw;
            self.downloader_input_changed_at = None;
        }
    }

    pub(crate) fn start_downloader_preview(
        &mut self,
        stream_url: &str,
        audio_url: Option<&str>,
        ctx: &egui::Context,
    ) {
        self.stop_downloader_preview();
        let Some(tools) = self.tools.clone() else {
            self.toast("Install FFmpeg for inline video preview, or click Watch in Player".into());
            return;
        };
        let preview_ua = self
            .detected_playlist
            .as_ref()
            .and_then(|d| {
                d.http_headers.iter().find_map(|h| {
                    let (k, v) = h.split_once(':')?;
                    if k.trim().eq_ignore_ascii_case("user-agent") {
                        Some(v.trim().to_string())
                    } else {
                        None
                    }
                })
            })
            .filter(|s| !s.is_empty())
            .unwrap_or_else(|| self.s.http_user_agent.clone());
        let params = VideoParams {
            source: stream_url.to_string(),
            start: 0.0,
            width: 640,
            height: 360,
            fps: 24.0,
            hw: self.s.hw_decode,
            filters: String::new(),
            hq: false,
            user_agent: Some(preview_ua.clone()),
        };
        let Some(dec) = VideoDecoder::start(&tools, &params) else {
            self.toast("Could not start inline preview — use Watch in Player".into());
            return;
        };
        let audio_src = audio_url.unwrap_or(stream_url);
        let mut audio_out = self.downloader_preview_audio.take().or_else(AudioOut::new);
        if let Some(a) = &mut audio_out {
            let ap = AudioParams {
                source: audio_src.to_string(),
                start: 0.0,
                speed: 1.0,
                track: 0,
                eq: None,
                bass: 0.0,
                night: false,
                pad: 0.0,
                fade_in: false,
                dialogue: false,
                spatial: false,
                mono: false,
                reverse_stereo: false,
                reverb: 0,
                normalize: false,
                user_agent: Some(preview_ua),
            };
            a.set_volume(if self.downloader_preview_muted {
                0.0
            } else {
                0.85
            });
            a.start(&tools, &ap);
        }
        self.downloader_preview_decoder = Some(dec);
        self.downloader_preview_audio = audio_out;
        self.downloader_preview_audio_started = false;
        self.downloader_preview_source = Some(stream_url.to_string());
        self.downloader_preview_started_at = Some(Instant::now());
        self.downloader_preview_active = true;
        ctx.request_repaint_after(ms(16));
    }

    pub(crate) fn stop_downloader_preview(&mut self) {
        self.downloader_preview_active = false;
        self.downloader_preview_decoder = None;
        self.downloader_preview_pending = None;
        self.downloader_preview_tex = None;
        self.downloader_preview_started_at = None;
        self.downloader_preview_source = None;
        self.downloader_preview_audio_started = false;
        if let Some(a) = &mut self.downloader_preview_audio {
            a.stop();
        }
    }

    pub(crate) fn toggle_downloader_preview_mute(&mut self) {
        self.downloader_preview_muted = !self.downloader_preview_muted;
        if let Some(a) = &mut self.downloader_preview_audio {
            a.set_volume(if self.downloader_preview_muted {
                0.0
            } else {
                0.85
            });
        }
    }

    fn pump_downloader_preview(&mut self, ctx: &egui::Context) {
        if !self.downloader_preview_active {
            return;
        }
        if let Some(a) = &mut self.downloader_preview_audio {
            if !self.downloader_preview_audio_started && a.ready() {
                a.set_volume(if self.downloader_preview_muted {
                    0.0
                } else {
                    0.85
                });
                a.play();
                self.downloader_preview_audio_started = true;
            }
        }
        let elapsed = self
            .downloader_preview_started_at
            .map(|t| t.elapsed().as_secs_f64())
            .unwrap_or(0.0);
        let mut eof = false;
        let mut latest: Option<VideoFrame> = None;
        if let Some(dec) = &self.downloader_preview_decoder {
            loop {
                if self.downloader_preview_pending.is_none() {
                    match dec.rx.try_recv() {
                        Ok(f) => self.downloader_preview_pending = Some(f),
                        Err(TryRecvError::Empty) => break,
                        Err(TryRecvError::Disconnected) => {
                            eof = true;
                            break;
                        }
                    }
                }
                match &self.downloader_preview_pending {
                    Some(f) if f.pts <= elapsed + 0.02 => {
                        latest = self.downloader_preview_pending.take();
                    }
                    _ => break,
                }
            }
        }
        if let Some(f) = latest {
            let img = ColorImage::from_rgba_unmultiplied([f.w, f.h], &f.rgba);
            match &mut self.downloader_preview_tex {
                Some(t) => t.set(img, TextureOptions::LINEAR),
                None => {
                    self.downloader_preview_tex =
                        Some(ctx.load_texture("downloader-preview", img, TextureOptions::LINEAR));
                }
            }
        }
        if eof
            && self.downloader_preview_pending.is_none()
            && !self
                .downloader_preview_audio
                .as_ref()
                .is_some_and(|a| a.busy())
        {
            self.stop_downloader_preview();
            return;
        }
        ctx.request_repaint_after(ms(16));
    }

    pub(crate) fn inspect_link_or_playlist(&mut self, url: &str, ctx: &egui::Context) {
        let Some(clean) = crate::link_downloader::normalize_input_url(url) else {
            self.downloader_error = Some("Enter a valid http:// or https:// link".into());
            return;
        };
        self.stop_downloader_preview();
        self.downloader_last_auto_url = clean.clone();
        self.downloader_input_changed_at = None;
        self.downloader_inspecting = true;
        self.downloader_error = None;
        self.downloader_thumb = None;
        self.downloader_thumb_rx = None;
        let (tx, rx) = mpsc::channel();
        self.downloader_inspect_rx = Some(rx);
        let ua = self.s.http_user_agent.clone();
        let ctx_c = ctx.clone();
        std::thread::spawn(move || {
            let res = crate::link_downloader::inspect_url(&clean, &ua);
            let _ = tx.send(res);
            ctx_c.request_repaint();
        });
    }

    pub(crate) fn enqueue_link_download(
        &mut self,
        url: &str,
        title_hint: &str,
        quality: crate::link_downloader::DownloadQuality,
        ctx: &egui::Context,
    ) {
        let selected_video = self
            .detected_playlist
            .as_ref()
            .filter(|d| {
                d.source_url == url.trim() || d.direct_media_url.as_deref() == Some(url.trim())
            })
            .and_then(|d| d.video_qualities.get(self.downloader_selected_video_idx))
            .cloned();
        let selected_audio = self
            .detected_playlist
            .as_ref()
            .filter(|d| {
                d.source_url == url.trim() || d.direct_media_url.as_deref() == Some(url.trim())
            })
            .and_then(|d| d.audio_qualities.get(self.downloader_selected_audio_idx))
            .cloned();
        let headers = self
            .detected_playlist
            .as_ref()
            .map(|d| d.http_headers.clone())
            .unwrap_or_default();
        self.enqueue_link_download_with_options(
            url,
            title_hint,
            self.downloader_mode,
            quality,
            selected_video,
            self.downloader_audio_preset,
            selected_audio,
            self.downloader_audio_format,
            self.downloader_video_format,
            headers,
            ctx,
        );
    }

    #[allow(clippy::too_many_arguments)]
    pub(crate) fn enqueue_link_download_with_options(
        &mut self,
        url: &str,
        title_hint: &str,
        mode: crate::link_downloader::DownloadMode,
        quality: crate::link_downloader::DownloadQuality,
        selected_video: Option<crate::link_downloader::VideoQualityOption>,
        audio_preset: crate::link_downloader::AudioQualityPreset,
        selected_audio: Option<crate::link_downloader::AudioQualityOption>,
        audio_format: crate::link_downloader::AudioOutputFormat,
        video_format: crate::link_downloader::VideoOutputFormat,
        http_headers: Vec<String>,
        ctx: &egui::Context,
    ) {
        let Some(clean) = crate::link_downloader::normalize_input_url(url) else {
            self.toast("Enter a valid http:// or https:// link".into());
            return;
        };
        if self.download_event_tx.is_none() {
            let (tx, rx) = mpsc::channel();
            self.download_event_tx = Some(tx);
            self.download_event_rx = Some(rx);
        }
        let Some(tx) = self.download_event_tx.clone() else {
            return;
        };
        let platform = crate::link_downloader::classify_url(&clean);
        let id = crate::link_downloader::next_download_id();
        let title = if title_hint.trim().is_empty() {
            clean
                .rsplit('/')
                .next()
                .and_then(|s| s.split('?').next())
                .filter(|s| !s.is_empty())
                .unwrap_or(platform.label())
                .to_string()
        } else {
            title_hint.to_string()
        };
        let is_audio = mode == crate::link_downloader::DownloadMode::AudioOnly
            || quality == crate::link_downloader::DownloadQuality::AudioOnly;
        let quality_summary = if is_audio {
            format!(
                "{} {} ({})",
                audio_format.label(),
                selected_audio
                    .as_ref()
                    .map(|a| a.label.as_str())
                    .unwrap_or_else(|| audio_preset.short_label()),
                audio_preset.short_label()
            )
        } else {
            format!(
                "{} · {}",
                selected_video
                    .as_ref()
                    .map(|v| v.label.as_str())
                    .unwrap_or_else(|| quality.label()),
                video_format.label()
            )
        };
        let cancel = std::sync::Arc::new(std::sync::atomic::AtomicBool::new(false));
        let job = crate::link_downloader::DownloadJob {
            id: id.clone(),
            url: clean.clone(),
            title: title.clone(),
            platform,
            quality,
            status: crate::link_downloader::DownloadStatus::Queued,
            progress: 0.0,
            speed_text: "Starting…".into(),
            output_path: None,
            cancel: cancel.clone(),
            mode,
            quality_summary: quality_summary.clone(),
            is_audio,
            asset_kind: if is_audio {
                crate::link_downloader::MediaAssetKind::Audio
            } else {
                match platform {
                    crate::link_downloader::PlatformKind::DirectImage => {
                        crate::link_downloader::MediaAssetKind::Image
                    }
                    crate::link_downloader::PlatformKind::DirectFile => {
                        crate::link_downloader::MediaAssetKind::File
                    }
                    _ => crate::link_downloader::MediaAssetKind::Video,
                }
            },
        };
        self.download_jobs.insert(0, job);
        let out_dir = self
            .s
            .download_dir
            .clone()
            .unwrap_or_else(crate::link_downloader::default_downloads_dir);
        let ua = self.s.http_user_agent.clone();
        let tools = self.tools.clone();
        let ctx_c = ctx.clone();
        std::thread::spawn(move || {
            let res =
                crate::link_downloader::execute_download(crate::link_downloader::DownloadRequest {
                    job_id: &id,
                    url: &clean,
                    title_hint: &title,
                    mode,
                    quality,
                    selected_video,
                    audio_preset,
                    selected_audio,
                    audio_format,
                    video_format,
                    asset_kind: None,
                    http_headers: &http_headers,
                    output_dir: &out_dir,
                    user_agent: &ua,
                    tools: tools.as_ref(),
                    cancel: &cancel,
                    tx: &tx,
                });
            let _ = tx.send(crate::link_downloader::DownloadEvent::Finished { id, result: res });
            ctx_c.request_repaint();
        });
        self.toast(format!(
            "Downloading ({}) from {}",
            quality_summary,
            platform.label()
        ));
    }

    pub(crate) fn enqueue_detected_asset(
        &mut self,
        asset: &crate::link_downloader::DetectedAsset,
        ctx: &egui::Context,
    ) {
        use crate::link_downloader::{
            classify_url, default_downloads_dir, execute_download, next_download_id,
            normalize_input_url, DownloadEvent, DownloadJob, DownloadMode, DownloadQuality,
            DownloadRequest, DownloadStatus, MediaAssetKind,
        };
        let Some(clean) = normalize_input_url(&asset.url) else {
            self.toast("Invalid asset URL".into());
            return;
        };
        if self.download_event_tx.is_none() {
            let (tx, rx) = mpsc::channel();
            self.download_event_tx = Some(tx);
            self.download_event_rx = Some(rx);
        }
        let Some(tx) = self.download_event_tx.clone() else {
            return;
        };
        let platform = classify_url(&clean);
        let id = next_download_id();
        let is_audio = asset.kind == MediaAssetKind::Audio;
        let mode = if is_audio {
            DownloadMode::AudioOnly
        } else {
            DownloadMode::Video
        };
        let mut headers = asset.http_headers.clone();
        if let Some(host) = clean
            .split("://")
            .nth(1)
            .and_then(|s| s.split('/').next())
            .map(|h| h.to_ascii_lowercase())
        {
            if let Some(cookie) = self.browser_cookies.get(&host) {
                if !headers
                    .iter()
                    .any(|h| h.to_ascii_lowercase().starts_with("cookie:"))
                {
                    headers.push(format!("Cookie: {cookie}"));
                }
            }
        }
        let summary = format!(
            "{} · {}",
            asset.kind.label(),
            asset.ext.to_ascii_uppercase()
        );
        let cancel = std::sync::Arc::new(std::sync::atomic::AtomicBool::new(false));
        let job = DownloadJob {
            id: id.clone(),
            url: clean.clone(),
            title: asset.title.clone(),
            platform,
            quality: if is_audio {
                DownloadQuality::AudioOnly
            } else {
                DownloadQuality::Best
            },
            status: DownloadStatus::Queued,
            progress: 0.0,
            speed_text: "Starting…".into(),
            output_path: None,
            cancel: cancel.clone(),
            mode,
            quality_summary: summary,
            is_audio,
            asset_kind: asset.kind,
        };
        self.download_jobs.insert(0, job);
        let out_dir = self
            .s
            .download_dir
            .clone()
            .unwrap_or_else(default_downloads_dir);
        let ua = self.s.http_user_agent.clone();
        let tools = self.tools.clone();
        let ctx_c = ctx.clone();
        let title_owned = asset.title.clone();
        let kind = asset.kind;
        let audio_preset = self.downloader_audio_preset;
        let audio_format = self.downloader_audio_format;
        let video_format = self.downloader_video_format;
        std::thread::spawn(move || {
            let res = execute_download(DownloadRequest {
                job_id: &id,
                url: &clean,
                title_hint: &title_owned,
                mode,
                quality: if is_audio {
                    DownloadQuality::AudioOnly
                } else {
                    DownloadQuality::Best
                },
                selected_video: None,
                audio_preset,
                selected_audio: None,
                audio_format,
                video_format,
                asset_kind: Some(kind),
                http_headers: &headers,
                output_dir: &out_dir,
                user_agent: &ua,
                tools: tools.as_ref(),
                cancel: &cancel,
                tx: &tx,
            });
            let _ = tx.send(DownloadEvent::Finished { id, result: res });
            ctx_c.request_repaint();
        });
    }

    fn merge_browser_asset(&mut self, incoming: crate::link_downloader::DetectedAsset) {
        if let Some(existing) = self
            .browser_captured_assets
            .iter_mut()
            .find(|a| a.url == incoming.url)
        {
            if existing.width.is_none() && incoming.width.is_some() {
                existing.width = incoming.width;
                existing.height = incoming.height;
            }
            if existing.title.len() < incoming.title.len() && !incoming.title.is_empty() {
                existing.title = incoming.title;
            }
            if existing.mime_type.is_none() && incoming.mime_type.is_some() {
                existing.mime_type = incoming.mime_type;
            }
            return;
        }
        if self.browser_captured_assets.len() < 600 {
            self.browser_captured_assets.push(incoming);
        }
    }

    pub(crate) fn open_external_path(&self, path: &Path) {
        #[cfg(windows)]
        {
            use std::os::windows::process::CommandExt;
            let _ = std::process::Command::new("cmd")
                .args(["/C", "start", "", &path.to_string_lossy()])
                .creation_flags(0x0800_0000)
                .spawn();
        }
        #[cfg(not(windows))]
        {
            let _ = path;
        }
    }

    fn poll_link_downloader(&mut self, ctx: &egui::Context) {
        self.browser_webview.finish_pending_init();
        let browser_events = self.browser_webview.poll_events();
        for bev in browser_events {
            match bev {
                crate::browser_webview::BrowserEvent::NavStarted(u) => {
                    if !u.is_empty() && u != self.browser_url_input {
                        self.browser_url_input = u.clone();
                        self.browser_captured_assets.clear();
                    }
                }
                crate::browser_webview::BrowserEvent::NavCompleted { url, .. } => {
                    if !url.is_empty() {
                        self.browser_url_input = url.clone();
                        self.browser_webview.request_cookies(&url);
                    }
                }
                crate::browser_webview::BrowserEvent::UrlChanged(u) => {
                    if !u.is_empty() {
                        self.browser_url_input = u;
                    }
                }
                crate::browser_webview::BrowserEvent::AssetCaptured(a) => {
                    self.merge_browser_asset(a);
                }
                crate::browser_webview::BrowserEvent::AssetsBatch(items) => {
                    for a in items {
                        self.merge_browser_asset(a);
                    }
                }
                crate::browser_webview::BrowserEvent::DownloadRequested { url, filename } => {
                    let kind = crate::link_downloader::classify_asset_kind_from_url(&url, None)
                        .unwrap_or(crate::link_downloader::MediaAssetKind::File);
                    let ext = crate::link_downloader::url_ext_lower(&url);
                    let asset = crate::link_downloader::DetectedAsset {
                        id: format!("dl_click_{}", self.download_jobs.len()),
                        kind,
                        title: if filename.is_empty() {
                            url.rsplit('/')
                                .next()
                                .and_then(|s| s.split(['?', '#']).next())
                                .unwrap_or("Browser Download")
                                .to_string()
                        } else {
                            filename
                        },
                        url: url.clone(),
                        ext: if ext.is_empty() { "bin".into() } else { ext },
                        mime_type: None,
                        size_bytes: None,
                        width: None,
                        height: None,
                        thumbnail_url: None,
                        source: "Browser Click".into(),
                        http_headers: vec![format!(
                            "Referer: {}",
                            self.browser_webview.current_url
                        )],
                        selected: true,
                    };
                    self.enqueue_detected_asset(&asset, ctx);
                    self.toast(format!("Downloading {}", asset.title));
                }
                crate::browser_webview::BrowserEvent::CookiesFetched { url, cookie_header } => {
                    if let Some(host) = url
                        .split("://")
                        .nth(1)
                        .and_then(|s| s.split('/').next())
                        .map(|h| h.to_ascii_lowercase())
                    {
                        self.browser_cookies.insert(host, cookie_header);
                    }
                }
                _ => {}
            }
        }
        if self.in_player
            || self.s.home_view != HomeViewTab::Downloader
            || !self.downloader_tab_browser
            || self.show_url
            || self.show_update_dialog
            || self.show_current_update
            || self.show_home_jam_sheet
            || self.show_actions_menu
            || self.show_sort_menu
            || self.show_new_folder
        {
            self.browser_webview.hide();
        }
        if let Some(rx) = &self.downloader_inspect_rx {
            if let Ok(res) = rx.try_recv() {
                self.downloader_inspecting = false;
                self.downloader_inspect_rx = None;
                match res {
                    Ok(info) => {
                        self.downloader_error = None;
                        self.downloader_selected_video_idx = 0;
                        self.downloader_selected_audio_idx = 0;
                        if let Some(t_url) = info.thumbnail_url.clone() {
                            let (tx, rx_thumb) = mpsc::channel();
                            self.downloader_thumb_rx = Some(rx_thumb);
                            let ua = self.s.http_user_agent.clone();
                            let headers = info.http_headers.clone();
                            let ctx_c = ctx.clone();
                            std::thread::spawn(move || {
                                let bytes = crate::link_downloader::fetch_thumbnail_bytes(
                                    &t_url, &ua, &headers,
                                );
                                let _ = tx.send(bytes);
                                ctx_c.request_repaint();
                            });
                        }
                        self.detected_playlist = Some(info);
                    }
                    Err(e) => {
                        self.downloader_error = Some(e);
                    }
                }
            }
        }
        if let Some(rx) = &self.downloader_thumb_rx {
            if let Ok(maybe_bytes) = rx.try_recv() {
                self.downloader_thumb_rx = None;
                if let Some(bytes) = maybe_bytes {
                    if let Ok(dyn_img) = image::load_from_memory(&bytes) {
                        let rgba = dyn_img.to_rgba8();
                        let size = [rgba.width() as usize, rgba.height() as usize];
                        let color_img = ColorImage::from_rgba_unmultiplied(size, &rgba);
                        self.downloader_thumb = Some(ctx.load_texture(
                            "downloader-thumb",
                            color_img,
                            TextureOptions::LINEAR,
                        ));
                    }
                }
            }
        }

        // Debounced auto-inspection when typing/pasting a link inside Downloader or Explorer
        if !self.in_player
            && matches!(
                self.s.home_view,
                HomeViewTab::Downloader | HomeViewTab::Explorer
            )
            && !self.downloader_inspecting
        {
            if let Some(changed_at) = self.downloader_input_changed_at {
                if changed_at.elapsed() >= ms(450) {
                    self.downloader_input_changed_at = None;
                    if let Some(norm) =
                        crate::link_downloader::normalize_input_url(&self.downloader_url_input)
                    {
                        let already_loaded = self
                            .detected_playlist
                            .as_ref()
                            .is_some_and(|d| d.source_url == norm);
                        if norm != self.downloader_last_auto_url && !already_loaded {
                            self.inspect_link_or_playlist(&norm, ctx);
                        }
                    }
                } else {
                    ctx.request_repaint_after(ms(100));
                }
            }
        }

        // Clipboard URL auto-detection in Downloader / Explorer / URL dialog
        if self.downloader_auto_clipboard_enabled
            && !self.in_player
            && (self.show_url
                || matches!(
                    self.s.home_view,
                    HomeViewTab::Downloader | HomeViewTab::Explorer
                ))
        {
            let due = self
                .downloader_last_clip_check
                .is_none_or(|t| t.elapsed() >= ms(1200));
            if due {
                self.downloader_last_clip_check = Some(Instant::now());
                if let Some(clip) = crate::link_downloader::read_clipboard_text() {
                    if let Some(url) = crate::link_downloader::extract_first_http_url(&clip) {
                        let same_as_input = url == self.downloader_url_input.trim()
                            || (self.show_url && url == self.url.trim());
                        let dismissed = self
                            .downloader_clip_dismissed
                            .as_deref()
                            .is_some_and(|d| d == url);
                        if !same_as_input && !dismissed {
                            self.downloader_clip_candidate = Some(url.clone());
                            // Auto-fill if Downloader input is blank
                            if self.s.home_view == HomeViewTab::Downloader
                                && self.downloader_url_input.trim().is_empty()
                                && self.detected_playlist.is_none()
                                && !self.downloader_inspecting
                            {
                                self.downloader_url_input = url.clone();
                                self.inspect_link_or_playlist(&url, ctx);
                            }
                        }
                    }
                }
            }
        }

        self.pump_downloader_preview(ctx);

        let mut completed_any = false;
        if let Some(rx) = &self.download_event_rx {
            while let Ok(ev) = rx.try_recv() {
                match ev {
                    crate::link_downloader::DownloadEvent::Progress {
                        id,
                        progress,
                        speed_text,
                        status,
                        title,
                    } => {
                        if let Some(job) = self.download_jobs.iter_mut().find(|j| j.id == id) {
                            job.progress = progress;
                            job.speed_text = speed_text;
                            job.status = status;
                            if let Some(t) = title {
                                job.title = t;
                            }
                        }
                    }
                    crate::link_downloader::DownloadEvent::Finished { id, result } => {
                        if let Some(job) = self.download_jobs.iter_mut().find(|j| j.id == id) {
                            match result {
                                Ok(path) => {
                                    job.status = crate::link_downloader::DownloadStatus::Completed;
                                    job.progress = 1.0;
                                    job.speed_text = "Completed".into();
                                    if let Some(fname) = path.file_stem().and_then(|s| s.to_str()) {
                                        job.title = fname.to_string();
                                    }
                                    job.output_path = Some(path.clone());
                                    if let Some(parent) = path.parent() {
                                        let p_buf = parent.to_path_buf();
                                        if !self.s.folders.contains(&p_buf) {
                                            self.s.folders.push(p_buf);
                                            self.s.save();
                                        }
                                    }
                                    completed_any = true;
                                }
                                Err(e) => {
                                    if job.cancel.load(std::sync::atomic::Ordering::Relaxed) {
                                        job.status =
                                            crate::link_downloader::DownloadStatus::Cancelled;
                                        job.speed_text = "Cancelled".into();
                                    } else {
                                        job.status = crate::link_downloader::DownloadStatus::Failed(
                                            e.clone(),
                                        );
                                        job.speed_text = e;
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if completed_any {
            self.rescan();
            self.toast("Download completed and added to library".into());
        }
    }

    pub(crate) fn refresh_hidden_and_statuses(&mut self, ctx: &egui::Context) {
        if self.hidden_status_scanning {
            return;
        }
        self.hidden_status_scanning = true;
        let (tx, rx) = mpsc::channel();
        self.hidden_status_rx = Some(rx);
        let mut roots = self.s.folders.clone();
        if let Some(home) = std::env::var_os("USERPROFILE")
            .or_else(|| std::env::var_os("HOME"))
            .map(PathBuf::from)
        {
            for sub in ["Videos", "Downloads", "Pictures", "Documents"] {
                let p = home.join(sub);
                if p.is_dir() && !roots.contains(&p) {
                    roots.push(p);
                }
            }
        }
        let custom_status = self.s.custom_status_folders.clone();
        let saved_dir = crate::hidden_status::default_saved_status_dir();
        let ctx_c = ctx.clone();
        std::thread::spawn(move || {
            let (status_dirs, status_items) =
                crate::hidden_status::scan_status_items(&custom_status, &saved_dir);
            let hidden_items = crate::hidden_status::scan_hidden_media(&roots, 5);
            let _ = tx.send(crate::hidden_status::HiddenStatusScanResult {
                hidden_items,
                status_items,
                status_dirs,
            });
            ctx_c.request_repaint();
        });
    }

    fn poll_hidden_status(&mut self) {
        if let Some(rx) = &self.hidden_status_rx {
            if let Ok(res) = rx.try_recv() {
                self.hidden_status_scanning = false;
                self.hidden_status_rx = None;
                self.hidden_media_items = res.hidden_items;
                self.status_items = res.status_items;
                self.status_dirs = res.status_dirs;
            }
        }
    }

    pub(crate) fn save_status_item(&mut self, idx: usize) {
        let Some(item) = self.status_items.get(idx).cloned() else {
            return;
        };
        let saved_dir = crate::hidden_status::default_saved_status_dir();
        match crate::hidden_status::save_status_item(&item, &saved_dir) {
            Ok(_) => {
                if let Some(it) = self.status_items.get_mut(idx) {
                    it.already_saved = true;
                }
                if !self.s.folders.contains(&saved_dir) {
                    self.s.folders.push(saved_dir);
                    self.s.save();
                }
                self.rescan();
                self.toast(format!("Saved {}", item.name));
            }
            Err(e) => self.toast(e),
        }
    }

    pub(crate) fn save_all_statuses(&mut self) {
        let saved_dir = crate::hidden_status::default_saved_status_dir();
        let mut count = 0usize;
        for item in &mut self.status_items {
            if !item.already_saved
                && crate::hidden_status::save_status_item(item, &saved_dir).is_ok()
            {
                item.already_saved = true;
                count += 1;
            }
        }
        if count > 0 {
            if !self.s.folders.contains(&saved_dir) {
                self.s.folders.push(saved_dir);
                self.s.save();
            }
            self.rescan();
            self.toast(format!("Saved {count} status item(s)"));
        } else {
            self.toast("All discovered statuses are already saved".into());
        }
    }

    pub(crate) fn start_net_discovery(&mut self, ctx: &egui::Context) {
        if self.net_shares.discovering {
            return;
        }
        self.net_shares.discovering = true;
        let (tx, rx) = mpsc::channel();
        self.net_shares.discover_rx = Some(rx);
        let ctx_c = ctx.clone();
        std::thread::spawn(move || {
            let found = crate::network_shares::discover_lan_servers(Duration::from_secs(2));
            let _ = tx.send(found);
            ctx_c.request_repaint();
        });
    }

    pub(crate) fn open_net_server_path(
        &mut self,
        server: crate::network_shares::NetworkServerConfig,
        label: String,
        path_or_id: String,
        reset_stack: bool,
        ctx: &egui::Context,
    ) {
        self.net_shares.active_server_id = Some(server.id.clone());
        if reset_stack {
            self.net_shares.nav_stack.clear();
        }
        if !path_or_id.is_empty() || self.net_shares.nav_stack.is_empty() {
            self.net_shares.nav_stack.push((label, path_or_id.clone()));
        }
        self.net_shares.browsing = true;
        self.net_shares.browse_error = None;
        let (tx, rx) = mpsc::channel();
        self.net_shares.browse_rx = Some(rx);
        let ctx_c = ctx.clone();
        std::thread::spawn(move || {
            let res = crate::network_shares::browse_server(&server, &path_or_id);
            let _ = tx.send(res);
            ctx_c.request_repaint();
        });
    }

    fn poll_net_shares(&mut self) {
        if let Some(rx) = &self.net_shares.discover_rx {
            if let Ok(found) = rx.try_recv() {
                self.net_shares.discovered = found;
                self.net_shares.discovering = false;
                self.net_shares.discover_rx = None;
            }
        }
        if let Some(rx) = &self.net_shares.browse_rx {
            if let Ok(res) = rx.try_recv() {
                self.net_shares.browsing = false;
                self.net_shares.browse_rx = None;
                match res {
                    Ok(entries) => {
                        self.net_shares.entries = entries;
                        self.net_shares.browse_error = None;
                    }
                    Err(e) => {
                        self.net_shares.entries.clear();
                        self.net_shares.browse_error = Some(e);
                    }
                }
            }
        }
    }

    pub(crate) fn check_for_updates(&mut self, manual: bool) {
        if self.update_checking || self.update_downloading {
            return;
        }
        self.update_checking = true;
        self.update_error = None;
        if manual {
            self.update_status = Some("Checking for updates…".into());
        }
        let (tx, rx) = mpsc::channel();
        self.update_rx = Some(rx);
        std::thread::spawn(move || {
            let res = update::check_for_updates(update::CURRENT_VERSION);
            let _ = tx.send(UpdateEvent::CheckDone(res));
        });
    }

    pub(crate) fn start_update_download(&mut self) {
        if self.update_downloading {
            return;
        }
        let Some(info) = self.update_available.clone() else {
            return;
        };
        if !info.has_direct_exe {
            if let Err(e) = update::open_release_in_browser(&info.download_url) {
                self.update_error = Some(format!("Couldn't open release page: {e}"));
            }
            return;
        }
        self.update_downloading = true;
        self.update_progress = 0.04;
        self.update_error = None;
        let (tx, rx) = mpsc::channel();
        self.update_rx = Some(rx);
        std::thread::spawn(move || {
            let res = update::download_exe_update(&info.download_url, &info.sha256, &tx);
            let _ = tx.send(UpdateEvent::DownloadDone(res));
        });
    }

    fn poll_updates(&mut self, ctx: &egui::Context) {
        let Some(rx) = self.update_rx.take() else {
            return;
        };
        let mut keep = true;
        loop {
            match rx.try_recv() {
                Ok(UpdateEvent::CheckDone(res)) => {
                    self.update_checking = false;
                    keep = false;
                    match res {
                        Ok(Some(info)) => {
                            self.update_status =
                                Some(format!("Update available: v{}", info.version_name));
                            self.update_available = Some(info);
                            self.show_update_dialog = true;
                        }
                        Ok(None) => {
                            if self.update_status.is_some() {
                                self.update_status =
                                    Some(format!("Up to date (v{})", update::CURRENT_VERSION));
                                self.toast(format!(
                                    "You're on the latest version (v{})",
                                    update::CURRENT_VERSION
                                ));
                            }
                        }
                        Err(err) => {
                            if self.update_status.is_some() {
                                self.update_status = Some("Unable to check updates".into());
                                self.toast(format!("Update check failed: {err}"));
                            }
                            self.update_error = Some(err);
                        }
                    }
                }
                Ok(UpdateEvent::DownloadProgress(p)) => {
                    self.update_progress = p;
                }
                Ok(UpdateEvent::DownloadDone(res)) => {
                    self.update_downloading = false;
                    keep = false;
                    match res {
                        Ok(staged) => match update::apply_windows_update_and_relaunch(&staged) {
                            Ok(()) => {
                                self.show_update_dialog = false;
                                ctx.send_viewport_cmd(ViewportCommand::Close);
                            }
                            Err(e) => {
                                self.update_error = Some(format!("Couldn't apply update: {e}"));
                            }
                        },
                        Err(e) => {
                            self.update_error = Some(format!("Download failed: {e}"));
                        }
                    }
                }
                Err(TryRecvError::Empty) => break,
                Err(TryRecvError::Disconnected) => {
                    self.update_checking = false;
                    self.update_downloading = false;
                    keep = false;
                    break;
                }
            }
        }
        if keep {
            self.update_rx = Some(rx);
            ctx.request_repaint();
        }
    }

    fn poll_jam(&mut self, ctx: &egui::Context) {
        let was_active = self.jam.snap.active;
        let prev_duck = self.jam.snap.video_duck_factor;
        let is_jam_loopback = self
            .current
            .as_ref()
            .is_some_and(|c| c.source.starts_with("http://127.0.0.1:"));
        let can_apply_sync = self.jam.snap.is_host
            || matches!(self.jam.snap.phase, crate::jam::JamPhaseView::InSession)
            || is_jam_loopback;
        let events = self.jam.poll_events();
        for ev in events {
            match ev {
                JamEvent::ApplyPlay => {
                    if can_apply_sync {
                        self.set_playing(true);
                    }
                }
                JamEvent::ApplyPause => {
                    if can_apply_sync {
                        self.set_playing(false);
                    }
                }
                JamEvent::ApplySeek(ms) => {
                    if can_apply_sync {
                        let target_sec = (ms.max(0) as f64) / 1000.0;
                        if (self.pos() - target_sec).abs() > 0.16 || self.ended || ms == 0 {
                            self.seek_direct(target_sec);
                        }
                    }
                }
                JamEvent::ApplyRate(rate) => {
                    if can_apply_sync {
                        let target = m::clamp_speed(rate as f64);
                        if (self.speed - target).abs() > 0.002 {
                            self.speed = target;
                            if self.using_mpv() {
                                self.apply_rate(false);
                            } else {
                                let base = self
                                    .audio
                                    .as_ref()
                                    .map(|a| a.base_speed() as f64)
                                    .unwrap_or(target);
                                let restart_audio = (target - base).abs() > 0.14;
                                self.apply_rate(restart_audio);
                            }
                        }
                    }
                }
                JamEvent::ModeBStreamReady(source, title) => {
                    self.open_media(source, title);
                    self.jam.send(JamCmd::EnterPlayer);
                    self.show_home_jam_sheet = false;
                    self.show_player_jam_popup = false;
                    self.in_player = true;
                    self.toast("Streaming encrypted video from host".into());
                }
                JamEvent::LinkStreamReady(resolved) => {
                    self.jam_opening_resolved_link = true;
                    self.open_media_with_options(
                        resolved.stream_url,
                        resolved.title.clone(),
                        resolved.http_headers,
                        resolved.audio_url,
                    );
                    self.jam.send(JamCmd::EnterPlayer);
                    self.show_home_jam_sheet = false;
                    self.show_player_jam_popup = false;
                    self.in_player = true;
                    self.toast(format!(
                        "Watching {} · {}",
                        resolved.platform_label, resolved.title
                    ));
                }
                JamEvent::LinkResolveFailed(msg) => {
                    self.toast(format!("Link playback failed: {msg}"));
                }
                JamEvent::SubtitleReceived { file_name, content } => {
                    // Subtitles stay per-person in Jam; store shared files as an opt-in offer.
                    self.jam_shared_subtitle = Some((file_name.clone(), content));
                    self.toast(format!("Shared subtitle available: {file_name}"));
                }
                JamEvent::QueueItemStarted { item, local_path } => {
                    let link_url = if !item.external_url.trim().is_empty() {
                        Some(item.external_url.clone())
                    } else {
                        crate::jam::decode_queue_link_item_id(&item.item_id)
                    };
                    if let Some(url) = link_url {
                        let ua = if self.s.http_user_agent.trim().is_empty() {
                            "GXPlayer (Windows)".to_string()
                        } else {
                            self.s.http_user_agent.clone()
                        };
                        self.jam.send(JamCmd::ChangeLinkVideo {
                            url,
                            user_agent: ua,
                            from_local_open: false,
                        });
                    } else if let Some(p) = local_path {
                        self.open_path(&p);
                        if item.playback_mode == crate::jam::JamQueuePlaybackMode::MODE_B {
                            let dur = (self.duration() * 1000.0) as i64;
                            self.jam.send(JamCmd::ChangeVideo {
                                path: p,
                                duration_ms: dur,
                                from_local_open: true,
                            });
                        } else {
                            self.jam.send(JamCmd::ChangeVirtualVideo {
                                title: item.title,
                                duration_ms: item.duration_ms,
                            });
                        }
                    } else if self.jam.snap.is_host {
                        self.jam.send(JamCmd::ChangeVirtualVideo {
                            title: item.title,
                            duration_ms: item.duration_ms,
                        });
                    }
                }
                JamEvent::SyncedResumeReceived {
                    fp,
                    pos_ms,
                    dur_ms,
                    ts_ms,
                } => {
                    let existing_newer = self
                        .s
                        .resume_by_fp
                        .get(&fp)
                        .is_some_and(|e| e.ts_ms > ts_ms);
                    if !existing_newer {
                        let pos = (pos_ms.max(0) as f64) / 1000.0;
                        let dur = (dur_ms.max(0) as f64) / 1000.0;
                        if dur > 0.0 && pos >= dur - 5.0 {
                            self.s.resume_by_fp.remove(&fp);
                        } else if pos > 5.0 {
                            self.s
                                .resume_by_fp
                                .insert(fp, crate::settings::SyncedResumeEntry { pos, dur, ts_ms });
                        }
                        self.s.save();
                    }
                }
                JamEvent::Toast(msg) => self.toast(msg),
                _ => {}
            }
        }
        if was_active != self.jam.snap.active
            || (self.jam.snap.active && (prev_duck - self.jam.snap.video_duck_factor).abs() > 0.01)
        {
            self.apply_effective_volume();
        }
        if was_active && !self.jam.snap.active && (self.speed - 1.0).abs() > 0.002 {
            self.speed = 1.0;
            self.apply_rate(false);
        }
        if self.jam.snap.active {
            let pos_ms = (self.pos() * 1000.0) as i64;
            if self.jam.snap.is_host {
                self.jam.send(JamCmd::UpdateHostPlayback {
                    playing: self.playing,
                    pos_ms,
                    rate: self.effective_speed() as f32,
                });
            } else {
                self.jam.send(JamCmd::UpdateFollowerPos(pos_ms));
                let debounced_buffering = self.playing
                    && self
                        .waiting_since
                        .is_some_and(|w| w.elapsed() >= Duration::from_millis(400));
                self.jam.send(JamCmd::LocalBuffering(debounced_buffering));
            }
            let repaint_ms =
                if self.playing || self.show_player_jam_popup || !self.jam.reactions.is_empty() {
                    50
                } else {
                    200
                };
            ctx.request_repaint_after(Duration::from_millis(repaint_ms));
        }
    }

    pub(crate) fn visible_items(&self) -> Vec<usize> {
        let q = self.search.to_lowercase();
        (0..self.items.len())
            .filter(|&i| {
                let it = &self.items[i];
                if self.is_folder_excluded(&it.folder) {
                    return false;
                }
                let drive_ok = self.folder_filter.is_some()
                    || self
                        .drive_filter
                        .as_ref()
                        .is_none_or(|df| media::path_drive_root(&it.folder) == *df);
                drive_ok
                    && (q.is_empty()
                        || it.name.to_lowercase().contains(&q)
                        || it.folder.to_string_lossy().to_lowercase().contains(&q))
                    && self.folder_filter.as_ref().is_none_or(|f| &it.folder == f)
            })
            .collect()
    }

    #[allow(dead_code)]
    pub(crate) fn folder_count(&self) -> usize {
        let mut set: HashSet<&Path> = HashSet::new();
        for it in &self.items {
            if self
                .drive_filter
                .as_ref()
                .is_none_or(|df| media::path_drive_root(&it.folder) == *df)
            {
                set.insert(it.folder.as_path());
            }
        }
        for dir in &self.s.folders {
            if self
                .drive_filter
                .as_ref()
                .is_none_or(|df| media::path_drive_root(dir) == *df)
                && !set.contains(dir.as_path())
                && dir.is_dir()
            {
                set.insert(dir.as_path());
            }
        }
        set.len()
    }

    pub(crate) fn folder_summaries(&self) -> Vec<FolderSummary> {
        let recent_cutoff = SystemTime::now()
            .checked_sub(Duration::from_secs(7 * 86_400))
            .unwrap_or(SystemTime::UNIX_EPOCH);
        let mut map: HashMap<&Path, FolderSummary> = HashMap::new();
        for it in &self.items {
            if self.is_folder_excluded(&it.folder) {
                continue;
            }
            if let Some(df) = &self.drive_filter {
                if media::path_drive_root(&it.folder) != *df {
                    continue;
                }
            }
            let unstarted = !self.s.resume.contains_key(&it.key);
            let is_recent = it.modified >= recent_cutoff && unstarted;
            map.entry(it.folder.as_path())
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
            if !map.contains_key(dir.as_path()) {
                if let Ok(meta) = std::fs::metadata(dir) {
                    if meta.is_dir() {
                        let name = dir
                            .file_name()
                            .map(|n| n.to_string_lossy().to_string())
                            .filter(|s| !s.is_empty())
                            .unwrap_or_else(|| dir.display().to_string());
                        let modified = meta.modified().unwrap_or(SystemTime::UNIX_EPOCH);
                        map.insert(
                            dir.as_path(),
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
            }
        }
        let mut out: Vec<FolderSummary> = map.into_values().collect();
        let desc = self.s.sort_desc;
        let mode = self.s.sort;
        out.sort_by(|a, b| {
            let ord = match mode {
                SortMode::Name => media::natural_cmp(&a.name, &b.name),
                SortMode::Date => b.latest_modified.cmp(&a.latest_modified),
                SortMode::Size => b.total_size.cmp(&a.total_size),
                SortMode::Length => b
                    .count
                    .cmp(&a.count)
                    .then_with(|| b.total_size.cmp(&a.total_size)),
            }
            .then_with(|| media::natural_cmp(&a.name, &b.name))
            .then_with(|| a.path.cmp(&b.path));
            if desc {
                ord.reverse()
            } else {
                ord
            }
        });
        out
    }

    pub(crate) fn drive_summaries(&self) -> Vec<DriveSummary> {
        let recent_cutoff = SystemTime::now()
            .checked_sub(Duration::from_secs(7 * 86_400))
            .unwrap_or(SystemTime::UNIX_EPOCH);
        struct Acc<'a> {
            folders: HashSet<&'a Path>,
            video_count: usize,
            total_size: u64,
            has_new: bool,
        }
        let mut map: HashMap<PathBuf, Acc<'_>> = HashMap::new();
        if !self.s.scan_custom_only && !self.showcase {
            for root in media::mounted_drives() {
                map.entry(root).or_insert_with(|| Acc {
                    folders: HashSet::new(),
                    video_count: 0,
                    total_size: 0,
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
                has_new: false,
            });
            e.folders.insert(it.folder.as_path());
            e.video_count += 1;
            e.total_size = e.total_size.saturating_add(it.size);
            e.has_new |= is_recent;
        }
        let mut out: Vec<DriveSummary> = map
            .into_iter()
            .map(|(root, acc)| {
                let s = root.to_string_lossy();
                let short_tag = s.trim_end_matches(['\\', '/']).to_string();
                let (label, tag) = if self.showcase {
                    ("Media Vault".to_string(), "4K".to_string())
                } else {
                    (
                        media::drive_display_name(&root),
                        if short_tag.is_empty() {
                            "/".into()
                        } else {
                            short_tag
                        },
                    )
                };
                DriveSummary {
                    label,
                    short_tag: tag,
                    root,
                    folder_count: acc.folders.len(),
                    video_count: acc.video_count,
                    total_size: acc.total_size,
                    has_new: acc.has_new,
                }
            })
            .collect();
        // Keep drive locations in deterministic drive-letter order so drives never jump or shuffle while scanning.
        out.sort_by(|a, b| {
            media::natural_cmp(&a.short_tag, &b.short_tag).then_with(|| a.root.cmp(&b.root))
        });
        out
    }

    pub(crate) fn explorer_children(&self, dir: &Path) -> (Vec<ExplorerSubfolder>, Vec<usize>) {
        let recent_cutoff = SystemTime::now()
            .checked_sub(Duration::from_secs(7 * 86_400))
            .unwrap_or(SystemTime::UNIX_EPOCH);
        struct SubAcc<'a> {
            sub_folders: HashSet<&'a Path>,
            video_count: usize,
            total_size: u64,
            latest_modified: SystemTime,
            has_new: bool,
        }
        let mut sub_map: HashMap<PathBuf, SubAcc<'_>> = HashMap::new();
        let mut direct_videos = Vec::new();
        let q = self.search.to_lowercase();

        for (idx, it) in self.items.iter().enumerate() {
            if self.is_folder_excluded(&it.folder) {
                continue;
            }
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
                        acc.sub_folders.insert(it.folder.as_path());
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
                SortMode::Name => media::natural_cmp(&a.name, &b.name),
                SortMode::Date => b.latest_modified.cmp(&a.latest_modified),
                SortMode::Size => b.total_size.cmp(&a.total_size),
                SortMode::Length => b
                    .video_count
                    .cmp(&a.video_count)
                    .then_with(|| b.total_size.cmp(&a.total_size)),
            }
            .then_with(|| media::natural_cmp(&a.name, &b.name))
            .then_with(|| a.path.cmp(&b.path));
            if desc {
                ord.reverse()
            } else {
                ord
            }
        });
        (subfolders, direct_videos)
    }

    pub(crate) fn quick_access_dirs(&self) -> Vec<(String, PathBuf, usize)> {
        let mut candidates: Vec<PathBuf> = Vec::new();
        if !self.showcase {
            if let Some(home) = std::env::var_os("USERPROFILE")
                .or_else(|| std::env::var_os("HOME"))
                .map(PathBuf::from)
            {
                for sub in ["Videos", "Downloads", "Desktop", "Movies"] {
                    let p = home.join(sub);
                    if p.is_dir() && !candidates.contains(&p) {
                        candidates.push(p);
                    }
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
                let count = self
                    .items
                    .iter()
                    .filter(|it| it.path.starts_with(&dir))
                    .count();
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

    fn go_home(&mut self, ctx: &egui::Context) {
        self.save_resume();
        self.set_playing(false);
        self.sheet = None;
        self.show_speed_picker = false;
        self.show_resolution_picker = false;
        self.osd = None;
        self.volume_hud_at = None;
        self.brightness_hud_at = None;
        self.show_player_jam_popup = false;
        if self.fullscreen {
            self.fullscreen = false;
            self.fullscreen_changed_at = Some(Instant::now());
            ctx.send_viewport_cmd(ViewportCommand::Fullscreen(false));
        }
        if self.mini {
            self.mini = false;
            ctx.send_viewport_cmd(ViewportCommand::InnerSize(
                self.normal_size.unwrap_or(vec2(1360.0, 820.0)),
            ));
            ctx.send_viewport_cmd(ViewportCommand::WindowLevel(egui::WindowLevel::Normal));
        }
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
            .map(|c| {
                if matches!(c, '\\' | '/' | ':' | '*' | '?' | '"' | '<' | '>' | '|') {
                    '_'
                } else {
                    c
                }
            })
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
            if self.showcase {
                self.toast("Added folder to library".into());
            } else {
                self.toast(format!("Added folder {}", p.display()));
            }
        } else if media::has_ext(p, media::SUB_EXTS) {
            self.load_subtitle_file(p);
        } else {
            let raw = p
                .file_stem()
                .map(|s| s.to_string_lossy().to_string())
                .unwrap_or_default();
            let title = if self.showcase {
                clean_showcase_title(&raw)
            } else {
                raw
            };
            self.open_media(p.to_string_lossy().to_string(), title);
        }
    }

    pub(crate) fn open_media_with_headers(
        &mut self,
        source: String,
        title: String,
        headers: Vec<String>,
    ) {
        self.pending_http_headers = Some(headers);
        self.open_media(source, title);
    }

    pub(crate) fn open_media_with_options(
        &mut self,
        source: String,
        title: String,
        headers: Vec<String>,
        external_audio: Option<String>,
    ) {
        self.pending_http_headers = Some(headers);
        self.pending_external_audio = external_audio;
        self.open_media(source, title);
    }

    pub(crate) fn open_media(&mut self, source: String, title: String) {
        let cached = self
            .items
            .iter()
            .find(|i| i.key == source)
            .and_then(|i| i.info.clone());
        let ua = self
            .pending_http_headers
            .as_ref()
            .and_then(|hdrs| {
                hdrs.iter().find_map(|h| {
                    let (k, v) = h.split_once(':')?;
                    if k.trim().eq_ignore_ascii_case("user-agent") {
                        Some(v.trim().to_string())
                    } else {
                        None
                    }
                })
            })
            .filter(|s| !s.is_empty())
            .unwrap_or_else(|| self.s.http_user_agent.clone());
        if self.using_mpv() {
            let is_http = source.starts_with("http://") || source.starts_with("https://");
            let jam_needs_local_dur =
                self.jam.snap.active && !is_http && self.jam.snap.can_change_video;
            // Skip synchronous double-open probing for libmpv so playback starts in a single pass;
            // full container/codec/chapter metadata populates asynchronously on `FileLoaded`.
            let info = cached.or_else(|| {
                if jam_needs_local_dur {
                    mpv::probe_with_mpv(&source, Some(&ua)).or_else(|| {
                        self.tools
                            .as_ref()
                            .and_then(|t| media::probe_with_ua(t, &source, Some(&ua)))
                    })
                } else {
                    None
                }
            });
            self.open_source(source, title, info, false);
            return;
        }
        let Some(tools) = self.tools.clone() else {
            self.toast("Install FFmpeg to play your own videos with the legacy engine".into());
            return;
        };
        let Some(info) = cached.or_else(|| media::probe_with_ua(&tools, &source, Some(&ua))) else {
            self.jam_opening_resolved_link = false;
            self.toast(format!("Couldn't open \"{title}\""));
            return;
        };
        self.open_source(source, title, Some(info), false);
    }

    fn open_source(&mut self, source: String, title: String, info: Option<MediaInfo>, demo: bool) {
        self.save_resume();
        self.stop_downloader_preview();
        self.video = None;
        if let Some(a) = &mut self.audio {
            a.stop();
        }
        if demo {
            if let Some(mpv) = &mut self.mpv {
                mpv.stop();
            }
        }
        self.subs.clear();
        self.sub_name.clear();
        self.sub_delay = 0.0;
        self.sub_speed = 1.0;
        self.ab = (None, None);
        self.audio_track = 0;
        self.external_audio = self.pending_external_audio.take();
        self.zoom = 1.0;
        self.pan = Vec2::ZERO;
        self.tex = None;
        self.shown = None;
        self.ambient.reset();
        let jam_active = self.jam.snap.active;
        let opening_resolved_jam_link = std::mem::take(&mut self.jam_opening_resolved_link);
        let is_http = source.starts_with("http://") || source.starts_with("https://");
        let is_jam_loopback = source.starts_with("http://127.0.0.1:");
        if demo {
            self.subs = demo::cues();
            self.sub_name = "Demo guide".into();
        } else if !is_http {
            if let Some(side) = media::find_sidecar(Path::new(&source)) {
                if let Some(c) = subtitles::load(&side) {
                    self.subs = c;
                    self.sub_name = side
                        .file_name()
                        .map(|n| n.to_string_lossy().to_string())
                        .unwrap_or_default();
                }
            }
        }
        let override_seek = self.pending_open_seek_s.take();
        let mut resume = if let Some(exact_s) = override_seek {
            exact_s.max(0.0)
        } else if self.s.resume_enabled && !demo && !is_jam_loopback && !jam_active {
            self.s.resume.get(&source).copied().unwrap_or(0.0)
        } else {
            0.0
        };
        if override_seek.is_none()
            && self.s.resume_enabled
            && self.s.continue_other_device
            && !demo
            && !is_http
            && resume <= 1.0
            && Path::new(&source).is_file()
            && !self.s.resume_by_fp.is_empty()
        {
            if let Ok(fp) = crate::jam::compute_file_fingerprint(Path::new(&source), 0) {
                if let Some(synced) = self.s.resume_by_fp.get(&fp.sha256_hex) {
                    if synced.pos > 1.0 {
                        resume = synced.pos;
                    }
                }
            }
        }
        let dur_ms = if demo {
            (demo::DURATION * 1000.0).round() as i64
        } else {
            info.as_ref()
                .map_or(0, |i| (i.duration * 1000.0).round() as i64)
        };
        let source_for_jam = source.clone();
        let title_for_jam = title.clone();
        if !demo && !is_http && Path::new(&source).is_file() {
            self.s.push_recent_file(&source);
            self.s.save();
            self.win_media.sync_jump_list(&self.s.recent_files);
        }
        self.active_http_headers = self.pending_http_headers.take().unwrap_or_default();
        self.previews.clear();
        self.preview_asked = None;
        self.preview_source = source.clone();
        self.fade_next_start = self.s.audio_fade_in;
        self.show_speed_picker = false;
        self.show_resolution_picker = false;
        self.current = Some(Current {
            source,
            title,
            info,
            demo,
        });
        self.in_player = true;
        if is_jam_loopback || (jam_active && self.jam.snap.can_change_video) {
            self.playing = false;
            if !is_jam_loopback {
                self.show_home_jam_sheet = false;
            }
        } else {
            self.playing = true;
        }
        self.restart_at(resume);
        self.apply_preferred_subtitle_language();
        if resume > 1.0 {
            self.toast(format!("Resumed at {}", k::fmt_time(resume)));
        }
        if jam_active
            && !is_jam_loopback
            && !opening_resolved_jam_link
            && self.jam.snap.can_change_video
        {
            let p = Path::new(&source_for_jam);
            if !demo && !is_http && p.is_file() {
                self.jam.send(JamCmd::ChangeVideo {
                    path: p.to_path_buf(),
                    duration_ms: dur_ms,
                    from_local_open: true,
                });
                self.jam.send(JamCmd::EnterPlayer);
            } else if is_http {
                let ua = if self.s.http_user_agent.trim().is_empty() {
                    "GXPlayer (Windows)".to_string()
                } else {
                    self.s.http_user_agent.clone()
                };
                self.jam.send(JamCmd::ChangeLinkVideo {
                    url: source_for_jam,
                    user_agent: ua,
                    from_local_open: true,
                });
                self.jam.send(JamCmd::EnterPlayer);
            } else if self.jam.snap.is_host {
                self.jam.send(JamCmd::ChangeVirtualVideo {
                    title: title_for_jam,
                    duration_ms: dur_ms,
                });
                self.jam.send(JamCmd::EnterPlayer);
            }
        }
        self.wake();
    }

    pub(crate) fn apply_shared_jam_subtitle(&mut self) {
        let Some((file_name, content)) = self.jam_shared_subtitle.take() else {
            return;
        };
        let clean_name: String = file_name
            .chars()
            .map(|c| {
                if c.is_ascii_alphanumeric() || matches!(c, '.' | '-' | '_') {
                    c
                } else {
                    '_'
                }
            })
            .collect();
        let sub_path = std::env::temp_dir().join(format!("gx_jam_sub_{clean_name}"));
        if std::fs::write(&sub_path, content.as_bytes()).is_ok() {
            self.load_subtitle_file(&sub_path);
            self.toast(format!("Loaded shared subtitles: {file_name}"));
        }
    }

    pub(crate) fn apply_preferred_subtitle_language(&mut self) {
        let pref = self.s.sub_preferred_lang.trim().to_ascii_lowercase();
        if pref.is_empty() {
            return;
        }
        let embedded = self.info().map(|i| i.subtitles.clone()).unwrap_or_default();
        let Some((idx, track)) = embedded.iter().enumerate().find(|(_, t)| {
            let lang = t.language.to_ascii_lowercase();
            let title = t.title.to_ascii_lowercase();
            lang == pref || lang.starts_with(&pref) || title.contains(&pref)
        }) else {
            return;
        };
        if self.using_mpv() && !self.is_demo() {
            let sid = (idx + 1) as i64;
            if let Some(mpv) = &mut self.mpv {
                let _ = mpv.select_subtitle_track(Some(sid));
            }
            self.subs_visible = true;
            self.sub_name = track.label(idx);
            self.apply_live_subtitle_config();
        }
    }

    pub(crate) fn load_subtitle_file(&mut self, p: &Path) {
        if self.using_mpv() && !self.is_demo() {
            let path_str = p.to_string_lossy().to_string();
            if let Some(mpv) = &mut self.mpv {
                let _ = mpv.load_external_subtitle(&path_str);
            }
            self.subs = subtitles::load(p).unwrap_or_default();
            if let Some(cur) = &self.current {
                self.transcript_index
                    .upsert_subtitle_file(Path::new(&cur.source), &cur.title, p);
                self.transcript_index
                    .save(&crate::transcript_index::default_index_file());
            }
            self.sub_name = p
                .file_name()
                .map(|n| n.to_string_lossy().to_string())
                .unwrap_or_default();
            self.subs_visible = true;
            self.apply_live_subtitle_config();
            self.toast(format!("Loaded subtitle {}", self.sub_name));
            return;
        }
        match subtitles::load(p) {
            Some(c) => {
                self.toast(format!("Loaded {} subtitle lines", c.len()));
                self.subs = c;
                self.sub_name = p
                    .file_name()
                    .map(|n| n.to_string_lossy().to_string())
                    .unwrap_or_default();
                self.subs_visible = true;
            }
            None => self.toast("No subtitle lines found in that file".into()),
        }
    }

    pub(crate) fn share_active_subtitles_in_jam(&mut self) {
        if !self.jam.snap.active {
            return;
        }
        if !self.subs.is_empty() {
            let fmt_srt = |sec: f64| {
                let total_ms = (sec.max(0.0) * 1000.0).round() as u64;
                let ms = total_ms % 1000;
                let s = (total_ms / 1000) % 60;
                let m = (total_ms / 60_000) % 60;
                let h = total_ms / 3_600_000;
                format!("{h:02}:{m:02}:{s:02},{ms:03}")
            };
            let mut out = String::new();
            for (idx, cue) in self.subs.iter().enumerate() {
                out.push_str(&format!(
                    "{}\n{} --> {}\n{}\n\n",
                    idx + 1,
                    fmt_srt(cue.start),
                    fmt_srt(cue.end),
                    cue.text
                ));
            }
            let fname = if self.sub_name.trim().is_empty() {
                "shared.srt".to_string()
            } else {
                self.sub_name.clone()
            };
            self.jam.send(JamCmd::ShareSubtitle {
                file_name: fname,
                content: out,
            });
        } else if let Some(p) = rfd::FileDialog::new()
            .add_filter("Subtitles", &["srt", "vtt", "ass", "ssa"])
            .pick_file()
        {
            if let Ok(bytes) = std::fs::read(&p) {
                let content = subtitles::decode(&bytes);
                let fname = p
                    .file_name()
                    .map(|n| n.to_string_lossy().to_string())
                    .unwrap_or_else(|| "shared.srt".into());
                self.load_subtitle_file(&p);
                self.jam.send(JamCmd::ShareSubtitle {
                    file_name: fname,
                    content,
                });
            }
        }
    }

    // ---------- playback engine ----------

    pub(crate) fn using_mpv(&self) -> bool {
        self.engine_kind == EngineKind::Mpv && !self.s.legacy_engine && self.mpv.is_some()
    }

    pub(crate) fn set_legacy_engine(&mut self, ctx: &egui::Context, legacy: bool) {
        self.s.legacy_engine = legacy;
        self.engine_kind = if legacy || self.mpv.is_none() {
            EngineKind::Legacy
        } else {
            EngineKind::Mpv
        };
        if legacy && self.tools.is_none() {
            self.tools = media::find_tools_with_discovery(true);
            let vol = self.effective_volume();
            if self.audio.is_none() && self.shoot.is_none() {
                self.audio = AudioOut::new();
                if let Some(a) = &mut self.audio {
                    a.set_volume(vol);
                }
            }
        }
        self.s.save();
        if self.in_player && !self.is_demo() {
            let pos = self.pos();
            if !legacy {
                if let Some(a) = &mut self.audio {
                    a.stop();
                }
                self.video = None;
            } else if let Some(mpv) = &mut self.mpv {
                mpv.stop();
            }
            self.restart_at(pos);
        }
        ctx.request_repaint();
    }

    fn build_audio_effects_config(&self) -> AudioEffectsConfig {
        AudioEffectsConfig {
            eq_enabled: self.s.eq_enabled,
            eq_bands: self.s.eq_gains,
            bass_boost: self.s.bass_boost,
            dialogue_boost: self.s.dialogue_boost,
            spatial: self.s.spatial_audio,
            reverb_preset: self.s.reverb_preset as usize,
            night_mode: self.s.night_mode,
            normalize: self.s.normalize_audio,
            mono: self.s.mono_audio,
            reverse_stereo: self.s.reverse_stereo,
            audio_delay_secs: self.audio_delay,
            pitch_correction: true,
            fade_in: self.fade_next_start,
        }
    }

    fn build_subtitle_render_config(&self) -> SubtitleRenderConfig {
        SubtitleRenderConfig {
            visible: self.subs_visible,
            track_id: None,
            delay_secs: self.sub_delay,
            speed: self.sub_speed,
            scale: self.s.sub_scale,
            color_rgb: self.s.sub_color,
            background: self.s.sub_background,
            bottom_offset: self.s.sub_bottom,
            alignment: self.s.sub_alignment,
        }
    }

    fn build_video_transform_config(&self) -> VideoTransformConfig {
        VideoTransformConfig {
            rotate_deg: self.tune.rotate,
            mirror: self.tune.mirror,
            flip: self.tune.flip,
            deinterlace: self.tune.deinterlace,
            brightness: self.tune.brightness,
            contrast: self.tune.contrast,
            saturation: self.tune.saturation,
            gamma: self.tune.gamma,
            hdr_mode: self.s.hdr_mode,
            display_hdr_capable: self.display_hdr_capable,
        }
    }

    pub(crate) fn apply_live_audio_effects(&mut self) {
        if !self.using_mpv() || self.is_demo() {
            return;
        }
        let cfg = self.build_audio_effects_config();
        let aid = (self.audio_track + 1) as i64;
        let ext = self.external_audio.clone();
        if let Some(mpv) = &mut self.mpv {
            let _ = mpv.set_audio_filters(&cfg);
            if let Some(path) = ext {
                let _ = mpv.load_external_audio(&path);
            } else {
                let _ = mpv.select_audio_track(aid);
            }
        }
    }

    pub(crate) fn apply_live_subtitle_config(&mut self) {
        if !self.using_mpv() || self.is_demo() {
            return;
        }
        let cfg = self.build_subtitle_render_config();
        if let Some(mpv) = &mut self.mpv {
            let _ = mpv.apply_subtitle_style(&cfg);
        }
    }

    pub(crate) fn apply_live_video_transform(&mut self) {
        if !self.using_mpv() || self.is_demo() {
            return;
        }
        let cfg = self.build_video_transform_config();
        if let Some(mpv) = &mut self.mpv {
            let _ = mpv.apply_video_transform(&cfg);
        }
    }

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

    pub(crate) fn effective_speed(&self) -> f64 {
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
            let duck = if self.jam.snap.active {
                self.jam.snap.video_duck_factor.clamp(0.0, 1.0)
            } else {
                1.0
            };
            (self.s.volume_pct / 100.0) * duck
        }
    }

    pub(crate) fn apply_effective_volume(&mut self) {
        let duck = if self.jam.snap.active {
            self.jam.snap.video_duck_factor.clamp(0.0, 1.0)
        } else {
            1.0
        };
        if self.using_mpv() && !self.is_demo() {
            let pct = self.s.volume_pct * duck;
            let muted = self.muted;
            if let Some(mpv) = &mut self.mpv {
                let _ = mpv.set_volume(pct, muted);
            }
        } else {
            let vol = self.effective_volume();
            if let Some(a) = &mut self.audio {
                a.set_volume(vol);
            }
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
        if (t.brightness, t.contrast, t.saturation, t.gamma)
            != (d.brightness, d.contrast, d.saturation, d.gamma)
        {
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
        if self.using_mpv() {
            let req = OpenMediaRequest {
                source: cur.source.clone(),
                start_pos: pos.max(0.0),
                start_paused: !self.playing,
                speed: self.effective_speed(),
                volume_percent: self.s.volume_pct,
                muted: self.muted,
                audio_track_index: Some((self.audio_track + 1) as i64),
                external_audio: self.external_audio.clone(),
                sub_track_index: None,
                external_sub: None,
                http_user_agent: Some(self.s.http_user_agent.clone()),
                http_header_fields: self.active_http_headers.clone(),
                hwdec: self.s.hw_decode,
                video_off: self.video_off,
            };
            let audio_cfg = self.build_audio_effects_config();
            let sub_cfg = self.build_subtitle_render_config();
            let vid_cfg = self.build_video_transform_config();
            let open_res = self
                .mpv
                .as_mut()
                .map(|m| {
                    m.open(&req)?;
                    let _ = m.set_audio_filters(&audio_cfg);
                    let _ = m.apply_subtitle_style(&sub_cfg);
                    let _ = m.apply_video_transform(&vid_cfg);
                    Ok::<(), String>(())
                })
                .transpose();
            self.fade_next_start = false;
            if let Err(e) = open_res {
                self.toast(format!("Couldn't start playback: {e}"));
                return;
            }
            if self.playing {
                self.clock.run();
            }
            self.waiting_since = Some(Instant::now());
            return;
        }
        let (Some(tools), Some(info)) = (self.tools.clone(), cur.info.clone()) else {
            return;
        };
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
                user_agent: Some(self.s.http_user_agent.clone()),
            };
            self.video = VideoDecoder::start(&tools, &params);
        }
        if !info.audio.is_empty() {
            self.start_audio(pos);
        }
        self.waiting_since = Some(Instant::now());
    }

    fn start_audio(&mut self, pos: f64) {
        let (Some(tools), Some(cur)) = (self.tools.clone(), self.current.as_ref()) else {
            return;
        };
        let start = pos - self.audio_delay;
        let audio_source = self
            .external_audio
            .clone()
            .unwrap_or_else(|| cur.source.clone());
        let audio_track = if self.external_audio.is_some() {
            0
        } else {
            self.audio_track
        };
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
            user_agent: Some(self.s.http_user_agent.clone()),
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
        if self.is_demo() {
            return;
        }
        if self.using_mpv() {
            self.apply_live_audio_effects();
            return;
        }
        if !has_audio {
            return;
        }
        let pos = self.clock.pos();
        self.clock.hold();
        self.start_audio(pos);
        self.waiting_since = Some(Instant::now());
    }

    pub(crate) fn set_playing(&mut self, on: bool) {
        if on && self.ended {
            self.playing = true;
            self.seek(0.0);
            return;
        }
        self.playing = on;
        if self.using_mpv() && !self.is_demo() {
            if let Some(mpv) = &mut self.mpv {
                if on {
                    let _ = mpv.play();
                    self.clock.run();
                } else {
                    let _ = mpv.pause();
                    self.clock.hold();
                    self.save_resume();
                    self.s.save();
                }
            }
            self.wake();
            return;
        }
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

    pub(crate) fn toggle_play(&mut self) {
        if self.jam.snap.active {
            if self.jam.snap.can_control_playback {
                let pos_ms = if self.ended {
                    0
                } else {
                    (self.pos() * 1000.0) as i64
                };
                if self.playing && !self.ended {
                    if self.jam.snap.is_host {
                        self.set_playing(false);
                    }
                    self.jam.send(JamCmd::ReqPause(pos_ms));
                } else {
                    if self.ended {
                        self.seek_direct(0.0);
                    }
                    self.jam.send(JamCmd::ReqPlay(pos_ms));
                }
            } else {
                self.toast("Host-only playback control".into());
            }
            return;
        }
        self.set_playing(!self.playing);
    }

    pub(crate) fn seek(&mut self, to: f64) {
        if self.jam.snap.active {
            if self.jam.snap.can_control_playback {
                let clamped_s = to.max(0.0);
                if self.jam.snap.is_host {
                    self.seek_direct(clamped_s);
                }
                self.jam
                    .send(JamCmd::ReqSeek((clamped_s * 1000.0).round() as i64));
            } else {
                self.toast("Host-only playback control".into());
            }
            return;
        }
        self.seek_direct(to);
    }

    pub(crate) fn seek_direct(&mut self, to: f64) {
        let d = self.duration();
        let to = if d > 0.0 {
            to.clamp(0.0, (d - 0.05).max(0.0))
        } else {
            to.max(0.0)
        };
        self.ended = false;
        if self.is_demo() {
            self.clock.set(to);
            if self.playing {
                self.clock.run();
            }
        } else if self.using_mpv() {
            if let Some(mpv) = &mut self.mpv {
                let _ = mpv.seek_exact(to);
            }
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
            if delta >= 0.0 {
                Icon::Forward
            } else {
                Icon::Rewind
            },
            &format!("{sign}{}s", delta.abs().round()),
            k::fmt_time(p + delta),
            None,
        );
    }

    pub(crate) fn set_speed(&mut self, s: f64, restart_audio: bool) {
        let clamped = m::clamp_speed(s);
        if self.jam.snap.active {
            if !self.jam.snap.can_control_playback {
                self.toast("Host-only playback control".into());
                return;
            }
            if self.jam.snap.is_host {
                self.speed = clamped;
                self.apply_rate(restart_audio);
            }
            self.show_osd(Icon::Speed, "Speed", format!("{:.2}×", clamped), None);
            self.jam.send(JamCmd::ReqRate(clamped as f32));
            return;
        }
        self.speed = clamped;
        self.apply_rate(restart_audio);
        self.show_osd(Icon::Speed, "Speed", format!("{:.2}×", self.speed), None);
    }

    pub(crate) fn apply_rate(&mut self, restart_audio: bool) {
        let eff = self.effective_speed();
        self.clock.set_rate(eff);
        if self.using_mpv() && !self.is_demo() {
            if let Some(mpv) = &mut self.mpv {
                let _ = mpv.set_speed(eff);
            }
            return;
        }
        if restart_audio {
            self.restart_audio();
        } else if let Some(a) = &self.audio {
            a.set_speed(eff as f32);
        }
    }

    pub(crate) fn set_volume(&mut self, v: f32) {
        self.s.volume_pct = v.clamp(0.0, m::VOLUME_MAX_PERCENT).round();
        self.muted = false;
        self.apply_effective_volume();
        self.volume_hud_at = Some(Instant::now());
    }

    pub(crate) fn toggle_mute(&mut self) {
        self.muted = !self.muted;
        self.apply_effective_volume();
        self.volume_hud_at = Some(Instant::now());
    }

    pub(crate) fn set_brightness(&mut self, level: f32) {
        self.s.brightness_level = level.clamp(0.0, m::BRIGHTNESS_STEPS as f32);
        self.brightness_hud_at = Some(Instant::now());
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
        self.ambient
            .set_sample(ambient::sample_frame(f.w, f.h, &f.rgba));
        self.frames_since_restart += 1;
        self.shown = Some(f);
    }

    pub(crate) fn frame_step(&mut self, ctx: &egui::Context, forward: bool) {
        if self.jam.snap.active {
            if !self.jam.snap.can_control_playback {
                self.toast("Host-only playback control".into());
                return;
            }
            let step = 1.0 / self.fps();
            let dur = self.duration();
            let raw = if forward {
                self.pos() + step
            } else {
                self.pos() - step
            };
            let target = if dur > 0.0 {
                raw.clamp(0.0, dur)
            } else {
                raw.max(0.0)
            };
            if self.playing {
                if self.jam.snap.is_host {
                    self.set_playing(false);
                }
                self.jam.send(JamCmd::ReqPause((target * 1000.0) as i64));
            }
            self.seek(target);
            let label = if forward {
                "Next frame"
            } else {
                "Previous frame"
            };
            self.show_osd(Icon::Next, label, k::fmt_time(target), None);
            return;
        }
        if self.playing {
            self.set_playing(false);
        }
        let step = 1.0 / self.fps();
        if !forward {
            let p = self.pos();
            self.seek(p - step);
        } else if self.is_demo() {
            self.clock.base = (self.clock.base + step).min(self.duration());
        } else if self.using_mpv() {
            if let Some(mpv) = &mut self.mpv {
                let _ = mpv.step_frame(true);
                self.clock.set(mpv.position());
            }
        } else if let Some(dec) = &self.video {
            let f = self
                .pending
                .take()
                .or_else(|| dec.rx.recv_timeout(ms(1500)).ok());
            if let Some(f) = f {
                self.clock.base = f.pts;
                self.show_frame(ctx, f);
            }
        }
        let label = if forward {
            "Next frame"
        } else {
            "Previous frame"
        };
        self.show_osd(Icon::Next, label, k::fmt_time(self.pos()), None);
    }

    fn tick(&mut self, ctx: &egui::Context) {
        let now = Instant::now();
        for cmd in self.win_media.poll_commands() {
            use crate::win_smtc::MediaKeyCommand;
            match cmd {
                MediaKeyCommand::Play => {
                    if !self.playing && self.current.is_some() {
                        self.set_playing(true);
                    }
                }
                MediaKeyCommand::Pause => {
                    if self.playing {
                        self.set_playing(false);
                    }
                }
                MediaKeyCommand::TogglePlayPause => {
                    if self.current.is_some() {
                        self.toggle_play();
                    }
                }
                MediaKeyCommand::Next => {
                    let _ = self.play_neighbour(1);
                }
                MediaKeyCommand::Previous => {
                    let _ = self.play_neighbour(-1);
                }
                MediaKeyCommand::Stop => {
                    if self.in_player {
                        self.go_home(ctx);
                    }
                }
            }
        }
        let media_title = self
            .current
            .as_ref()
            .map(|c| c.title.as_str())
            .unwrap_or("");
        let media_key = self
            .current
            .as_ref()
            .map(|c| c.source.as_str())
            .unwrap_or("");
        let thumb_rgba = self.shown.as_ref().map(|f| (f.rgba.as_slice(), f.w, f.h));
        self.win_media.sync_playback(
            self.in_player && self.current.is_some(),
            self.playing,
            media_title,
            media_key,
            thumb_rgba,
        );
        if self.using_mpv() && !self.is_demo() {
            let events = self
                .mpv
                .as_mut()
                .map(|m| m.poll_events())
                .unwrap_or_default();
            for ev in events {
                match ev {
                    EngineEvent::FileLoaded {
                        duration,
                        width,
                        height,
                        fps,
                        audio_tracks,
                        sub_tracks,
                    } => {
                        self.waiting_since = None;
                        let needs_rich_meta = self.current.as_ref().is_some_and(|c| {
                            c.info.as_ref().is_none_or(|i| i.container.is_empty())
                        });
                        let loaded_info = if needs_rich_meta {
                            self.mpv.as_ref().map(|m| m.loaded_media_info())
                        } else {
                            None
                        };
                        if let Some(c) = &mut self.current {
                            let info = c.info.get_or_insert_with(Default::default);
                            if let Some(full) = loaded_info {
                                if info.container.is_empty() {
                                    info.container = full.container;
                                }
                                if info.video_codec.is_empty() {
                                    info.video_codec = full.video_codec;
                                }
                                if info.bit_rate == 0 {
                                    info.bit_rate = full.bit_rate;
                                }
                                if info.chapters.is_empty() && !full.chapters.is_empty() {
                                    info.chapters = full.chapters;
                                }
                            }
                            if duration > 0.0 {
                                info.duration = duration;
                            }
                            if width > 0 && height > 0 {
                                info.width = width;
                                info.height = height;
                            }
                            if fps > 1.0 {
                                info.fps = fps;
                            }
                            if info.audio.is_empty() && !audio_tracks.is_empty() {
                                info.audio = audio_tracks
                                    .iter()
                                    .map(|t| crate::media::Track {
                                        codec: t.codec.clone().unwrap_or_default(),
                                        language: t.lang.clone().unwrap_or_default(),
                                        title: t.title.clone(),
                                        channels: 2,
                                    })
                                    .collect();
                            }
                            if info.subtitles.is_empty() && !sub_tracks.is_empty() {
                                info.subtitles = sub_tracks
                                    .iter()
                                    .map(|t| crate::media::Track {
                                        codec: t.codec.clone().unwrap_or_default(),
                                        language: t.lang.clone().unwrap_or_default(),
                                        title: t.title.clone(),
                                        channels: 0,
                                    })
                                    .collect();
                            }
                        }
                        if self.playing {
                            self.clock.run();
                        } else {
                            self.clock.hold();
                        }
                    }
                    EngineEvent::SeekCompleted => {
                        self.waiting_since = None;
                        if let Some(mpv) = &self.mpv {
                            self.clock.base = mpv.position();
                            if self.playing {
                                self.clock.run();
                            } else {
                                self.clock.hold();
                            }
                        }
                    }
                    EngineEvent::EndOfFile { error } => {
                        self.waiting_since = None;
                        if let Some(err) = error {
                            self.toast(err);
                            self.set_playing(false);
                        } else {
                            self.on_end();
                        }
                    }
                    EngineEvent::TracksChanged { .. } => {}
                }
            }
            if let Some(mpv) = &self.mpv {
                let p = mpv.position();
                self.clock.base = p;
                if mpv.is_buffering() && self.playing {
                    self.waiting_since.get_or_insert(now);
                    self.clock.hold();
                } else {
                    if mpv.is_loaded() && !mpv.is_buffering() && !mpv.is_idle() {
                        self.waiting_since = None;
                    }
                    self.clock.since = if self.playing { Some(now) } else { None };
                }
            }
            let cadence_ms = if self.playing { 66 } else { 360 };
            let want_amb = self.s.ambient_light
                && !self.video_off
                && self.last_ambient_sample_at.elapsed() >= Duration::from_millis(cadence_ms);
            if want_amb {
                self.last_ambient_sample_at = now;
            }
            if let Some(cap) = self
                .mpv
                .as_ref()
                .and_then(|m| m.take_ambient_capture(want_amb))
            {
                self.ambient
                    .set_sample(ambient::sample_frame(cap.width, cap.height, &cap.rgba));
            }
        } else {
            if let Some(since) = self.waiting_since {
                let video_ok = self.video.is_none()
                    || self.pending.is_some()
                    || self.frames_since_restart > 0
                    || self.video_eof;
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
        }

        if let Some(t) = self.pending_tap {
            if t.elapsed() >= ms(m::DOUBLE_TAP_MS) {
                self.pending_tap = None;
                if !std::mem::take(&mut self.tap_double_done) {
                    self.hud_visible = !self.hud_visible;
                    self.last_activity = now;
                }
            }
        }
        if self
            .tap_seek
            .as_ref()
            .is_some_and(|t| t.at.elapsed() > ms(m::TAP_SEEK_RESET_MS))
        {
            self.tap_seek = None;
        }
        let auto_hide = ms(m::auto_hide_ms(self.s.auto_hide_index));
        if self.hud_visible
            && self.playing
            && !self.ended
            && self.sheet.is_none()
            && self.scrub.is_none()
            && !self.show_speed_picker
            && !self.show_resolution_picker
            && self.shot_path.is_none()
            && !self.show_url
            && self.last_activity.elapsed() > auto_hide
        {
            self.hud_visible = false;
            self.show_speed_picker = false;
            self.show_resolution_picker = false;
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
            if self.using_mpv() && !self.is_demo() {
                if dur > 0.0 && pos >= dur - 0.05 {
                    self.on_end();
                }
            } else {
                let decoded_out = self.video.is_some()
                    && self.video_eof
                    && self.pending.is_none()
                    && self.frames_since_restart > 0
                    && !self.audio.as_ref().is_some_and(|a| a.busy());
                if (dur > 0.0 && pos >= dur - 0.02) || decoded_out {
                    self.on_end();
                }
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
        let Some(i) = self.neighbour(dir) else {
            return false;
        };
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
        let cur = self
            .current
            .as_ref()
            .map(|c| c.source.as_str())
            .unwrap_or_default();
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
        if c.demo || c.source.starts_with("http://127.0.0.1:") {
            return;
        }
        let key = c.source.clone();
        let (pos, dur) = (self.pos(), self.duration());
        if pos > 5.0 && dur > 30.0 && pos < dur - 5.0 {
            self.s.resume.insert(key.clone(), pos);
            if self.s.continue_other_device && self.s.resume_enabled && Path::new(&key).is_file() {
                self.jam.send(JamCmd::PublishResumeSync {
                    path: PathBuf::from(&key),
                    pos_ms: (pos * 1000.0).round() as i64,
                    dur_ms: (dur * 1000.0).round() as i64,
                });
            }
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

    pub(crate) fn snapshot(&mut self, ctx: &egui::Context) {
        if self.is_demo() || self.shown.is_none() {
            if self.using_mpv() && !self.is_demo() {
                let title = self
                    .current
                    .as_ref()
                    .map_or("GX Player".to_string(), |c| c.title.clone());
                let safe: String = title
                    .chars()
                    .map(|c| {
                        if c.is_alphanumeric() || c == '-' || c == '_' {
                            c
                        } else {
                            '_'
                        }
                    })
                    .collect();
                let stamp = SystemTime::now()
                    .duration_since(SystemTime::UNIX_EPOCH)
                    .map_or(0, |d| d.as_secs());
                let path = media::snapshot_dir().join(format!(
                    "{safe}_{}_{stamp}.png",
                    k::fmt_time(self.pos()).replace(':', "-")
                ));
                if let Some(p) = path.parent() {
                    let _ = std::fs::create_dir_all(p);
                }
                if let Some(mpv) = &self.mpv {
                    if mpv.screenshot_to_file(&path).is_ok() {
                        if self.showcase {
                            self.toast("Snapshot saved".into());
                        } else {
                            self.toast(format!("Snapshot saved to {}", path.display()));
                        }
                        return;
                    }
                }
            }
            self.snapshot_pending = true;
            ctx.send_viewport_cmd(ViewportCommand::Screenshot(Default::default()));
            return;
        }
        let title = self
            .current
            .as_ref()
            .map_or("GX Player".to_string(), |c| c.title.clone());
        let safe: String = title
            .chars()
            .map(|c| {
                if c.is_alphanumeric() || c == '-' || c == '_' {
                    c
                } else {
                    '_'
                }
            })
            .collect();
        let stamp = SystemTime::now()
            .duration_since(SystemTime::UNIX_EPOCH)
            .map_or(0, |d| d.as_secs());
        let path = media::snapshot_dir().join(format!(
            "{safe}_{}_{stamp}.png",
            k::fmt_time(self.pos()).replace(':', "-")
        ));
        let result = match &self.shown {
            Some(f) => media::save_png(&path, f.w, f.h, &f.rgba),
            None => return,
        };
        match result {
            Ok(()) => {
                if self.showcase {
                    self.toast("Snapshot saved".into());
                } else {
                    self.toast(format!("Snapshot saved to {}", path.display()));
                }
            }
            Err(e) => self.toast(format!("Couldn't save the snapshot: {e}")),
        }
    }

    fn window_title_bar(&mut self, ui: &mut egui::Ui) -> Option<Rect> {
        let ctx = ui.ctx().clone();
        if self.in_player && self.fullscreen {
            return None;
        }
        let bar_h = if self.mini { 36.0 } else { 46.0 };
        let maximized = ctx.input(|i| i.viewport().maximized.unwrap_or(false));
        let win_w = ctx
            .input(|i| i.viewport().inner_rect)
            .map_or_else(|| ctx.content_rect().width(), |r| r.width());
        let wide = win_w >= 920.0;
        let bar_bg = if self.in_player { k::PITCH } else { k::bg() };
        let mut controls_rect = None;

        egui::Panel::top("window-title-bar")
            .exact_size(bar_h)
            .frame(
                egui::Frame::new()
                    .fill(bar_bg)
                    .stroke(Stroke::NONE)
                    .inner_margin(Margin::symmetric(14, 0)),
            )
            .show(ui, |ui| {
                let full_rect = ui.max_rect();
                let mut action = None;
                ui.horizontal_centered(|ui| {
                    ui.spacing_mut().item_spacing.x = 8.0;
                    let controls_w = k::window_controls_width(self.mini);
                    if self.in_player || !wide {
                        let badge_sz = if self.mini { 18.0 } else { 22.0 };
                        let (badge_r, _) =
                            ui.allocate_exact_size(vec2(badge_sz, badge_sz), Sense::hover());
                        k::paint_brand_badge(ui.painter(), badge_r);

                        let title_text = if self.in_player {
                            if let Some(cur) = &self.current {
                                format!("GX Player  ·  {}", k::ellipsize(&cur.title, 48))
                            } else {
                                "GX Player".to_string()
                            }
                        } else {
                            "GX Player".to_string()
                        };
                        let label_max_w = (ui.available_width() - controls_w - 12.0).max(0.0);
                        if label_max_w >= 24.0 {
                            ui.allocate_ui_with_layout(
                                vec2(label_max_w, bar_h),
                                Layout::left_to_right(Align::Center),
                                |ui| {
                                    ui.add(
                                        egui::Label::new(
                                            RichText::new(title_text)
                                                .size(if self.mini { 12.0 } else { 13.0 })
                                                .family(k::semibold())
                                                .color(if self.in_player {
                                                    k::CINEMA_INK2
                                                } else {
                                                    k::text2()
                                                }),
                                        )
                                        .truncate(),
                                    );
                                },
                            );
                        }
                    }

                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        let (cr, act) =
                            k::window_controls_bar(ui, maximized, self.mini, self.in_player);
                        controls_rect = Some(cr);
                        action = act;
                    });
                });

                // Drag anywhere on the title bar outside the window controls capsule.
                let drag_right = controls_rect.map_or(full_rect.right(), |cr| cr.left() - 8.0);
                let drag_rect = Rect::from_min_max(
                    pos2(full_rect.left(), full_rect.top() + 4.0),
                    pos2(drag_right, full_rect.bottom()),
                );
                if drag_rect.width() > 20.0 {
                    let drag_resp = ui.interact(
                        drag_rect,
                        Id::new("window-titlebar-drag"),
                        Sense::click_and_drag(),
                    );
                    if drag_resp.drag_started_by(egui::PointerButton::Primary) {
                        ctx.send_viewport_cmd(ViewportCommand::StartDrag);
                    }
                    if drag_resp.double_clicked() {
                        if !maximized && self.mini {
                            self.mini = false;
                            ctx.send_viewport_cmd(ViewportCommand::WindowLevel(
                                egui::WindowLevel::Normal,
                            ));
                        }
                        ctx.send_viewport_cmd(ViewportCommand::Maximized(!maximized));
                    }
                }

                if let Some(act) = action {
                    match act {
                        k::WindowAction::Minimize => {
                            ctx.send_viewport_cmd(ViewportCommand::Minimized(true))
                        }
                        k::WindowAction::MaximizeToggle => {
                            if !maximized && self.mini {
                                self.mini = false;
                                ctx.send_viewport_cmd(ViewportCommand::WindowLevel(
                                    egui::WindowLevel::Normal,
                                ));
                            }
                            ctx.send_viewport_cmd(ViewportCommand::Maximized(!maximized));
                        }
                        k::WindowAction::Close => ctx.send_viewport_cmd(ViewportCommand::Close),
                    }
                }
            });

        controls_rect
    }

    fn handle_window_resize(&self, ctx: &egui::Context, controls_rect: Option<Rect>) {
        let maximized = ctx.input(|i| i.viewport().maximized.unwrap_or(false));
        if self.fullscreen || maximized {
            return;
        }
        let screen = ctx.content_rect();
        let edge = 5.0_f32;
        let Some(pos) = ctx.input(|i| i.pointer.hover_pos()) else {
            return;
        };
        if controls_rect.is_some_and(|cr| cr.expand(2.0).contains(pos)) {
            return;
        }
        let left = pos.x <= screen.left() + edge;
        let right = pos.x >= screen.right() - edge;
        let top = pos.y <= screen.top() + 4.0;
        let bottom = pos.y >= screen.bottom() - edge;

        use egui::viewport::ResizeDirection;
        let dir = match (left, right, top, bottom) {
            (true, _, true, _) => Some((ResizeDirection::NorthWest, egui::CursorIcon::ResizeNwSe)),
            (_, true, true, _) => Some((ResizeDirection::NorthEast, egui::CursorIcon::ResizeNeSw)),
            (true, _, _, true) => Some((ResizeDirection::SouthWest, egui::CursorIcon::ResizeNeSw)),
            (_, true, _, true) => Some((ResizeDirection::SouthEast, egui::CursorIcon::ResizeNwSe)),
            (true, _, _, _) => Some((ResizeDirection::West, egui::CursorIcon::ResizeHorizontal)),
            (_, true, _, _) => Some((ResizeDirection::East, egui::CursorIcon::ResizeHorizontal)),
            (_, _, true, _) => Some((ResizeDirection::North, egui::CursorIcon::ResizeVertical)),
            (_, _, _, true) => Some((ResizeDirection::South, egui::CursorIcon::ResizeVertical)),
            _ => None,
        };
        if let Some((rd, cursor)) = dir {
            ctx.set_cursor_icon(cursor);
            if ctx.input(|i| i.pointer.primary_pressed()) {
                ctx.send_viewport_cmd(ViewportCommand::BeginResize(rd));
            }
        }
    }

    fn toggle_fullscreen(&mut self, ctx: &egui::Context) {
        self.fullscreen = !self.fullscreen;
        self.fullscreen_changed_at = Some(Instant::now());
        if self.fullscreen && self.mini {
            self.mini = false;
            ctx.send_viewport_cmd(ViewportCommand::WindowLevel(egui::WindowLevel::Normal));
        }
        ctx.send_viewport_cmd(ViewportCommand::Fullscreen(self.fullscreen));
    }

    pub(crate) fn toggle_mini(&mut self, ctx: &egui::Context) {
        self.mini = !self.mini;
        if self.mini {
            if self.fullscreen {
                self.fullscreen = false;
                self.fullscreen_changed_at = Some(Instant::now());
                ctx.send_viewport_cmd(ViewportCommand::Fullscreen(false));
            }
            let maximized = ctx.input(|i| i.viewport().maximized.unwrap_or(false));
            if maximized {
                ctx.send_viewport_cmd(ViewportCommand::Maximized(false));
            } else {
                self.normal_size = ctx.input(|i| i.viewport().inner_rect.map(|r| r.size()));
            }
            ctx.send_viewport_cmd(ViewportCommand::InnerSize(vec2(560.0, 315.0)));
            ctx.send_viewport_cmd(ViewportCommand::WindowLevel(egui::WindowLevel::AlwaysOnTop));
            self.sheet = None;
        } else {
            ctx.send_viewport_cmd(ViewportCommand::InnerSize(
                self.normal_size.unwrap_or(vec2(1360.0, 820.0)),
            ));
            ctx.send_viewport_cmd(ViewportCommand::WindowLevel(egui::WindowLevel::Normal));
        }
    }

    pub(crate) fn wake(&mut self) {
        self.hud_visible = true;
        self.last_activity = Instant::now();
    }

    pub(crate) fn toast(&mut self, text: String) {
        self.toast = Some((text, Instant::now()));
    }

    pub(crate) fn show_osd(
        &mut self,
        icon: Icon,
        title: &str,
        value: String,
        fraction: Option<f32>,
    ) {
        self.osd = Some(Osd {
            icon,
            title: title.to_string(),
            value,
            fraction,
            at: Instant::now(),
        });
    }

    fn toggle_sheet(&mut self, s: Sheet) {
        self.sheet = if self.sheet == Some(s) { None } else { Some(s) };
        if self.sheet.is_some() {
            self.show_speed_picker = false;
            self.show_resolution_picker = false;
            self.show_player_jam_popup = false;
        }
        self.wake();
    }

    // ---------- input ----------

    fn handle_dropped(&mut self, ctx: &egui::Context) {
        let dropped: Vec<PathBuf> = ctx.input(|i| {
            i.raw
                .dropped_files
                .iter()
                .map(|f| f.path().to_path_buf())
                .collect()
        });
        for p in dropped {
            self.open_path(&p);
        }
    }

    fn handle_keys(&mut self, ctx: &egui::Context) {
        let open_shortcut = ctx.input(|i| i.modifiers.ctrl && i.key_pressed(Key::O));
        if open_shortcut {
            if let Some(p) = rfd::FileDialog::new()
                .add_filter(
                    "Media",
                    &["mp4", "mkv", "mov", "webm", "avi", "m4v", "ts", "flv"],
                )
                .pick_file()
            {
                self.open_path(&p);
            }
            return;
        }
        if ctx.egui_wants_keyboard_input() {
            return;
        }
        if !self.in_player {
            if ctx.input(|i| i.key_pressed(Key::Escape)) {
                if self.show_update_dialog
                    && self
                        .update_available
                        .as_ref()
                        .is_none_or(|info| !self.update_downloading && !info.mandatory)
                {
                    self.show_update_dialog = false;
                } else if self.show_current_update {
                    self.show_current_update = false;
                } else if self.show_selection_properties {
                    self.show_selection_properties = false;
                } else if self.show_home_jam_sheet {
                    self.show_home_jam_sheet = false;
                } else if self.show_actions_menu {
                    self.show_actions_menu = false;
                } else if self.show_sort_menu {
                    self.show_sort_menu = false;
                } else if self.net_shares.show_add_modal {
                    self.net_shares.show_add_modal = false;
                } else if self.show_url {
                    self.show_url = false;
                } else if self.show_new_folder {
                    self.show_new_folder = false;
                    self.new_folder_name.clear();
                } else if self.selection_mode {
                    self.clear_selection();
                } else if self.s.home_view == HomeViewTab::NetworkShares
                    && self.net_shares.active_server_id.is_some()
                {
                    let srv = self
                        .net_shares
                        .active_server_id
                        .as_ref()
                        .and_then(|id| self.s.network_servers.iter().find(|s| &s.id == id))
                        .cloned();
                    if self.net_shares.nav_stack.len() > 1 {
                        if let Some(srv) = srv {
                            self.net_shares.nav_stack.pop();
                            if let Some((lbl, path)) = self.net_shares.nav_stack.last().cloned() {
                                self.net_shares.nav_stack.pop();
                                self.open_net_server_path(srv, lbl, path, false, ctx);
                            }
                        }
                    } else {
                        self.net_shares.active_server_id = None;
                        self.net_shares.nav_stack.clear();
                        self.net_shares.entries.clear();
                        self.net_shares.browse_error = None;
                    }
                } else if self.s.home_view == HomeViewTab::Settings {
                    if self.settings_page != SettingsPage::Overview {
                        self.settings_page = SettingsPage::Overview;
                    } else {
                        self.switch_home_view(HomeViewTab::Explorer);
                    }
                } else if matches!(
                    self.s.home_view,
                    HomeViewTab::WatchTogether
                        | HomeViewTab::NetworkShares
                        | HomeViewTab::Downloader
                        | HomeViewTab::StatusSaver
                        | HomeViewTab::HiddenStatus
                        | HomeViewTab::PrivateVault
                        | HomeViewTab::RecycleBin
                ) {
                    self.switch_home_view(HomeViewTab::Explorer);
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
                    egui::Event::Key {
                        key,
                        pressed: true,
                        modifiers,
                        ..
                    } => Some((*key, *modifiers)),
                    _ => None,
                })
                .collect()
        });
        let step = 5.0_f64;
        for (key, mods) in keys {
            if self.locked && !(mods.ctrl && key == Key::L) {
                continue;
            }
            match key {
                Key::Space | Key::K => self.toggle_play(),
                Key::ArrowLeft => self.seek_by(if mods.shift { -60.0 } else { -step }),
                Key::ArrowRight => self.seek_by(if mods.shift { 60.0 } else { step }),
                Key::J if !mods.ctrl => self.seek_by(-10.0),
                Key::L if !mods.ctrl => self.seek_by(10.0),
                Key::L if mods.ctrl => {
                    self.locked = !self.locked;
                    self.wake();
                    let t = if self.locked {
                        "Controls locked — press Ctrl+L to unlock"
                    } else {
                        "Controls unlocked"
                    };
                    self.toast(t.into());
                }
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
                    if self.show_player_jam_popup {
                        self.show_player_jam_popup = false;
                    } else if self.fullscreen {
                        self.toggle_fullscreen(ctx);
                    } else if self.mini {
                        self.toggle_mini(ctx);
                    } else if self.show_speed_picker || self.show_resolution_picker {
                        self.show_speed_picker = false;
                        self.show_resolution_picker = false;
                    } else if self.sheet.is_some() {
                        self.sheet = None;
                    } else {
                        self.go_home(ctx);
                    }
                }
                Key::M => self.toggle_mute(),
                Key::C => {
                    self.subs_visible = !self.subs_visible;
                    self.apply_live_subtitle_config();
                    let t = if self.subs_visible {
                        "Subtitles on"
                    } else {
                        "Subtitles off"
                    };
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
                Key::V => {
                    self.aspect = self.aspect.next();
                    self.pan = Vec2::ZERO;
                    self.show_osd(
                        Icon::Aspect,
                        "Screen",
                        self.aspect.label().to_string(),
                        None,
                    );
                }
                Key::B => self.s.show_library = !self.s.show_library,
                Key::I => self.toggle_sheet(Sheet::More),
                Key::E => self.toggle_sheet(Sheet::Audio),
                Key::H => {
                    self.s.hw_decode = !self.s.hw_decode;
                    let p = self.pos();
                    self.restart_at(p);
                    let t = if self.s.hw_decode {
                        "Hardware decoding"
                    } else {
                        "Software decoding"
                    };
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
        self.apply_live_subtitle_config();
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
        entry.sort_by(|a, b| {
            a.pos
                .partial_cmp(&b.pos)
                .unwrap_or(std::cmp::Ordering::Equal)
        });
        self.s.save();
        self.toast(format!("Bookmarked {}", k::fmt_time(p)));
    }

    fn handle_canvas_input(&mut self, ctx: &egui::Context, resp: &egui::Response, canvas: Rect) {
        let now = Instant::now();
        let (hover, moved, scroll, mods, press_origin, primary_down) = ctx.input(|i| {
            (
                i.pointer.hover_pos(),
                i.pointer.delta(),
                i.smooth_scroll_delta,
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
                let (lo, hi) = (
                    m::SUB_PINCH_MIN_SP / m::SUB_BASE_SP,
                    m::SUB_PINCH_MAX_SP / m::SUB_BASE_SP,
                );
                self.s.sub_scale = (self.s.sub_scale * (1.0 + scroll.y * 0.002)).clamp(lo, hi);
                let sp = self.s.sub_scale * m::SUB_BASE_SP;
                self.show_osd(Icon::Subs, "Subtitle size", format!("{sp:.0} sp"), None);
            } else if mods.ctrl && (self.s.has(bits::PINCH_ZOOM) || self.s.has(bits::ZOOM_AND_PAN))
            {
                self.zoom = m::clamp_zoom(self.zoom * (1.0 + scroll.y * 0.0015));
                self.show_osd(
                    Icon::Zoom,
                    "Zoom",
                    format!("{:.0}%", self.zoom * 100.0),
                    None,
                );
            } else if self.s.has(bits::VOLUME) {
                self.set_volume(self.s.volume_pct + scroll.y / 50.0 * m::VOLUME_STEP_PERCENT);
            }
        }

        // Long press: fast speed while held.
        if resp.is_pointer_button_down_on() && primary_down {
            if self.gesture.press_at.is_none() {
                // P5+0x0a7c: pressing on subtitle text (with subtitle-move on) highlights it.
                let on_text = press_origin
                    .zip(self.sub_rect)
                    .is_some_and(|(p, r)| r.contains(p));
                self.gesture.on_sub_text =
                    on_text && self.subs_visible && self.s.has(bits::SUBTITLE_MOVE);
            }
            let started = *self.gesture.press_at.get_or_insert(now);
            let still = press_origin
                .zip(hover)
                .is_none_or(|(a, b)| (a.distance(b) as f64) < m::TOUCH_SLOP);
            if still
                && !self.gesture.long_fired
                && matches!(self.gesture.mode, GMode::Idle | GMode::Undecided)
                && started.elapsed() >= ms(m::LONG_PRESS_MS)
                && self.s.has(bits::LONG_PRESS_FAST)
                && self.playing
                && (!self.jam.snap.active || self.jam.snap.can_control_playback)
            {
                self.gesture.long_fired = true;
                self.gesture.last_step_x =
                    hover.or(press_origin).map_or(canvas.center().x, |p| p.x);
                self.pending_tap = None;
                self.fast_hold = true;
                self.fast_hold_speed = m::long_press_target_speed(self.speed, self.s.fast_speed);
                self.apply_rate(true);
                if self.jam.snap.active {
                    self.jam.send(JamCmd::ReqRate(self.fast_hold_speed as f32));
                }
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
                            if self.jam.snap.active {
                                self.jam.send(JamCmd::ReqRate(self.fast_hold_speed as f32));
                            }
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
                        Direction::Left | Direction::Right if !g.secondary && s.has(bits::SEEK) => {
                            GMode::Seek
                        }
                        Direction::Up | Direction::Down
                            if g.secondary && s.has(bits::SPEED_DRAG) =>
                        {
                            GMode::Speed
                        }
                        // P5+0x0569: an up/down drag that starts on subtitle text moves it.
                        Direction::Up | Direction::Down
                            if !g.secondary && g.on_sub_text && s.has(bits::SUBTITLE_MOVE) =>
                        {
                            GMode::SubMove
                        }
                        Direction::Up | Direction::Down if !g.secondary => {
                            match m::vertical_target(
                                start.x - canvas.left(),
                                canvas.width(),
                                s.gestures,
                            ) {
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
                    let preview = (self.gesture.start_pos + delta)
                        .clamp(0.0, if d > 0.0 { d } else { f64::MAX });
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
                    let frac = if d > 0.0 {
                        Some((preview / d) as f32)
                    } else {
                        None
                    };
                    self.show_osd(
                        if shown >= 0.0 {
                            Icon::Forward
                        } else {
                            Icon::Rewind
                        },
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
                    self.s.sub_bottom =
                        (self.gesture.start_sub + dy_up).clamp(0.0, canvas.height() * 0.8);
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
                if self.jam.snap.active && self.jam.snap.can_control_playback {
                    self.jam.send(JamCmd::ReqRate(self.speed as f32));
                }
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
        let fitted = self
            .video_rect(canvas, self.src_size.x, self.src_size.y, ppp)
            .size()
            * z;
        let bound = ((fitted - canvas.size()) / 2.0).max(Vec2::ZERO);
        let off = (canvas.center() - p) * z;
        self.pan = vec2(
            off.x.clamp(-bound.x, bound.x),
            off.y.clamp(-bound.y, bound.y),
        );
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
        self.tap_seek = Some(TapSeek {
            forward,
            total,
            at: Instant::now(),
        });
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
            ui.label(
                RichText::new("Universal Stream & Link")
                    .size(15.0)
                    .family(k::semibold())
                    .color(k::text()),
            );
            ui.label(
                RichText::new("Paste a direct stream (.m3u8, .mpd, .mp4) or YouTube, Instagram, TikTok, Pinterest, Reddit, X, Vimeo link.")
                    .size(12.0)
                    .color(k::text2()),
            );
            ui.add_space(6.0);
            let w = ui.available_width();
            let edit = k::text_input_box(ui, &mut self.url, "https://example.com/video.m3u8", w);
            if edit.changed() {
                if let Some(extracted) = crate::link_downloader::extract_first_http_url(&self.url) {
                    if self.url.contains(char::is_whitespace) || self.url.len() > extracted.len() + 10 {
                        self.url = extracted;
                    }
                }
            }
            if let Some(clip) = self.downloader_clip_candidate.clone() {
                if clip != self.url.trim() {
                    ui.add_space(6.0);
                    let plat = crate::link_downloader::classify_url(&clip);
                    ui.horizontal(|ui| {
                        ui.label(
                            RichText::new(format!("Clipboard ({})", plat.label()))
                                .size(11.5)
                                .family(k::semibold())
                                .color(k::text2()),
                        );
                        if k::chip(ui, "Use Clipboard Link", false).clicked() {
                            self.url = clip.clone();
                        }
                    });
                }
            }
            if let Some(norm) = crate::link_downloader::normalize_input_url(&self.url) {
                let kind = crate::link_downloader::classify_url(&norm);
                ui.add_space(4.0);
                ui.label(
                    RichText::new(format!("Auto-detected: {}", kind.label()))
                        .size(11.5)
                        .family(k::semibold())
                        .color(k::text()),
                );
            }
            ui.add_space(6.0);
            ui.label(RichText::new("User-Agent").size(11.5).color(k::text2()));
            ui.add_space(3.0);
            k::text_input_box(
                ui,
                &mut self.s.http_user_agent,
                "GXPlayer/1.0.4 (Windows)",
                w,
            );
            let enter = edit.lost_focus() && ui.input(|i| i.key_pressed(Key::Enter));
            if !self.s.recent_streams.is_empty() {
                ui.add_space(4.0);
                let mut picked: Option<String> = None;
                ui.horizontal_wrapped(|ui| {
                    for prev in self.s.recent_streams.iter().take(5) {
                        let label = prev
                            .rsplit('/')
                            .next()
                            .filter(|s| !s.is_empty())
                            .unwrap_or(prev.as_str());
                        if k::chip(ui, label, false).clicked() {
                            picked = Some(prev.clone());
                        }
                    }
                });
                if let Some(p) = picked {
                    self.url = p;
                }
            }
            ui.add_space(6.0);
            ui.horizontal_wrapped(|ui| {
                ui.spacing_mut().item_spacing = vec2(8.0, 6.0);
                if (k::chip(ui, "Play", true).clicked() || enter) && !self.url.trim().is_empty() {
                    let u = crate::link_downloader::normalize_input_url(&self.url)
                        .unwrap_or_else(|| self.url.trim().to_string());
                    if self.s.http_user_agent.trim().is_empty() {
                        self.s.http_user_agent = crate::settings::default_user_agent();
                    }
                    self.s.recent_streams.retain(|x| x != &u);
                    self.s.recent_streams.insert(0, u.clone());
                    self.s.recent_streams.truncate(12);
                    self.s.save();
                    let title = u.rsplit('/').next().unwrap_or("Stream").to_string();
                    self.show_url = false;
                    self.open_media(u, title);
                }
                if k::chip(
                    ui,
                    "Preview & Qualities",
                    !self.downloader_inspecting
                        && crate::link_downloader::looks_like_http_url(&self.url),
                )
                .clicked()
                {
                    let u = self.url.clone();
                    self.on_downloader_input_changed(u.clone());
                    self.inspect_link_or_playlist(&u, ui.ctx());
                    self.show_url = false;
                    self.switch_home_view(HomeViewTab::Downloader);
                }
                if k::chip(ui, "Download", false).clicked() && !self.url.trim().is_empty() {
                    let u = self.url.clone();
                    self.downloader_url_input = u.clone();
                    self.enqueue_link_download(&u, "", self.downloader_quality, ui.ctx());
                    self.show_url = false;
                    self.switch_home_view(HomeViewTab::Downloader);
                }
                if crate::jam::DesktopJamController::is_configured()
                    && crate::link_downloader::looks_like_http_url(&self.url)
                    && k::chip_icon(ui, Icon::Groups, "Watch Together", false, k::text()).clicked()
                {
                    let u = crate::link_downloader::normalize_input_url(&self.url)
                        .unwrap_or_else(|| self.url.trim().to_string());
                    let ua = if self.s.http_user_agent.trim().is_empty() {
                        "GXPlayer (Windows)".to_string()
                    } else {
                        self.s.http_user_agent.clone()
                    };
                    if self.jam.snap.active {
                        self.jam.send(JamCmd::ChangeLinkVideo {
                            url: u,
                            user_agent: ua,
                            from_local_open: true,
                        });
                    } else {
                        self.jam.send(JamCmd::StartHostLink {
                            url: u,
                            user_agent: ua,
                            display_name: self.jam.display_name_input.clone(),
                            relay_only: self.s.jam_relay_only,
                        });
                        self.show_home_jam_sheet = true;
                    }
                    self.show_url = false;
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

    pub(crate) fn switch_home_view(&mut self, view: HomeViewTab) {
        if self.s.home_view == HomeViewTab::PrivateVault && view != HomeViewTab::PrivateVault {
            self.lock_private_vault();
        }
        if self.s.home_view == HomeViewTab::Downloader && view != HomeViewTab::Downloader {
            self.stop_downloader_preview();
            self.browser_webview.hide();
        }
        self.s.home_view = view;
        if view == HomeViewTab::Settings {
            self.settings_page = SettingsPage::Overview;
        }
        if view != HomeViewTab::Explorer {
            self.folder_filter = None;
        }
        self.flat_limit = 240;
        self.show_actions_menu = false;
        self.show_sort_menu = false;
        self.show_home_jam_sheet = false;
        self.show_url = false;
        self.show_new_folder = false;
        self.s.save();
    }

    pub(crate) fn go_explorer_dir(&mut self, dir: Option<PathBuf>) {
        self.switch_home_view(HomeViewTab::Explorer);
        self.drive_filter = None;
        self.folder_filter = None;
        self.explorer_dir = dir;
    }

    fn library_ui(&mut self, ui: &mut Ui) {
        ui.horizontal(|ui| {
            ui.label(
                RichText::new("Library")
                    .size(22.0)
                    .family(k::semibold())
                    .color(k::text()),
            );
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                if k::icon_button(ui, Icon::Plus, 30.0, false, "Add a folder to the library")
                    .clicked()
                {
                    if let Some(dir) = rfd::FileDialog::new().pick_folder() {
                        self.open_path(&dir);
                    }
                }
                let spin = if self.scan_rx.is_some() && !self.s.reduce_motion {
                    (ui.input(|i| i.time) as f32 * 5.0) % (2.0 * std::f32::consts::PI)
                } else {
                    -1.0
                };
                if k::icon_button_live(
                    ui,
                    Icon::Refresh,
                    30.0,
                    self.scan_rx.is_some(),
                    "Scan again",
                    spin,
                )
                .clicked()
                {
                    self.rescan();
                }
            });
        });
        let folders = self.folder_summaries();
        let n = self.items.len();
        ui.horizontal(|ui| {
            ui.spacing_mut().item_spacing.x = 4.0;
            let meta_w = (ui.available_width() - 96.0).max(80.0);
            ui.allocate_ui_with_layout(
                vec2(meta_w, 24.0),
                Layout::left_to_right(Align::Center),
                |ui| {
                    ui.add(
                        egui::Label::new(
                            RichText::new(format!(
                                "{} videos · {} fld",
                                k::fmt_count(n),
                                folders.len()
                            ))
                            .size(11.5)
                            .monospace()
                            .color(k::text3()),
                        )
                        .truncate(),
                    );
                },
            );
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                let dir_glyph = if self.s.sort_desc { "↓" } else { "↑" };
                if k::chip(ui, dir_glyph, self.s.sort_desc)
                    .on_hover_text("Flip sort direction")
                    .clicked()
                {
                    self.s.sort_desc = !self.s.sort_desc;
                    self.sort_items();
                    self.s.save();
                }
                if k::chip(ui, self.s.sort.label(), false)
                    .on_hover_text("Change the sort order")
                    .clicked()
                {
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
        if !self.using_mpv() && self.tools.is_none() {
            k::bento_frame().show(ui, |ui| {
                ui.label(RichText::new("Video engine not found").strong().color(k::text()));
                ui.label(
                    RichText::new(
                        "Install FFmpeg (for example: winget install Gyan.FFmpeg) to play files with the legacy engine.",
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
            ui.add_space(4.0);
            k::search_field(
                ui,
                Id::new("player-lib-search"),
                &mut self.search,
                "Search videos",
                ui.available_width(),
            );
            if let Some(f) = self.folder_filter.clone() {
                ui.horizontal(|ui| {
                    let name = f
                        .file_name()
                        .map(|n| n.to_string_lossy().to_string())
                        .unwrap_or_default();
                    ui.label(RichText::new(format!("In {name}")).color(k::text2()));
                    if k::chip(ui, "Show all", false).clicked() {
                        self.folder_filter = None;
                    }
                });
            }
        }
        ui.add_space(4.0);

        let cur = self
            .current
            .as_ref()
            .map(|c| c.source.clone())
            .unwrap_or_default();
        egui::ScrollArea::vertical()
            .id_salt("library")
            .auto_shrink([false, false])
            .scroll_bar_visibility(egui::scroll_area::ScrollBarVisibility::AlwaysHidden)
            .show(ui, |ui| {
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
                        let lbl = if self.showcase {
                            f.file_name()
                                .map(|n| n.to_string_lossy().to_string())
                                .filter(|s| !s.is_empty())
                                .unwrap_or_else(|| "Studio Library".into())
                        } else {
                            k::ellipsize(&f.display().to_string(), 34)
                        };
                        ui.label(RichText::new(lbl).color(k::text2()));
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
                    let (key, name, resp) = {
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
                        let resp = ui
                            .push_id(&it.key, |ui| {
                                ui.scope(|ui| {
                                    ui.multiply_opacity(row_alpha(row_i + 1));
                                    media_row(ui, &it.name, &meta, res.as_deref(), cc, it.thumb.as_ref(), progress, it.key == cur)
                                })
                                .inner
                            })
                            .inner;
                        (it.key.clone(), it.name.clone(), resp)
                    };
                    if ui.is_rect_visible(resp.rect.expand(120.0)) {
                        self.request_item_meta(idx);
                    }
                    if resp.clicked() {
                        open = Some((key, name));
                    }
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
        } else if let Some((mw, mh)) = self
            .mpv
            .as_ref()
            .filter(|_| self.using_mpv())
            .map(|e| e.video_dimensions())
            .filter(|&(w, h)| w > 0 && h > 0)
        {
            (mw as f32, mh as f32)
        } else if let Some(f) = &self.shown {
            (f.w as f32, f.h as f32)
        } else if let Some(info) = self.info().filter(|i| i.width > 0 && i.height > 0) {
            (info.width as f32, info.height as f32)
        } else {
            (1280.0, 720.0)
        };
        self.src_size = vec2(sw, sh);
        let rect = self.video_rect(canvas, sw, sh, ui.ctx().pixels_per_point());
        if demo {
            self.ambient.set_sample(ambient::demo_sample(pos));
        }
        let b = m::brightness_curve(
            self.s.brightness_level.round(),
            m::BRIGHTNESS_STEPS,
            m::BRIGHTNESS_MIN,
        ) as f32;
        let stage_tint =
            eye_comfort_tint(b, self.s.night_filter_enabled, self.s.night_filter_strength);
        self.paint_ambient(&painter, canvas, rect, ui.ctx(), stage_tint);
        let clipped = painter.with_clip_rect(canvas.intersect(rect));
        if self.video_off || (!demo && self.info().is_some_and(|i| i.width == 0)) {
            paint_audio_only(
                &painter,
                canvas,
                self.current.as_ref().map_or("", |c| c.title.as_str()),
                pos,
                stage_tint,
            );
        } else if demo {
            demo::paint_tinted(&clipped, rect, pos, stage_tint);
        } else if self.using_mpv() {
            let ppp = ui.ctx().pixels_per_point();
            let target_px = (
                ((rect.width() * ppp).round() as i32).max(sw as i32).max(16),
                ((rect.height() * ppp).round() as i32)
                    .max(sh as i32)
                    .max(16),
            );
            let tint = [
                stage_tint.r() as f32 / 255.0,
                stage_tint.g() as f32 / 255.0,
                stage_tint.b() as f32 / 255.0,
                stage_tint.a() as f32 / 255.0,
            ];
            if let Some(cb) = self
                .mpv
                .as_ref()
                .and_then(|m| m.paint_callback(canvas.intersect(rect), rect, target_px, tint))
            {
                clipped.add(cb);
            }
        } else if let Some(tex) = &self.tex {
            clipped.image(
                tex.id(),
                rect,
                Rect::from_min_max(pos2(0.0, 0.0), pos2(1.0, 1.0)),
                stage_tint,
            );
        }

        (self.sub_rect, self.sub_area_top) = if self.using_mpv() && !demo {
            let size = (m::SUB_BASE_SP * self.s.sub_scale * 1.5).clamp(8.0, 160.0);
            let lift = if (self.hud_visible || !self.playing || self.ended) && !self.locked {
                112.0
            } else {
                28.0
            };
            let bottom = canvas.bottom() - lift - self.s.sub_bottom;
            (None, Some(bottom - size * 2.6))
        } else {
            self.paint_subtitles(&painter, canvas, pos, stage_tint)
        };
        self.paint_badges(&painter, canvas);
        self.paint_player_jam_overlay(ui);

        if self.waiting_since.is_some_and(|t| t.elapsed() > ms(350)) {
            let r = Rect::from_center_size(canvas.center(), vec2(44.0, 44.0));
            ui.put(r, egui::Spinner::new().size(44.0).color(Color32::WHITE));
        }
        self.handle_canvas_input(ui.ctx(), &resp, canvas);
    }

    /// Apple-style ambient video light: smooth Gaussian-diffused GPU lightmap behind the video
    /// with critically-damped transitions and clean fade in/out.
    fn paint_ambient(
        &mut self,
        painter: &egui::Painter,
        canvas: Rect,
        video: Rect,
        ctx: &egui::Context,
        tint: Color32,
    ) {
        let enabled = !self.video_off
            && self.s.ambient_light
            && (self.tex.is_some() || self.is_demo() || self.using_mpv());
        self.ambient.step_and_paint_glow(
            painter,
            canvas,
            video,
            ctx,
            tint,
            enabled,
            self.s.reduce_motion,
        );
    }

    fn video_rect(&self, canvas: Rect, w: f32, h: f32, ppp: f32) -> Rect {
        let area = canvas.size();
        let fit = |a: f32| {
            if area.x / area.y > a {
                vec2(area.y * a, area.y)
            } else {
                vec2(area.x, area.x / a)
            }
        };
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
            Aspect::R21x9 => fit(21.0 / 9.0),
            Aspect::Original => {
                let (ow, oh) = self
                    .info()
                    .map_or((w, h), |i| (i.width as f32, i.height as f32));
                vec2(ow, oh) / ppp
            }
        };
        Rect::from_center_size(canvas.center() + self.pan, size * self.zoom)
    }

    /// Draws the active subtitle lines; returns the text's box and the top of the subtitle area
    /// (two lines high when nothing is showing, like MX's SubView).
    fn paint_subtitles(
        &self,
        painter: &egui::Painter,
        canvas: Rect,
        pos: f64,
        tint: Color32,
    ) -> (Option<Rect>, Option<f32>) {
        if !self.subs_visible || self.subs.is_empty() {
            return (None, None);
        }
        let size = (m::SUB_BASE_SP * self.s.sub_scale * 1.5).clamp(8.0, 160.0);
        let lift = if (self.hud_visible || !self.playing || self.ended) && !self.locked {
            112.0
        } else {
            28.0
        };
        let bottom = canvas.bottom() - lift - self.s.sub_bottom;
        let empty_top = bottom - size * 2.6;
        let text: Vec<&str> =
            subtitles::active_scaled(&self.subs, pos, self.sub_speed, self.sub_delay)
                .map(|c| c.text.as_str())
                .collect();
        let has_text = !text.is_empty();
        let sub_alpha = k::spring_bool(
            painter.ctx(),
            Id::new("sub-fade-spring"),
            has_text,
            0.16,
            1.0,
            !self.s.sub_fade_out || self.s.reduce_motion,
        )
        .clamp(0.0, 1.0);
        if !has_text {
            return (None, Some(empty_top));
        }
        let font = FontId::proportional(size);
        let [r, g, b] = self.s.sub_color;
        let color = multiply_color(Color32::from_rgb(r, g, b), tint).gamma_multiply(sub_alpha);
        let wrap = canvas.width() * 0.86;
        let lines: Vec<String> = text.join("\n").lines().map(str::to_string).collect();
        let galleys: Vec<_> = lines
            .iter()
            .map(|l| (painter.layout(l.clone(), font.clone(), color, wrap), l))
            .collect();
        let total_h: f32 = galleys.iter().map(|(g, _)| g.size().y).sum();
        let max_w = galleys.iter().map(|(g, _)| g.size().x).fold(0.0, f32::max);
        let x_for = |w: f32| match self.s.sub_alignment {
            1 => canvas.left() + canvas.width() * 0.07,
            5 => canvas.right() - canvas.width() * 0.07 - w,
            _ => canvas.center().x - w / 2.0,
        };
        let pad = if self.s.sub_background || self.gesture.on_sub_text {
            vec2(12.0, 6.0)
        } else {
            vec2(4.0, 2.0)
        };
        let text_rect =
            Rect::from_min_size(pos2(x_for(max_w), bottom - total_h), vec2(max_w, total_h))
                .expand2(pad);
        if self.gesture.on_sub_text {
            let [_, r, g, b] = m::SUBTITLE_PRESS_ARGB.to_be_bytes();
            let a = (m::SUBTITLE_PRESS_ARGB >> 24) as u8;
            painter.rect_filled(
                text_rect,
                8.0,
                Color32::from_rgba_unmultiplied(r, g, b, a).gamma_multiply(sub_alpha),
            );
        } else if self.s.sub_background {
            painter.rect_filled(
                text_rect,
                8.0,
                Color32::from_black_alpha(166).gamma_multiply(sub_alpha),
            );
        }
        let outline = (self.s.sub_border * 8.0).clamp(0.0, 4.0);
        let mut y = bottom - total_h;
        for (g, line) in galleys {
            let top_left = pos2(x_for(g.size().x), y);
            if outline > 0.25 {
                let shadow_col = Color32::from_black_alpha(230).gamma_multiply(sub_alpha);
                let dark = painter.layout(line.clone(), font.clone(), shadow_col, wrap);
                painter.galley(top_left + vec2(0.0, 1.5), dark.clone(), shadow_col);
                let ring = (outline * 0.45).max(0.8);
                for i in 0..8 {
                    let a = i as f32 * std::f32::consts::PI / 4.0;
                    painter.galley(
                        top_left + vec2(a.cos(), a.sin()) * ring,
                        dark.clone(),
                        shadow_col,
                    );
                }
            }
            y += g.size().y;
            painter.galley(top_left, g, color);
        }
        (Some(text_rect), Some(text_rect.top().min(empty_top)))
    }

    fn paint_badges(&self, painter: &egui::Painter, canvas: Rect) {
        if let Some(ts) = &self.tap_seek {
            let fade = 1.0
                - (ts.at.elapsed().as_secs_f32() / (m::TAP_SEEK_RESET_MS as f32 / 1000.0))
                    .clamp(0.0, 1.0);
            let cx = if ts.forward {
                canvas.right() - canvas.width() / 6.0
            } else {
                canvas.left() + canvas.width() / 6.0
            };
            let c = pos2(cx, canvas.center().y);
            painter.circle_filled(
                c,
                canvas.height() * 0.22,
                Color32::from_white_alpha((36.0 * fade) as u8),
            );
            let icon = Rect::from_center_size(c - vec2(0.0, 18.0), vec2(34.0, 34.0));
            let col = Color32::WHITE.gamma_multiply(fade);
            k::paint_icon(
                painter,
                if ts.forward {
                    Icon::Forward
                } else {
                    Icon::Rewind
                },
                icon,
                col,
            );
            let label = format!("{} {} s", if ts.forward { "+" } else { "−" }, ts.total);
            painter.text(
                c + vec2(0.0, 22.0),
                Align2::CENTER_CENTER,
                label,
                FontId::proportional(18.0),
                col,
            );
        }
        if self.fast_hold {
            let r = Rect::from_center_size(
                pos2(canvas.center().x, canvas.top() + 96.0),
                vec2(216.0, 52.0),
            );
            painter.rect_filled(r, 26.0, k::CINEMA_GLASS);
            painter.rect_stroke(
                r,
                26.0,
                Stroke::new(1.0, Color32::from_white_alpha(36)),
                egui::StrokeKind::Inside,
            );
            let label = format!("{:.2}×  >>", self.fast_hold_speed);
            painter.text(
                pos2(r.center().x, r.top() + 18.0),
                Align2::CENTER_CENTER,
                label,
                FontId::new(17.0, k::semibold()),
                k::CINEMA_INK,
            );
            painter.text(
                pos2(r.center().x, r.bottom() - 13.0),
                Align2::CENTER_CENTER,
                "Drag ← / → to adjust speed",
                FontId::proportional(11.0),
                k::CINEMA_INK2,
            );
        }
    }

    // ---------- drawing: floating controls ----------

    fn overlays(&mut self, ctx: &egui::Context) {
        let cv = self.canvas;
        let reduce = self.s.reduce_motion;
        let win_w = ctx
            .input(|i| i.viewport().inner_rect)
            .map_or(1360.0, |r| r.width());
        let dock_inspector = win_w >= 860.0 && !self.fullscreen && !self.mini;
        let sheet_open = self.sheet.is_some() && !self.locked;
        let show_hud = (self.hud_visible || !self.playing || self.ended)
            && !self.locked
            && (dock_inspector || !sheet_open);
        // Spring-driven HUD visibility (critically damped, zero overshoot)
        let hud =
            k::spring_bool(ctx, Id::new("hud-spring"), show_hud, 0.26, 1.0, reduce).clamp(0.0, 1.0);
        let mut bot_top = cv.bottom();
        if hud > 0.01 {
            // Protective edge gradient scrims (full-bleed, zero bottom cards)
            let scrim_painter = ctx.layer_painter(egui::LayerId::new(
                egui::Order::Middle,
                Id::new("cinema-scrim"),
            ));
            let top_scrim = Rect::from_min_size(cv.min, vec2(cv.width(), 112.0));
            let bot_scrim = Rect::from_min_size(
                pos2(cv.left(), cv.bottom() - 208.0),
                vec2(cv.width(), 208.0),
            );
            k::paint_vertical_scrim(&scrim_painter, top_scrim, true, (192.0 * hud) as u8);
            k::paint_vertical_scrim(&scrim_painter, bot_scrim, false, (228.0 * hud) as u8);

            if self.show_speed_picker || self.show_resolution_picker {
                egui::Area::new(Id::new("hud-picker-scrim"))
                    .order(egui::Order::Middle)
                    .fixed_pos(cv.min)
                    .show(ctx, |ui| {
                        let (_, r) = ui.allocate_exact_size(cv.size(), Sense::click());
                        ui.painter().rect_filled(
                            cv,
                            0.0,
                            Color32::from_black_alpha((44.0 * hud) as u8),
                        );
                        if r.clicked() {
                            self.show_speed_picker = false;
                            self.show_resolution_picker = false;
                        }
                    });
            }

            let top_w = (cv.width() - 32.0).max(220.0);
            let dock_w = (cv.width() - 48.0).clamp(260.0, 1680.0);
            let slide = if reduce { 0.0 } else { (1.0 - hud) * 14.0 };
            let top_resp = egui::Area::new(Id::new("top-bar"))
                .order(egui::Order::Foreground)
                .interactable(show_hud)
                .fixed_pos(pos2(cv.left() + 16.0, cv.top() + 14.0 - slide))
                .show(ctx, |ui| {
                    ui.multiply_opacity(hud);
                    self.top_bar(ui, top_w)
                });

            let bot_resp = egui::Area::new(Id::new("bottom-bar"))
                .order(egui::Order::Foreground)
                .interactable(show_hud)
                .pivot(Align2::CENTER_BOTTOM)
                .fixed_pos(pos2(cv.center().x, cv.bottom() - 14.0 + slide))
                .show(ctx, |ui| {
                    ui.multiply_opacity(hud);
                    self.bottom_bar(ui, dock_w)
                });
            if show_hud && (top_resp.response.hovered() || bot_resp.response.hovered()) {
                self.wake();
            }
            bot_top = bot_resp.response.rect.top().min(cv.bottom());
        } else {
            self.show_speed_picker = false;
            self.show_resolution_picker = false;
        }
        let up_next_showing = self.up_next_card(ctx, cv, hud, bot_top);
        self.skip_intro_pill(ctx, cv, hud, bot_top, up_next_showing);
        if self.locked && self.hud_visible {
            egui::Area::new(Id::new("lock"))
                .order(egui::Order::Foreground)
                .pivot(Align2::LEFT_CENTER)
                .fixed_pos(pos2(cv.left() + 24.0, cv.center().y))
                .show(ctx, |ui| {
                    k::cinema_glass_frame()
                        .corner_radius(30.0)
                        .inner_margin(Margin::same(6))
                        .show(ui, |ui| {
                            if k::cinema_icon_button(
                                ui,
                                Icon::Lock,
                                48.0,
                                true,
                                "Unlock the controls (L)",
                            )
                            .clicked()
                            {
                                self.locked = false;
                                self.wake();
                            }
                        });
                });
        }
        // Inspector: dock cleanly as right SidePanel on standard desktop widths so video & bottom dock never collide;
        // fall back to floating overlay sheet only in fullscreen/mini/narrow windows.
        if let Some(s) = self.sheet {
            self.last_sheet = s;
        }
        let open = sheet_open;
        let raw = k::spring_bool(ctx, Id::new("sheet-spring"), open, 0.28, 0.90, reduce);
        let alpha = raw.clamp(0.0, 1.0);
        let pad = 14.0;
        let float_w = (cv.width() - pad * 2.0).clamp(240.0, 352.0);
        if alpha > 0.01 && !dock_inspector {
            if open {
                egui::Area::new(Id::new("sheet-scrim"))
                    .order(egui::Order::Foreground)
                    .fixed_pos(cv.min)
                    .show(ctx, |ui| {
                        let (_, r) = ui.allocate_exact_size(cv.size(), Sense::click());
                        ui.painter().rect_filled(
                            cv,
                            0.0,
                            Color32::from_black_alpha((116.0 * alpha) as u8),
                        );
                        if r.clicked() {
                            self.sheet = None;
                        }
                    });
            }
            let sheet = self.last_sheet;
            let offset_x = if reduce { 0.0 } else { (1.0 - raw) * 56.0 };
            let sheet_h = (cv.height() - pad * 2.0).clamp(140.0, 660.0);
            let sheet_top = cv.center().y - sheet_h * 0.5;
            egui::Area::new(Id::new("sheet"))
                .order(egui::Order::Foreground)
                .interactable(open)
                .default_size(vec2(float_w, sheet_h))
                .pivot(Align2::RIGHT_TOP)
                .fixed_pos(pos2(cv.right() - pad + offset_x, sheet_top))
                .show(ctx, |ui| {
                    ui.multiply_opacity(alpha);
                    self.inspector_ui(ui, sheet, sheet_h, false)
                });
        }
        self.player_jam_modal_ui(ctx);
        self.player_jam_chat_drawer_ui(ctx, cv, hud > 0.5, bot_top);
        if !self.locked {
            let sheet_offset = if !dock_inspector && alpha > 0.01 {
                (float_w + pad) * alpha
            } else {
                0.0
            };
            let bri_dragging = self.gesture.mode == GMode::Brightness;
            let bri_active = bri_dragging
                || self
                    .brightness_hud_at
                    .is_some_and(|at| at.elapsed() < ms(1100));
            let b = m::brightness_curve(
                self.s.brightness_level.round(),
                m::BRIGHTNESS_STEPS,
                m::BRIGHTNESS_MIN,
            ) as f32;
            paint_side_meter_hud(
                ctx,
                SideMeterSpec {
                    id: "brightness-hud",
                    vis_id: "brightness-hud-vis",
                    spring_id: "brightness-hud-spring",
                    active: bri_active,
                    dragging: bri_dragging,
                    cleared: self.brightness_hud_at.is_none() && !bri_dragging,
                    cv,
                    hud,
                    reduce,
                    is_right: true,
                    right_inset: 20.0 + sheet_offset,
                    icon: Icon::Sun,
                    icon_phase: b,
                    value_text: format!("{:.0}%", b * 100.0),
                    fraction: b,
                    threshold_mark: None,
                    boost_color: None,
                    dimmed: false,
                },
            );

            let vol_dragging = self.gesture.mode == GMode::Volume;
            let vol_active =
                vol_dragging || self.volume_hud_at.is_some_and(|at| at.elapsed() < ms(1100));
            let boosted = self.s.volume_pct > 100.0 && !self.muted;
            let value_text = if self.muted {
                "Mute".to_string()
            } else {
                format!("{:.0}%", self.s.volume_pct)
            };
            paint_side_meter_hud(
                ctx,
                SideMeterSpec {
                    id: "volume-hud",
                    vis_id: "volume-hud-vis",
                    spring_id: "volume-hud-spring",
                    active: vol_active,
                    dragging: vol_dragging,
                    cleared: self.volume_hud_at.is_none() && !vol_dragging,
                    cv,
                    hud,
                    reduce,
                    is_right: false,
                    right_inset: 20.0,
                    icon: if self.muted { Icon::Mute } else { Icon::Volume },
                    icon_phase: if self.muted {
                        0.0
                    } else {
                        self.s.volume_pct / 100.0
                    },
                    value_text,
                    fraction: (self.s.volume_pct / m::VOLUME_MAX_PERCENT).clamp(0.0, 1.0),
                    threshold_mark: Some(100.0 / m::VOLUME_MAX_PERCENT),
                    boost_color: boosted.then_some(Color32::from_rgb(253, 223, 172)),
                    dimmed: self.muted,
                },
            );
        }
        if let Some(o) = &self.osd {
            let age = o.at.elapsed().as_secs_f32();
            if age < 0.9 {
                let appear = if self.s.reduce_motion {
                    1.0
                } else {
                    k::ease_back((age / 0.18).min(1.0))
                };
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
                        k::cinema_glass_frame()
                            .corner_radius(24.0)
                            .inner_margin(Margin::symmetric(28, 18))
                            .show(ui, |ui| {
                                ui.set_min_width(204.0 * scale);
                                ui.vertical_centered(|ui| {
                                    let (r, _) = ui.allocate_exact_size(
                                        vec2(34.0, 34.0) * scale,
                                        Sense::hover(),
                                    );
                                    k::paint_icon_live(
                                        ui.painter(),
                                        o.icon,
                                        r,
                                        k::CINEMA_INK,
                                        phase,
                                    );
                                    ui.label(
                                        RichText::new(&o.title).size(14.5).color(k::CINEMA_INK2),
                                    );
                                    if !o.value.is_empty() {
                                        ui.label(
                                            RichText::new(&o.value)
                                                .size(28.0 * scale)
                                                .family(k::semibold())
                                                .color(k::CINEMA_INK),
                                        );
                                    }
                                    if let Some(f) = o.fraction {
                                        let (r, _) = ui
                                            .allocate_exact_size(vec2(180.0, 5.0), Sense::hover());
                                        ui.painter().rect_filled(
                                            r,
                                            2.5,
                                            Color32::from_white_alpha(44),
                                        );
                                        let shown = k::spring_f32(
                                            ui.ctx(),
                                            Id::new("osd-bar-spring"),
                                            f.clamp(0.0, 1.0),
                                            0.16,
                                            1.0,
                                            reduce,
                                        );
                                        let filled = Rect::from_min_size(
                                            r.min,
                                            vec2(r.width() * shown.clamp(0.0, 1.0), r.height()),
                                        );
                                        ui.painter().rect_filled(filled, 2.5, k::CINEMA_INK);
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
                let rise = if self.s.reduce_motion {
                    0.0
                } else {
                    (1.0 - t_in) * 18.0
                };
                let toast_y = if hud > 0.5 {
                    bot_top.min(cv.bottom() - 140.0) - 14.0
                } else {
                    cv.bottom() - 48.0
                };
                egui::Area::new(Id::new("toast"))
                    .order(egui::Order::Tooltip)
                    .interactable(false)
                    .pivot(Align2::CENTER_BOTTOM)
                    .fixed_pos(pos2(cv.center().x, toast_y + rise))
                    .show(ctx, |ui| {
                        ui.multiply_opacity(alpha);
                        k::cinema_glass_frame()
                            .corner_radius(20.0)
                            .inner_margin(Margin::symmetric(18, 10))
                            .show(ui, |ui| {
                                ui.label(RichText::new(text).size(14.5).color(k::CINEMA_INK));
                            });
                    });
            }
        }
    }

    /// "Skip intro": glass pill at bottom-right when the current chapter is intro / opening / OP.
    fn skip_intro_pill(
        &mut self,
        ctx: &egui::Context,
        cv: Rect,
        hud: f32,
        bot_top: f32,
        up_next_showing: bool,
    ) {
        if self.locked
            || self.mini
            || (self.sheet.is_some() && (self.fullscreen || cv.width() < 860.0))
        {
            return;
        }
        let (dur, pos) = (self.duration(), self.pos());
        let Some(intro_ch) = self
            .info()
            .and_then(|i| media::active_intro_chapter(&i.chapters, pos, dur))
        else {
            return;
        };
        let mut lift = if hud > 0.5 {
            (cv.bottom() - bot_top + 16.0).max(150.0)
        } else {
            24.0
        };
        if up_next_showing {
            lift += 92.0;
        }
        let mut clicked = false;
        egui::Area::new(Id::new("skip-intro-pill"))
            .order(egui::Order::Foreground)
            .pivot(Align2::RIGHT_BOTTOM)
            .fixed_pos(pos2(cv.right() - 20.0, cv.bottom() - lift))
            .show(ctx, |ui| {
                k::cinema_glass_frame()
                    .corner_radius(28.0)
                    .inner_margin(Margin::symmetric(16, 10))
                    .show(ui, |ui| {
                        let resp = ui.add(
                            egui::Button::new(
                                RichText::new("Skip intro")
                                    .size(15.0)
                                    .family(k::semibold())
                                    .color(k::CINEMA_INK),
                            )
                            .fill(Color32::TRANSPARENT)
                            .stroke(egui::Stroke::NONE),
                        );
                        if resp.clicked() {
                            clicked = true;
                        }
                    });
            });
        if clicked {
            self.seek(intro_ch.end);
        }
    }

    /// "Up next": in the last 10 seconds of a file, a card offers the next video.
    /// Returns `true` while visibly rendered so stacked pills can avoid overlap.
    fn up_next_card(&mut self, ctx: &egui::Context, cv: Rect, hud: f32, bot_top: f32) -> bool {
        if self.is_demo()
            || !self.playing
            || self.s.loop_mode == LoopMode::One
            || (self.sheet.is_some() && (self.fullscreen || self.mini || cv.width() < 860.0))
        {
            return false;
        }
        let (dur, pos) = (self.duration(), self.pos());
        let Some(next) = self.neighbour(1) else {
            return false;
        };
        let show = dur > 30.0 && dur - pos < 10.0;
        let t = k::ease_out(ctx.animate_bool_with_time(Id::new("upnext-anim"), show, 0.3));
        if t < 0.01 {
            return false;
        }
        let (src, name) = (self.items[next].key.clone(), self.items[next].name.clone());
        let thumb = self.items[next].thumb.clone();
        let left = (dur - pos).max(0.0).ceil();
        let lift = if hud > 0.5 {
            (cv.bottom() - bot_top + 16.0).max(156.0)
        } else {
            24.0
        };
        let mut go = false;
        egui::Area::new(Id::new("up-next"))
            .order(egui::Order::Foreground)
            .pivot(Align2::RIGHT_BOTTOM)
            .fixed_pos(pos2(
                cv.right() - 20.0 + (1.0 - t) * 40.0,
                cv.bottom() - lift,
            ))
            .show(ctx, |ui| {
                ui.multiply_opacity(t);
                k::cinema_glass_frame()
                    .corner_radius(20.0)
                    .inner_margin(Margin::same(12))
                    .show(ui, |ui| {
                        ui.horizontal(|ui| {
                            let (r, _) = ui.allocate_exact_size(vec2(96.0, 54.0), Sense::hover());
                            k::paint_rounded_thumb(ui, r, 10.0, thumb.as_ref(), 16.0);
                            ui.vertical(|ui| {
                                ui.label(
                                    RichText::new(format!("Up next in {left:.0} s"))
                                        .size(12.0)
                                        .color(k::CINEMA_INK2),
                                );
                                ui.label(
                                    RichText::new(k::ellipsize(&name, 26))
                                        .size(15.0)
                                        .family(k::semibold())
                                        .color(k::CINEMA_INK),
                                );
                                go = k::cinema_chip(ui, "Play now", true).clicked();
                            });
                        });
                    });
            });
        if go {
            self.open_media(src, name);
        }
        true
    }

    fn current_video_resolution(&self) -> Option<(u32, u32, String)> {
        let (w, h) = if self.is_demo() {
            (demo::WIDTH as u32, demo::HEIGHT as u32)
        } else if let Some((mw, mh)) = self
            .mpv
            .as_ref()
            .filter(|_| self.using_mpv())
            .map(|e| e.video_dimensions())
            .filter(|&(w, h)| w > 0 && h > 0)
        {
            (mw, mh)
        } else {
            let info = self.info().filter(|i| i.width > 0 && i.height > 0)?;
            (info.width, info.height)
        };
        let tag = if h >= 2160 || w >= 3840 {
            "4K".to_string()
        } else if h >= 1440 {
            "1440p".to_string()
        } else if h >= 1080 {
            "1080p".to_string()
        } else if h >= 720 {
            "720p".to_string()
        } else if h >= 480 {
            "480p".to_string()
        } else {
            format!("{h}p")
        };
        Some((w, h, tag))
    }

    fn top_bar(&mut self, ui: &mut Ui, width: f32) {
        ui.set_width(width.max(240.0));
        ui.horizontal(|ui| {
            ui.set_height(42.0);
            ui.spacing_mut().item_spacing.x = 8.0;
            if k::cinema_back_button(ui, 36.0, "Back to Library (Esc)").clicked() {
                self.go_home(ui.ctx());
            }
            let right_icons = if self.jam.snap.active && DesktopJamController::is_configured() {
                2.0
            } else {
                1.0
            };
            let res_info = self.current_video_resolution();
            let res_reserve = if res_info.is_some() { 72.0 } else { 0.0 };
            let title_w =
                (ui.available_width() - right_icons * 40.0 - res_reserve - 16.0).max(60.0);
            let title = self
                .current
                .as_ref()
                .map_or(String::new(), |c| c.title.clone());
            ui.allocate_ui_with_layout(
                vec2(title_w, 42.0),
                Layout::left_to_right(Align::Center),
                |ui| {
                    ui.add(
                        egui::Label::new(
                            RichText::new(title)
                                .size(crate::gx_tokens::typography::HEADLINE.size)
                                .family(k::semibold())
                                .color(k::CINEMA_INK),
                        )
                        .truncate(),
                    );
                    if let Some((rw, rh, ref tag)) = res_info {
                        if k::cinema_chip(ui, tag, self.show_resolution_picker)
                            .on_hover_text(format!("{rw} × {rh} · Screen & Resolution"))
                            .clicked()
                        {
                            self.show_speed_picker = false;
                            self.show_resolution_picker = !self.show_resolution_picker;
                        }
                    }
                },
            );

            let capsule_slot = ui.painter().add(egui::Shape::Noop);
            let mut capsule_rect: Option<Rect> = None;
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                ui.spacing_mut().item_spacing.x = 4.0;
                let more_r = k::cinema_icon_button(
                    ui,
                    Icon::Settings,
                    34.0,
                    self.sheet.is_some(),
                    "More options & Inspector (...)",
                );
                capsule_rect = Some(more_r.rect);
                if more_r.clicked() {
                    self.show_speed_picker = false;
                    self.show_resolution_picker = false;
                    self.toggle_sheet(Sheet::Play);
                }
                if self.jam.snap.active && DesktopJamController::is_configured() {
                    let jam_resp = k::cinema_icon_button(
                        ui,
                        Icon::Groups,
                        34.0,
                        self.show_player_jam_popup || self.sheet == Some(Sheet::Jam),
                        "Watch Together room",
                    );
                    capsule_rect = capsule_rect.map(|r| r.union(jam_resp.rect));
                    if jam_resp.clicked() {
                        self.show_speed_picker = false;
                        self.show_resolution_picker = false;
                        self.sheet = None;
                        self.show_player_jam_popup = !self.show_player_jam_popup;
                    }
                }
            });
            if let Some(cr) = capsule_rect {
                let pill = cr.expand2(vec2(5.0, 4.0));
                let r = pill.height() * 0.5;
                ui.painter().set(
                    capsule_slot,
                    egui::Shape::rect_filled(pill, r, k::cinema_glass_color()),
                );
            }
        });
    }

    fn bottom_bar(&mut self, ui: &mut Ui, width: f32) {
        let w = width.max(240.0);
        ui.set_width(w);
        ui.vertical_centered(|ui| {
            // Inline Playback Speed Picker Pill
            if self.show_speed_picker {
                let compact_speed = w < 480.0;
                let presets: &[f64] = if compact_speed {
                    &[0.5, 1.0, 1.5, 2.0]
                } else {
                    &[0.5, 0.75, 1.0, 1.25, 1.5, 2.0, 3.0]
                };
                k::cinema_glass_frame()
                    .corner_radius(22.0)
                    .inner_margin(Margin::symmetric(10, 6))
                    .show(ui, |ui| {
                        ui.horizontal_wrapped(|ui| {
                            ui.spacing_mut().item_spacing = vec2(4.0, 4.0);
                            if k::cinema_chip(ui, "−", false)
                                .on_hover_text("Slower (-0.05×)")
                                .clicked()
                            {
                                self.set_speed(
                                    (self.speed - m::SPEED_STEP).max(m::SPEED_MIN),
                                    true,
                                );
                            }
                            for &spd in presets {
                                let selected = (self.speed - spd).abs() < 0.02;
                                let lbl = if (spd - 1.0).abs() < 0.01 {
                                    "1×".into()
                                } else if (spd - 2.0).abs() < 0.01 {
                                    "2×".into()
                                } else if (spd - 3.0).abs() < 0.01 {
                                    "3×".into()
                                } else {
                                    format!("{spd}×")
                                };
                                if k::cinema_chip(ui, &lbl, selected).clicked() {
                                    self.set_speed(spd, true);
                                    self.show_speed_picker = false;
                                }
                            }
                            if k::cinema_chip(ui, "+", false)
                                .on_hover_text("Faster (+0.05×)")
                                .clicked()
                            {
                                self.set_speed(
                                    (self.speed + m::SPEED_STEP).min(m::SPEED_MAX),
                                    true,
                                );
                            }
                        });
                    });
                ui.add_space(8.0);
            } else if self.show_resolution_picker {
                let res_info = self.current_video_resolution();
                let video_tracks = self
                    .mpv
                    .as_ref()
                    .filter(|_| self.using_mpv() && !self.is_demo())
                    .map(|e| e.video_tracks())
                    .unwrap_or_default();
                k::cinema_glass_frame()
                    .corner_radius(22.0)
                    .inner_margin(Margin::symmetric(12, 8))
                    .show(ui, |ui| {
                        ui.vertical(|ui| {
                            ui.spacing_mut().item_spacing.y = 6.0;
                            ui.horizontal_wrapped(|ui| {
                                ui.spacing_mut().item_spacing = vec2(4.0, 4.0);
                                let header = match &res_info {
                                    Some((rw, rh, tag)) => format!("Screen · {rw}×{rh} ({tag})"),
                                    None => "Screen Fit".to_string(),
                                };
                                ui.label(
                                    RichText::new(header)
                                        .size(11.5)
                                        .family(k::semibold())
                                        .color(k::CINEMA_INK2),
                                );
                                for &a in &Aspect::ALL {
                                    if k::cinema_chip(ui, a.label(), self.aspect == a).clicked() {
                                        self.aspect = a;
                                        self.pan = Vec2::ZERO;
                                        self.show_osd(
                                            Icon::Aspect,
                                            "Screen",
                                            a.label().to_string(),
                                            None,
                                        );
                                    }
                                }
                                if (self.zoom - 1.0).abs() > 0.02
                                    && k::cinema_chip(
                                        ui,
                                        &format!("Reset {:.0}%", self.zoom * 100.0),
                                        false,
                                    )
                                    .clicked()
                                {
                                    self.zoom = 1.0;
                                    self.pan = Vec2::ZERO;
                                }
                            });
                            if video_tracks.len() > 1 {
                                let mut picked_vid: Option<Option<i64>> = None;
                                ui.horizontal_wrapped(|ui| {
                                    ui.spacing_mut().item_spacing = vec2(4.0, 4.0);
                                    ui.label(
                                        RichText::new("Quality")
                                            .size(11.5)
                                            .family(k::semibold())
                                            .color(k::CINEMA_INK2),
                                    );
                                    for tr in &video_tracks {
                                        if k::cinema_chip(ui, &tr.title, tr.selected).clicked() {
                                            picked_vid = Some(Some(tr.id));
                                        }
                                    }
                                    if k::cinema_chip(ui, "Auto", false).clicked() {
                                        picked_vid = Some(None);
                                    }
                                });
                                if let Some(tid) = picked_vid {
                                    if let Some(mpv) = &mut self.mpv {
                                        let _ = mpv.select_video_track(tid);
                                    }
                                    self.show_resolution_picker = false;
                                }
                            }
                        });
                    });
                ui.add_space(8.0);
            } else if self.ab.0.is_some() {
                // Contextual A-B Repeat Pill
                let ab_text = match self.ab {
                    (Some(a), Some(b)) => format!("A {} — B {}  ×", k::fmt_time(a), k::fmt_time(b)),
                    (Some(a), None) => format!("A {} · Click to set B", k::fmt_time(a)),
                    _ => String::new(),
                };
                if k::cinema_chip(ui, &ab_text, true)
                    .on_hover_text("A-B repeat (A)")
                    .clicked()
                {
                    self.mark_ab();
                }
                ui.add_space(8.0);
            }

            // Cardless Cinema Bottom Bar: full-width extended dock over the bottom gradient scrim
            let dur = self.duration();
            let pos = self.scrub.unwrap_or_else(|| self.pos());
            ui.horizontal(|ui| {
                ui.set_height(26.0);
                ui.allocate_ui_with_layout(
                    vec2(56.0, 26.0),
                    Layout::left_to_right(Align::Center),
                    |ui| {
                        ui.label(
                            RichText::new(k::fmt_time(pos))
                                .size(12.0)
                                .monospace()
                                .color(k::CINEMA_INK),
                        );
                    },
                );
                let sw = (ui.available_width() - 64.0).max(40.0);
                self.scrubber(ui, sw, dur);
                let right = if self.s.show_remaining_time {
                    format!("-{}", k::fmt_time((dur - pos).max(0.0)))
                } else {
                    k::fmt_time(dur)
                };
                ui.allocate_ui_with_layout(
                    vec2(56.0, 26.0),
                    Layout::right_to_left(Align::Center),
                    |ui| {
                        let label = egui::Label::new(
                            RichText::new(right)
                                .size(12.0)
                                .monospace()
                                .color(k::CINEMA_INK2),
                        )
                        .sense(Sense::click());
                        if ui
                            .add(label)
                            .on_hover_text("Toggle remaining time")
                            .clicked()
                        {
                            self.s.show_remaining_time = !self.s.show_remaining_time;
                            self.s.save();
                        }
                    },
                );
            });

            ui.add_space(8.0);
            let compact = w < 760.0;
            let play_sz = if compact {
                crate::gx_tokens::size::PLAYER_PLAY_PAUSE_BUTTON.min(52.0)
            } else {
                crate::gx_tokens::size::PLAYER_PLAY_PAUSE_BUTTON.min(58.0)
            };
            let btn_sz = if compact { 34.0 } else { 38.0 };
            let prev_idx = self.neighbour(-1);
            let next_idx = self.neighbour(1);
            let has_prev = prev_idx.is_some();
            let has_next = next_idx.is_some();
            let prev_tip = prev_idx
                .map(|i| format!("Previous: {} (P)", self.items[i].name))
                .unwrap_or_else(|| "No previous video".into());
            let next_tip = next_idx
                .map(|i| format!("Next: {} (N)", self.items[i].name))
                .unwrap_or_else(|| "No next video".into());
            let has_subs = !self.subs.is_empty()
                || self
                    .mpv
                    .as_ref()
                    .is_some_and(|e| !e.sub_tracks().is_empty());
            let speed_lbl = if (self.speed - 1.0).abs() < 0.01 {
                "1×".to_string()
            } else if (self.speed * 10.0 - (self.speed * 10.0).round()).abs() < 0.01 {
                format!("{:.1}×", self.speed)
            } else {
                format!("{:.2}×", self.speed)
            };
            let aspect_lbl = self.aspect.label();

            if compact {
                // Row 2: Centered transport + Next/Prev video changer
                ui.horizontal(|ui| {
                    ui.spacing_mut().item_spacing.x = crate::gx_tokens::spacing::S8;
                    let pad_x = ((w - (btn_sz * 4.0 + play_sz + 32.0)) * 0.5).max(0.0);
                    if pad_x > 0.0 {
                        ui.add_space(pad_x);
                    }
                    ui.scope(|ui| {
                        if !has_prev {
                            ui.multiply_opacity(0.32);
                        }
                        if k::cinema_icon_button(ui, Icon::Prev, btn_sz, false, &prev_tip).clicked()
                            && has_prev
                        {
                            self.play_neighbour(-1);
                        }
                    });
                    if k::cinema_icon_button(ui, Icon::Rewind, btn_sz, false, "Back 10 s (J)")
                        .clicked()
                    {
                        self.seek_by(-10.0);
                    }
                    if self.ended {
                        let (rp_rect, rp_resp) =
                            ui.allocate_exact_size(vec2(play_sz, play_sz), Sense::click());
                        let scale = if rp_resp.is_pointer_button_down_on() {
                            0.91
                        } else {
                            1.0
                        };
                        ui.painter().circle_filled(
                            rp_rect.center(),
                            (play_sz * 0.5) * scale,
                            k::CINEMA_INK,
                        );
                        k::paint_icon(
                            ui.painter(),
                            Icon::Replay,
                            Rect::from_center_size(rp_rect.center(), vec2(22.0, 22.0)),
                            Color32::BLACK,
                        );
                        k::paint_focus_ring(ui, &rp_resp, play_sz * 0.5);
                        if rp_resp.on_hover_text("Replay (Space)").clicked() {
                            if self.jam.snap.active {
                                if self.jam.snap.can_control_playback {
                                    if self.jam.snap.is_host {
                                        self.seek_direct(0.0);
                                    }
                                    self.jam.send(JamCmd::ReqSeek(0));
                                    self.jam.send(JamCmd::ReqPlay(0));
                                } else {
                                    self.toast("Host-only playback control".into());
                                }
                            } else {
                                self.playing = true;
                                self.seek(0.0);
                            }
                        }
                    } else if k::cinema_play_button(
                        ui,
                        self.playing,
                        play_sz,
                        "Play / pause (Space)",
                    )
                    .clicked()
                    {
                        self.toggle_play();
                    }
                    if k::cinema_icon_button(ui, Icon::Forward, btn_sz, false, "Forward 10 s (L)")
                        .clicked()
                    {
                        self.seek_by(10.0);
                    }
                    ui.scope(|ui| {
                        if !has_next {
                            ui.multiply_opacity(0.32);
                        }
                        if k::cinema_icon_button(ui, Icon::Next, btn_sz, false, &next_tip).clicked()
                            && has_next
                        {
                            self.play_neighbour(1);
                        }
                    });
                });
                ui.add_space(6.0);
                // Row 3: Quick utility controls
                ui.horizontal(|ui| {
                    ui.spacing_mut().item_spacing.x = crate::gx_tokens::spacing::S8;
                    if k::cinema_icon_button(
                        ui,
                        Icon::Lock,
                        btn_sz,
                        false,
                        "Lock controls (Ctrl+L)",
                    )
                    .clicked()
                    {
                        self.locked = true;
                        self.show_speed_picker = false;
                        self.show_resolution_picker = false;
                        self.sheet = None;
                        self.toast("Controls locked — click the lock or press Ctrl+L".into());
                    }
                    if k::cinema_chip(
                        ui,
                        &speed_lbl,
                        self.show_speed_picker || (self.speed - 1.0).abs() > 0.01,
                    )
                    .on_hover_text("Playback speed ([ / ])")
                    .clicked()
                    {
                        self.show_resolution_picker = false;
                        self.show_speed_picker = !self.show_speed_picker;
                    }
                    if k::cinema_icon_button(
                        ui,
                        Icon::Subs,
                        btn_sz,
                        has_subs && self.subs_visible,
                        if has_subs {
                            "Toggle subtitles (C)"
                        } else {
                            "Subtitles"
                        },
                    )
                    .clicked()
                    {
                        if has_subs {
                            self.subs_visible = !self.subs_visible;
                            self.apply_live_subtitle_config();
                            self.toast(
                                if self.subs_visible {
                                    "Subtitles on"
                                } else {
                                    "Subtitles off"
                                }
                                .into(),
                            );
                        } else {
                            self.toggle_sheet(Sheet::Subtitles);
                        }
                    }
                    if k::cinema_chip(
                        ui,
                        aspect_lbl,
                        self.show_resolution_picker || self.aspect != Aspect::Fit,
                    )
                    .on_hover_text("Screen & Resolution (V)")
                    .clicked()
                    {
                        self.show_speed_picker = false;
                        self.show_resolution_picker = !self.show_resolution_picker;
                    }
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        if k::cinema_icon_button(
                            ui,
                            Icon::Fullscreen,
                            btn_sz,
                            self.fullscreen,
                            "Full screen (F)",
                        )
                        .clicked()
                        {
                            self.toggle_fullscreen(ui.ctx());
                        }
                    });
                });
            } else {
                let extended = w >= 980.0;
                let wide_readout = w >= 1120.0;
                let row_h = play_sz;
                let (row_rect, _) = ui.allocate_exact_size(vec2(w, row_h), Sense::hover());
                let center_w = 278.0;
                let center_rect = Rect::from_center_size(row_rect.center(), vec2(center_w, row_h));
                let side_max_w = ((w - center_w) * 0.5 - 14.0).max(150.0);
                let cluster_gap = if wide_readout {
                    crate::gx_tokens::spacing::S8
                } else {
                    6.0
                };

                // Left cluster: Lock · Volume/Mute · [Inline Volume Slider] · Speed · Subtitles · [Audio & EQ]
                let left_rect = Rect::from_min_size(row_rect.min, vec2(side_max_w, row_h));
                ui.scope_builder(egui::UiBuilder::new().max_rect(left_rect), |ui| {
                    ui.horizontal_centered(|ui| {
                        ui.spacing_mut().item_spacing.x = cluster_gap;
                        if k::cinema_icon_button(
                            ui,
                            Icon::Lock,
                            btn_sz,
                            false,
                            "Lock controls (Ctrl+L)",
                        )
                        .clicked()
                        {
                            self.locked = true;
                            self.show_speed_picker = false;
                            self.show_resolution_picker = false;
                            self.sheet = None;
                            self.toast("Controls locked — click the lock or press Ctrl+L".into());
                        }
                        if k::cinema_icon_button(
                            ui,
                            if self.muted { Icon::Mute } else { Icon::Volume },
                            btn_sz,
                            self.muted,
                            if self.muted { "Unmute (M)" } else { "Mute (M)" },
                        )
                        .clicked()
                        {
                            self.toggle_mute();
                        }
                        if extended {
                            let slider_w = if wide_readout { 88.0 } else { 76.0 };
                            self.inline_volume_slider(ui, slider_w, wide_readout);
                        }
                        if k::cinema_chip(
                            ui,
                            &speed_lbl,
                            self.show_speed_picker || (self.speed - 1.0).abs() > 0.01,
                        )
                        .on_hover_text("Playback speed ([ / ])")
                        .clicked()
                        {
                            self.show_resolution_picker = false;
                            self.show_speed_picker = !self.show_speed_picker;
                        }
                        if k::cinema_icon_button(
                            ui,
                            Icon::Subs,
                            btn_sz,
                            has_subs && self.subs_visible,
                            if has_subs {
                                "Toggle subtitles (C)"
                            } else {
                                "Subtitles"
                            },
                        )
                        .clicked()
                        {
                            if has_subs {
                                self.subs_visible = !self.subs_visible;
                                self.apply_live_subtitle_config();
                                self.toast(
                                    if self.subs_visible {
                                        "Subtitles on"
                                    } else {
                                        "Subtitles off"
                                    }
                                    .into(),
                                );
                            } else {
                                self.toggle_sheet(Sheet::Subtitles);
                            }
                        }
                        if extended
                            && k::cinema_icon_button(
                                ui,
                                Icon::Eq,
                                btn_sz,
                                self.sheet == Some(Sheet::Audio),
                                "Audio tracks & Equalizer (E)",
                            )
                            .clicked()
                        {
                            self.show_speed_picker = false;
                            self.show_resolution_picker = false;
                            self.toggle_sheet(Sheet::Audio);
                        }
                    });
                });

                // Center transport cluster: Prev · -10 s · Play/Pause · +10 s · Next
                ui.scope_builder(egui::UiBuilder::new().max_rect(center_rect), |ui| {
                    ui.horizontal_centered(|ui| {
                        ui.spacing_mut().item_spacing.x = crate::gx_tokens::spacing::S12;
                        let skip_sz = 38.0;
                        ui.scope(|ui| {
                            if !has_prev {
                                ui.multiply_opacity(0.32);
                            }
                            if k::cinema_icon_button(ui, Icon::Prev, skip_sz, false, &prev_tip)
                                .clicked()
                                && has_prev
                            {
                                self.play_neighbour(-1);
                            }
                        });
                        if k::cinema_icon_button(ui, Icon::Rewind, skip_sz, false, "Back 10 s (J)")
                            .clicked()
                        {
                            self.seek_by(-10.0);
                        }
                        if self.ended {
                            let (rp_rect, rp_resp) =
                                ui.allocate_exact_size(vec2(play_sz, play_sz), Sense::click());
                            let scale = if rp_resp.is_pointer_button_down_on() {
                                0.91
                            } else {
                                1.0
                            };
                            ui.painter().circle_filled(
                                rp_rect.center(),
                                (play_sz * 0.5) * scale,
                                k::CINEMA_INK,
                            );
                            k::paint_icon(
                                ui.painter(),
                                Icon::Replay,
                                Rect::from_center_size(rp_rect.center(), vec2(22.0, 22.0)),
                                Color32::BLACK,
                            );
                            k::paint_focus_ring(ui, &rp_resp, play_sz * 0.5);
                            if rp_resp.on_hover_text("Replay (Space)").clicked() {
                                if self.jam.snap.active {
                                    if self.jam.snap.can_control_playback {
                                        if self.jam.snap.is_host {
                                            self.seek_direct(0.0);
                                        }
                                        self.jam.send(JamCmd::ReqSeek(0));
                                        self.jam.send(JamCmd::ReqPlay(0));
                                    } else {
                                        self.toast("Host-only playback control".into());
                                    }
                                } else {
                                    self.playing = true;
                                    self.seek(0.0);
                                }
                            }
                        } else if k::cinema_play_button(
                            ui,
                            self.playing,
                            play_sz,
                            "Play / pause (Space)",
                        )
                        .clicked()
                        {
                            self.toggle_play();
                        }
                        if k::cinema_icon_button(
                            ui,
                            Icon::Forward,
                            skip_sz,
                            false,
                            "Forward 10 s (L)",
                        )
                        .clicked()
                        {
                            self.seek_by(10.0);
                        }
                        ui.scope(|ui| {
                            if !has_next {
                                ui.multiply_opacity(0.32);
                            }
                            if k::cinema_icon_button(ui, Icon::Next, skip_sz, false, &next_tip)
                                .clicked()
                                && has_next
                            {
                                self.play_neighbour(1);
                            }
                        });
                    });
                });

                // Right cluster: [A-B Repeat · Bookmark · Snapshot · Display/More] · Screen & Resolution · [Mini-Player] · Fullscreen
                let right_rect = Rect::from_min_max(
                    pos2(row_rect.right() - side_max_w, row_rect.top()),
                    row_rect.max,
                );
                let cur_pos = self.pos();
                let near_bookmark = self.current.as_ref().is_some_and(|c| {
                    self.s
                        .bookmarks
                        .get(&c.source)
                        .is_some_and(|list| list.iter().any(|b| (b.pos - cur_pos).abs() < 3.0))
                });
                ui.scope_builder(egui::UiBuilder::new().max_rect(right_rect), |ui| {
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        ui.spacing_mut().item_spacing.x = cluster_gap;
                        if k::cinema_icon_button(
                            ui,
                            Icon::Fullscreen,
                            btn_sz,
                            self.fullscreen,
                            "Full screen (F)",
                        )
                        .clicked()
                        {
                            self.toggle_fullscreen(ui.ctx());
                        }
                        if extended
                            && k::cinema_icon_button(
                                ui,
                                Icon::Mini,
                                btn_sz,
                                self.mini,
                                "Mini player (Ctrl+M)",
                            )
                            .clicked()
                        {
                            self.toggle_mini(ui.ctx());
                        }
                        if k::cinema_chip(
                            ui,
                            aspect_lbl,
                            self.show_resolution_picker || self.aspect != Aspect::Fit,
                        )
                        .on_hover_text("Screen & Resolution (V)")
                        .clicked()
                        {
                            self.show_speed_picker = false;
                            self.show_resolution_picker = !self.show_resolution_picker;
                        }
                        if extended {
                            if k::cinema_icon_button(
                                ui,
                                Icon::Camera,
                                btn_sz,
                                false,
                                "Save frame snapshot (S)",
                            )
                            .clicked()
                            {
                                self.snapshot(ui.ctx());
                            }
                            if k::cinema_icon_button(
                                ui,
                                Icon::Bookmark,
                                btn_sz,
                                near_bookmark,
                                "Add scene bookmark",
                            )
                            .clicked()
                            {
                                self.add_bookmark();
                            }
                            if k::cinema_icon_button(
                                ui,
                                Icon::Repeat,
                                btn_sz,
                                self.ab.0.is_some(),
                                "A-B repeat (A)",
                            )
                            .clicked()
                            {
                                self.mark_ab();
                            }
                            if k::cinema_icon_button(
                                ui,
                                Icon::Tune,
                                btn_sz,
                                self.sheet == Some(Sheet::More),
                                "Video & display controls (I)",
                            )
                            .clicked()
                            {
                                self.show_speed_picker = false;
                                self.show_resolution_picker = false;
                                self.toggle_sheet(Sheet::More);
                            }
                        }
                    });
                });
            }
        });
    }

    fn inline_volume_slider(&mut self, ui: &mut Ui, slider_w: f32, show_readout: bool) {
        let vol = if self.muted { 0.0 } else { self.s.volume_pct };
        let frac = (vol / m::VOLUME_MAX_PERCENT).clamp(0.0, 1.0);
        let boosted = !self.muted && self.s.volume_pct > 100.5;
        let tip = if self.muted {
            "Volume: Muted (drag to set)".to_string()
        } else if boosted {
            format!("Volume: {:.0}% (Boost)", self.s.volume_pct)
        } else {
            format!("Volume: {:.0}%", self.s.volume_pct)
        };

        let pill_w = slider_w + if show_readout { 46.0 } else { 14.0 };
        let (pill_rect, resp) = ui.allocate_exact_size(vec2(pill_w, 30.0), Sense::click_and_drag());
        let hover = k::spring_bool(
            ui.ctx(),
            resp.id.with("vhov"),
            resp.hovered() || resp.dragged(),
            0.14,
            1.0,
            false,
        );
        let fill = k::mix(
            Color32::from_rgba_unmultiplied(14, 14, 17, 168),
            Color32::from_rgba_unmultiplied(26, 26, 30, 216),
            hover,
        );
        ui.painter()
            .rect_filled(pill_rect, pill_rect.height() * 0.5, fill);

        let track_left = pill_rect.left() + 10.0;
        let track_right = if show_readout {
            pill_rect.right() - 42.0
        } else {
            pill_rect.right() - 10.0
        };
        let track_w = (track_right - track_left).max(24.0);
        let track_h = 4.0 + 1.5 * hover;
        let track = Rect::from_min_size(
            pos2(track_left, pill_rect.center().y - track_h * 0.5),
            vec2(track_w, track_h),
        );
        ui.painter()
            .rect_filled(track, track_h * 0.5, Color32::from_white_alpha(48));

        // 100% unity mark (midpoint of 0..=200%)
        let unity_x = track.left() + track.width() * (100.0 / m::VOLUME_MAX_PERCENT);
        ui.painter().line_segment(
            [
                pos2(unity_x, track.top() - 2.0),
                pos2(unity_x, track.bottom() + 2.0),
            ],
            Stroke::new(1.0, Color32::from_white_alpha(96)),
        );

        let active_col = if boosted {
            Color32::from_rgb(253, 223, 172)
        } else {
            k::CINEMA_INK
        };
        if frac > 0.005 {
            let filled = Rect::from_min_max(
                track.min,
                pos2(track.left() + track.width() * frac, track.max.y),
            );
            ui.painter().rect_filled(filled, track_h * 0.5, active_col);
        }
        let knob_x = track.left() + track.width() * frac;
        ui.painter().circle_filled(
            pos2(knob_x, track.center().y),
            5.0 + 1.5 * hover,
            active_col,
        );

        if show_readout {
            let lbl = if self.muted {
                "Mute".to_string()
            } else {
                format!("{:.0}%", self.s.volume_pct)
            };
            ui.painter().text(
                pos2(pill_rect.right() - 22.0, pill_rect.center().y),
                Align2::CENTER_CENTER,
                lbl,
                FontId::new(11.0, k::semibold()),
                if boosted { active_col } else { k::CINEMA_INK2 },
            );
        }

        if (resp.clicked() || resp.dragged()) && !self.locked {
            if let Some(p) = resp.interact_pointer_pos() {
                let raw = ((p.x - track.left()) / track.width()).clamp(0.0, 1.0);
                let mut pct = (raw * m::VOLUME_MAX_PERCENT).round();
                // Gentle snap near 100% unity so exact 100% is easy to hit.
                if (pct - 100.0).abs() <= 4.0 {
                    pct = 100.0;
                }
                self.set_volume(pct);
                self.wake();
            }
        }
        resp.on_hover_text(tip);
    }

    fn scrubber(&mut self, ui: &mut Ui, width: f32, dur: f64) {
        let (rect, resp) =
            ui.allocate_exact_size(vec2(width.max(40.0), 26.0), Sense::click_and_drag());
        self.shoot_scrubber_rect = Some(rect);
        let p = ui.painter().clone();
        let active = resp.hovered() || resp.dragged() || self.shoot_hover_t.is_some();
        // The track swells and the knob grows smoothly while the pointer is on it.
        let grow = ui
            .ctx()
            .animate_bool_with_time(resp.id.with("grow"), active, 0.16);
        let th = 4.0 + 4.0 * grow;
        let track = Rect::from_center_size(rect.center(), vec2(rect.width(), th));
        p.rect_filled(track, th / 2.0, Color32::from_white_alpha(46));
        let x_of = |t: f64| {
            track.left()
                + track.width()
                    * if dur > 0.0 {
                        (t / dur).clamp(0.0, 1.0) as f32
                    } else {
                        0.0
                    }
        };
        let t_at = |x: f32| ((x - track.left()) / track.width()).clamp(0.0, 1.0) as f64 * dur;
        let shown = self.scrub.unwrap_or_else(|| self.pos());
        let synthetic_hp = self
            .shoot_hover_t
            .map(|ht| pos2(x_of(ht), track.center().y));
        let effective_hp = resp.hover_pos().or(synthetic_hp);
        if let Some(hp) = effective_hp {
            // Hover "ghost" fill up to the pointer.
            let r = Rect::from_min_max(
                track.min,
                pos2(hp.x.clamp(track.left(), track.right()), track.max.y),
            );
            p.rect_filled(r, th / 2.0, Color32::from_white_alpha(40));
        }
        let active_bar = Rect::from_min_max(track.min, pos2(x_of(shown), track.max.y));
        if active_bar.width() > 0.5 {
            p.rect_filled(active_bar, th / 2.0, k::accent());
        }
        if let Some(a) = self.ab.0 {
            let bx = self.ab.1.map_or(x_of(a) + 2.0, x_of);
            let r = Rect::from_min_max(
                pos2(x_of(a), track.top() - 3.0),
                pos2(bx, track.bottom() + 3.0),
            );
            p.rect_filled(r, 3.0, Color32::from_white_alpha(200));
        }
        if let Some(info) = self.info() {
            for ch in &info.chapters {
                if ch.start > 0.0 && dur > 0.0 {
                    p.circle_filled(
                        pos2(x_of(ch.start), track.center().y),
                        2.5,
                        Color32::from_white_alpha(180),
                    );
                }
            }
        }
        if let Some(cur) = &self.current {
            if let Some(bms) = self.s.bookmarks.get(&cur.source) {
                for bm in bms {
                    p.circle_filled(
                        pos2(x_of(bm.pos), track.center().y),
                        3.6,
                        Color32::from_white_alpha(230),
                    );
                }
            }
        }
        for pin in &self.jam.snap.pinned_reactions {
            p.circle_filled(
                pos2(x_of(pin.position_ms as f64 / 1000.0), track.center().y),
                3.6,
                k::sys_blue(),
            );
        }
        let knob = pos2(x_of(shown), track.center().y);
        p.circle_filled(
            knob,
            10.5 + 8.0 * grow,
            k::accent().gamma_multiply(0.24 + 0.24 * grow),
        );
        p.circle_filled(knob, 6.0 + 3.5 * grow, Color32::WHITE);
        if let Some(hp) = effective_hp {
            let t_prev = self.shoot_hover_t.unwrap_or_else(|| t_at(hp.x));
            self.paint_seek_preview(&p, rect, hp.x, t_prev);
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
                let replayed = self
                    .jam
                    .snap
                    .pinned_reactions
                    .iter()
                    .filter_map(|pin| {
                        let px = x_of(pin.position_ms as f64 / 1000.0);
                        let dist = (px - pp.x).abs();
                        if dist <= 12.0 {
                            Some((pin.id, dist))
                        } else {
                            None
                        }
                    })
                    .min_by(|a, b| a.1.total_cmp(&b.1))
                    .map(|(id, _)| id);
                if let Some(pin_id) = replayed {
                    self.jam
                        .send(crate::jam::JamCmd::ReplayPinnedReaction(pin_id));
                } else {
                    self.seek(t_at(pp.x));
                }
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
        let cx = x.clamp(
            screen.left() + size.x / 2.0 + 8.0,
            screen.right() - size.x / 2.0 - 8.0,
        );
        let label_rect = Rect::from_center_size(pos2(cx, bar.top() - 18.0), vec2(70.0, 24.0));
        let mut drew_thumb = false;
        if self.s.seek_preview {
            let frame =
                Rect::from_center_size(pos2(cx, label_rect.top() - 6.0 - size.y / 2.0), size);
            if self.is_demo() {
                p.rect_filled(frame.expand(3.0), 14.0, Color32::from_black_alpha(178));
                demo::paint(&p.with_clip_rect(frame), frame, t);
                drew_thumb = true;
            } else if !self.preview_source.starts_with("http://127.0.0.1:") {
                if let Some(tx) = &self.preview_tx {
                    let bucket = (t / 2.0).floor().max(0.0) as u64;
                    if self.preview_asked != Some(bucket) && !self.previews.contains_key(&bucket) {
                        let _ = tx.send((self.preview_source.clone(), bucket));
                        self.preview_asked = Some(bucket);
                    }
                    let near = (0..6u64).find_map(|d| {
                        self.previews
                            .get(&bucket.saturating_sub(d))
                            .or(self.previews.get(&(bucket + d)))
                    });
                    if let Some(tex) = near {
                        let ts = tex.size_vec2();
                        let fit = Rect::from_center_size(
                            frame.center(),
                            ts * (size.x / ts.x).min(size.y / ts.y),
                        );
                        p.rect_filled(fit.expand(3.0), 14.0, Color32::from_black_alpha(178));
                        p.image(
                            tex.id(),
                            fit,
                            Rect::from_min_max(pos2(0.0, 0.0), pos2(1.0, 1.0)),
                            Color32::WHITE,
                        );
                        drew_thumb = true;
                    }
                }
            }
        }
        let g = p.layout_no_wrap(
            k::fmt_time(t),
            FontId::new(13.5, k::semibold()),
            Color32::WHITE,
        );
        let r = Rect::from_center_size(label_rect.center(), g.size() + vec2(18.0, 8.0));
        p.rect_filled(
            r,
            r.height() / 2.0,
            Color32::from_black_alpha(if drew_thumb { 226 } else { 208 }),
        );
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
                let bytes: Vec<u8> = img
                    .pixels
                    .iter()
                    .flat_map(|c| c.to_srgba_unmultiplied())
                    .collect();
                let _ = media::save_png(&path, img.size[0], img.size[1], &bytes);
                ctx.send_viewport_cmd(ViewportCommand::Close);
            } else if self.snapshot_pending {
                self.snapshot_pending = false;
                let part = img.region(&self.canvas, Some(ctx.pixels_per_point()));
                let bytes: Vec<u8> = part
                    .pixels
                    .iter()
                    .flat_map(|c| c.to_srgba_unmultiplied())
                    .collect();
                let stamp = SystemTime::now()
                    .duration_since(SystemTime::UNIX_EPOCH)
                    .map_or(0, |d| d.as_secs());
                let path = media::snapshot_dir().join(format!("GXPlayer_{stamp}.png"));
                match media::save_png(&path, part.size[0], part.size[1], &bytes) {
                    Ok(()) => {
                        if self.showcase {
                            self.toast("Snapshot saved".into());
                        } else {
                            self.toast(format!("Snapshot saved to {}", path.display()));
                        }
                    }
                    Err(e) => self.toast(format!("Couldn't save the snapshot: {e}")),
                }
            }
        }
        if self.shot_path.is_some() {
            self.frame_count += 1;
            self.hud_visible = true;
            self.last_activity = Instant::now();
            let ready =
                (self.frame_count >= 120 && self.scan_rx.is_none()) || self.frame_count >= 420;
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

struct SideMeterSpec {
    id: &'static str,
    vis_id: &'static str,
    spring_id: &'static str,
    active: bool,
    dragging: bool,
    cleared: bool,
    cv: Rect,
    hud: f32,
    reduce: bool,
    is_right: bool,
    right_inset: f32,
    icon: Icon,
    icon_phase: f32,
    value_text: String,
    fraction: f32,
    threshold_mark: Option<f32>,
    boost_color: Option<Color32>,
    dimmed: bool,
}

/// Renders a vertical frosted-glass edge capsule for sound or brightness adjustments.
fn paint_side_meter_hud(ctx: &egui::Context, spec: SideMeterSpec) {
    if spec.cleared {
        ctx.data_mut(|d| d.insert_temp(Id::new(spec.vis_id), (0.0_f32, 0.0_f32)));
        return;
    }
    if spec.active {
        let prev = ctx
            .data(|d| d.get_temp::<(f32, f32)>(Id::new(spec.vis_id)))
            .map_or(0.0, |(p, _)| p);
        if prev < 0.25 {
            ctx.data_mut(|d| d.insert_temp(Id::new(spec.vis_id), (0.25_f32, 2.0_f32)));
        }
    }
    let vis_resp = if spec.active { 0.10 } else { 0.22 };
    let vis = k::spring_bool(
        ctx,
        Id::new(spec.vis_id),
        spec.active,
        vis_resp,
        1.0,
        spec.reduce,
    )
    .clamp(0.0, 1.0);
    if !spec.active && vis < 0.01 {
        return;
    }
    let safe_top = spec.cv.top() + if spec.hud > 0.1 { 62.0 } else { 20.0 };
    let safe_bot = spec.cv.bottom() - if spec.hud > 0.1 { 126.0 } else { 20.0 };
    let pill_h = (safe_bot - safe_top).clamp(112.0, 212.0);
    let center_y = (safe_top + safe_bot) * 0.5;
    let slide = if spec.reduce { 0.0 } else { (1.0 - vis) * 16.0 };
    let (pivot, anchor_x) = if spec.is_right {
        (
            Align2::RIGHT_CENTER,
            spec.cv.right() - spec.right_inset + slide,
        )
    } else {
        (Align2::LEFT_CENTER, spec.cv.left() + 18.0 - slide)
    };
    egui::Area::new(Id::new(spec.id))
        .order(egui::Order::Tooltip)
        .interactable(false)
        .pivot(pivot)
        .fixed_pos(pos2(anchor_x, center_y))
        .show(ctx, |ui| {
            ui.multiply_opacity(vis);
            egui::Frame::new()
                .fill(Color32::from_rgba_unmultiplied(14, 14, 18, 208))
                .stroke(Stroke::NONE)
                .corner_radius(21.0)
                .inner_margin(Margin::ZERO)
                .show(ui, |ui| {
                    let (rect, _) = ui.allocate_exact_size(vec2(42.0, pill_h), Sense::hover());
                    let p = ui.painter();
                    let label_col = if spec.dimmed {
                        k::CINEMA_INK2
                    } else {
                        spec.boost_color.unwrap_or(k::CINEMA_INK)
                    };
                    p.text(
                        pos2(rect.center().x, rect.top() + 18.0),
                        Align2::CENTER_CENTER,
                        &spec.value_text,
                        FontId::new(11.0, k::semibold()),
                        label_col,
                    );

                    let track = Rect::from_min_max(
                        pos2(rect.center().x - 2.5, rect.top() + 34.0),
                        pos2(rect.center().x + 2.5, rect.bottom() - 36.0),
                    );
                    p.rect_filled(track, 2.5, Color32::from_white_alpha(44));

                    let bar_resp = if spec.dragging { 0.06 } else { 0.12 };
                    let shown = k::spring_f32(
                        ui.ctx(),
                        Id::new(spec.spring_id),
                        spec.fraction.clamp(0.0, 1.0),
                        bar_resp,
                        1.0,
                        spec.reduce,
                    )
                    .clamp(0.0, 1.0);
                    let fill_h = track.height() * shown;
                    if fill_h > 0.5 {
                        let clamped_h = fill_h.max(5.0).min(track.height());
                        let fill_rect = Rect::from_min_max(
                            pos2(track.left(), track.bottom() - clamped_h),
                            track.max,
                        );
                        let base_fill = if spec.dimmed {
                            Color32::from_white_alpha(68)
                        } else if !spec.is_right {
                            Color32::from_rgb(252, 211, 77)
                        } else {
                            k::accent()
                        };
                        p.rect_filled(fill_rect, 2.5, base_fill);
                        if !spec.dimmed {
                            if let (Some(mark), Some(bc)) = (spec.threshold_mark, spec.boost_color)
                            {
                                let mark_y = track.bottom() - track.height() * mark.clamp(0.0, 1.0);
                                if fill_rect.top() < mark_y {
                                    let boost_clip = Rect::from_min_max(
                                        pos2(track.left() - 1.0, track.top() - 1.0),
                                        pos2(track.right() + 1.0, mark_y),
                                    );
                                    p.with_clip_rect(boost_clip).rect_filled(fill_rect, 2.5, bc);
                                }
                            }
                        }
                    }

                    let icon_rect = Rect::from_center_size(
                        pos2(rect.center().x, rect.bottom() - 18.0),
                        vec2(18.0, 18.0),
                    );
                    let icon_col = if spec.dimmed {
                        k::CINEMA_INK2
                    } else {
                        spec.boost_color.unwrap_or(k::CINEMA_INK)
                    };
                    k::paint_icon_live(p, spec.icon, icon_rect, icon_col, spec.icon_phase);
                });
        });
}

fn paint_audio_only(p: &egui::Painter, canvas: Rect, title: &str, t: f64, tint: Color32) {
    let mc = |c: Color32| multiply_color(c, tint);
    let c = canvas.center();
    for i in 0..3 {
        let r = 74.0 + i as f32 * 38.0 + ((t * 2.0 + i as f64).sin() as f32) * 6.0;
        p.circle_stroke(
            c,
            r,
            Stroke::new(1.5_f32, mc(Color32::from_white_alpha(90 - i as u8 * 24))),
        );
    }
    p.circle_filled(c, 58.0, mc(Color32::from_white_alpha(26)));
    p.circle_stroke(
        c,
        58.0,
        Stroke::new(1.2_f32, mc(Color32::from_white_alpha(80))),
    );
    k::paint_icon(
        p,
        Icon::Headphones,
        Rect::from_center_size(c, vec2(48.0, 48.0)),
        mc(k::CINEMA_INK),
    );
    p.text(
        c + vec2(0.0, 170.0),
        Align2::CENTER_CENTER,
        title,
        FontId::proportional(20.0),
        mc(k::CINEMA_INK),
    );
}

impl eframe::App for PlayerApp {
    fn clear_color(&self, _visuals: &egui::Visuals) -> [f32; 4] {
        if self.in_player {
            k::PITCH.to_normalized_gamma_f32()
        } else {
            k::bg().to_normalized_gamma_f32()
        }
    }

    fn ui(&mut self, ui: &mut egui::Ui, _frame: &mut eframe::Frame) {
        self.ui_headless(ui);
    }
}

impl PlayerApp {
    /// Switch active desktop workspace tab cleanly in integration/snapshot tests.
    pub fn set_home_tab_for_test(&mut self, tab: HomeViewTab) {
        self.in_player = false;
        self.playing = false;
        self.sheet = None;
        self.show_sort_menu = false;
        self.show_actions_menu = false;
        self.show_home_jam_sheet = false;
        self.switch_home_view(tab);
    }

    /// Open the built-in demo reel paused with visible Player HUD for snapshot/seek tests.
    pub fn open_demo_player_for_test(&mut self) {
        self.s.reduce_motion = true;
        self.open_demo();
        self.set_playing(false);
        self.in_player = true;
        self.hud_visible = true;
        self.locked = false;
        self.sheet = None;
        self.show_speed_picker = false;
        self.show_resolution_picker = false;
        self.osd = None;
        self.toast = None;
        self.show_speed_picker = false;
    }

    /// Seek helper exposed for integration engine tests.
    pub fn seek_for_test(&mut self, to: f64) {
        self.seek(to);
    }

    /// Current playback position helper exposed for integration engine tests.
    pub fn pos_for_test(&self) -> f64 {
        self.pos()
    }

    /// Populate deterministic showcase items (zero host filesystem inspection) for visual snapshot tests.
    pub fn seed_snapshot_items_for_test(&mut self) {
        self.showcase = true;
        self.s.reduce_motion = true;
        self.jam.display_name_input = "Viewer".into();
        self.jam.identity.ed_pub_hex = "11".repeat(32);
        self.jam.identity.x_pub_hex = "22".repeat(32);
        self.s.favorites.clear();
        self.s.resume.clear();
        let folder = PathBuf::from("Media Vault/Sci-Fi");
        let base_t = std::time::UNIX_EPOCH + std::time::Duration::from_secs(1_730_000_000);
        let mk =
            |name: &str, dur: f64, w: u32, h: u32, sz: u64, subs: bool, fav: bool, resume: f64| {
                let p = folder.join(format!("{name}.mkv"));
                let key = format!("demo-vault://{name}");
                let item = MediaItem {
                    path: p,
                    folder: folder.clone(),
                    name: name.to_string(),
                    size: sz,
                    modified: base_t,
                    has_subs: subs,
                    info: Some(media::MediaInfo {
                        duration: dur,
                        width: w,
                        height: h,
                        fps: 24.0,
                        video_codec: "hevc".into(),
                        container: "mkv".into(),
                        bit_rate: 8_000_000,
                        audio: vec![media::Track {
                            codec: "aac".into(),
                            language: "eng".into(),
                            title: "Stereo".into(),
                            channels: 2,
                        }],
                        subtitles: if subs {
                            vec![media::Track {
                                codec: "subrip".into(),
                                language: "eng".into(),
                                title: "English".into(),
                                channels: 0,
                            }]
                        } else {
                            vec![]
                        },
                        chapters: vec![],
                    }),
                    thumb: None,
                    requested: true,
                    key: key.clone(),
                };
                (item, key, fav, resume)
            };
        let specs = [
            mk(
                "Nebula Drift",
                5420.0,
                3840,
                2160,
                4_200_000_000,
                true,
                true,
                1620.0,
            ),
            mk(
                "Orbital Dawn",
                3180.0,
                1920,
                1080,
                1_850_000_000,
                true,
                false,
                640.0,
            ),
            mk(
                "Solar Archive",
                1420.0,
                1920,
                1080,
                920_000_000,
                false,
                true,
                0.0,
            ),
        ];
        self.items.clear();
        for (item, key, fav, resume) in specs {
            if fav {
                self.s.favorites.insert(key.clone());
            }
            if resume > 0.0 {
                self.s.resume.insert(key, resume);
            }
            self.items.push(item);
        }
    }

    /// Headless UI entry point shared by `eframe::App::ui` and `egui_kittest` snapshot harnesses.
    pub fn ui_headless(&mut self, ui: &mut egui::Ui) {
        let ctx = ui.ctx().clone();
        let dark = match self.s.theme_mode {
            ThemeMode::White => false,
            ThemeMode::Dark => true,
            ThemeMode::System => self.system_dark,
        };
        // Cinema Player always uses smoked dark obsidian surfaces so sidebars harmonize with the dark stage.
        let effective_dark = if self.in_player { true } else { dark };
        k::set_accent_color(self.s.accent_color);
        k::set_card_color(self.s.card_color);
        k::apply_theme(&ctx, effective_dark);
        k::sync_window_icon(&ctx, dark);
        crate::win_frame::set_dark_mode(effective_dark);
        crate::win_frame::set_backdrop(!self.s.reduce_transparency);
        k::set_reduce_motion(&ctx, self.s.reduce_motion);
        k::set_reduce_transparency(&ctx, self.s.reduce_transparency);
        if !self.in_player && self.fullscreen {
            self.fullscreen = false;
            self.fullscreen_changed_at = Some(Instant::now());
            ctx.send_viewport_cmd(ViewportCommand::Fullscreen(false));
        } else if self.in_player
            && self.fullscreen
            && self
                .fullscreen_changed_at
                .is_none_or(|t| t.elapsed() > ms(400))
            && ctx.input(|i| i.viewport().fullscreen) == Some(false)
        {
            self.fullscreen = false;
        }
        self.poll_background(&ctx);
        self.handle_dropped(&ctx);
        self.handle_keys(&ctx);
        self.tick(&ctx);
        let controls_rect = if self.in_player {
            let cr = self.window_title_bar(ui);
            let show_side = self.s.show_library && !self.fullscreen && !self.mini;
            let side_t = k::spring_bool(
                &ctx,
                Id::new("player-sidebar-spring"),
                show_side,
                0.28,
                1.0,
                self.s.reduce_motion,
            );
            if side_t > 0.02 {
                egui::Panel::left("library")
                    .exact_size((300.0 * side_t).clamp(1.0, 300.0))
                    .resizable(false)
                    .frame(
                        egui::Frame::new()
                            .fill(k::cinema_sidebar())
                            .stroke(Stroke::NONE)
                            .inner_margin(Margin {
                                left: 16,
                                right: 14,
                                top: 18,
                                bottom: 12,
                            }),
                    )
                    .show(ui, |ui| {
                        ui.multiply_opacity(side_t.clamp(0.0, 1.0));
                        self.library_ui(ui);
                    });
            }
            let win_w = ctx
                .input(|i| i.viewport().inner_rect)
                .map_or(1360.0, |r| r.width());
            let dock_inspector = win_w >= 860.0 && !self.fullscreen && !self.mini;
            if dock_inspector {
                if let Some(s) = self.sheet {
                    self.last_sheet = s;
                }
                let open = self.sheet.is_some() && !self.locked;
                let insp_t = k::spring_bool(
                    &ctx,
                    Id::new("sheet-spring"),
                    open,
                    0.28,
                    0.90,
                    self.s.reduce_motion,
                )
                .clamp(0.0, 1.0);
                if insp_t > 0.02 {
                    let sheet = self.last_sheet;
                    egui::Panel::right("inspector")
                        .exact_size((368.0 * insp_t).clamp(1.0, 368.0))
                        .resizable(false)
                        .frame(
                            egui::Frame::new()
                                .fill(k::cinema_sidebar())
                                .stroke(Stroke::NONE)
                                .inner_margin(Margin {
                                    left: 16,
                                    right: 16,
                                    top: 18,
                                    bottom: 14,
                                }),
                        )
                        .show(ui, |ui| {
                            ui.set_clip_rect(ui.max_rect());
                            ui.multiply_opacity(insp_t);
                            let avail_h = ui.available_height();
                            self.inspector_ui(ui, sheet, avail_h, true);
                        });
                }
            }
            egui::CentralPanel::default()
                .frame(egui::Frame::new().fill(k::PITCH))
                .show(ui, |ui| self.player_ui(ui));
            self.overlays(&ctx);
            cr
        } else {
            k::paint_backdrop(
                &ctx.layer_painter(egui::LayerId::background()),
                ctx.content_rect(),
            );
            let win_w = ctx
                .input(|i| i.viewport().inner_rect)
                .map_or_else(|| ctx.content_rect().width(), |r| r.width());
            let auto_collapse = win_w < crate::gx_tokens::size::SIDEBAR_COLLAPSE_WIDTH;
            if win_w < 640.0 {
                self.home_rail_force_open = false;
            }
            let wide = if auto_collapse {
                self.home_rail_force_open && win_w >= 640.0
            } else {
                !self.s.home_rail_collapsed
            };
            let rail_w = if wide { 248.0 } else { 68.0 };
            let rail_resp = egui::Panel::left("home-rail")
                .exact_size(rail_w)
                .resizable(false)
                .frame(
                    egui::Frame::new()
                        .fill(k::sidebar())
                        .stroke(Stroke::NONE)
                        .inner_margin(Margin {
                            left: if wide { 16 } else { 8 },
                            right: if wide { 14 } else { 8 },
                            top: 20,
                            bottom: 20,
                        }),
                )
                .show(ui, |ui| self.home_rail_ui(ui))
                .response;
            let rail_rect = rail_resp.rect;
            let div_col = if k::is_dark() {
                Color32::from_rgba_unmultiplied(255, 255, 255, 18)
            } else {
                Color32::from_rgb(228, 228, 234)
            };
            ui.painter().line_segment(
                [
                    pos2(rail_rect.right() - 0.5, rail_rect.top()),
                    pos2(rail_rect.right() - 0.5, rail_rect.bottom()),
                ],
                Stroke::new(1.0, div_col),
            );
            let cr = self.window_title_bar(ui);
            egui::CentralPanel::default()
                .frame(egui::Frame::new().fill(k::bg()))
                .show(ui, |ui| self.home_ui(ui, true));
            cr
        };
        self.handle_window_resize(&ctx, controls_rect);
        // Subtle GRAVIT drag-and-drop overlay when files hover over the window
        let dragging_files = ctx.input(|i| !i.raw.hovered_files.is_empty());
        if dragging_files {
            let screen = ctx.content_rect();
            let p = ctx.layer_painter(egui::LayerId::new(
                egui::Order::Foreground,
                Id::new("drop-overlay"),
            ));
            p.rect_filled(
                screen,
                0.0,
                Color32::from_black_alpha(if k::is_dark() { 170 } else { 90 }),
            );
            let card = Rect::from_center_size(screen.center(), vec2(360.0, 120.0));
            p.rect_filled(card, 20.0, k::glass());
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
        self.home_update_modal_ui(&ctx);
        self.screenshot_mode(&ctx);
        self.step_shoot(&ctx);
        let continuous_animation = (!self.s.reduce_motion && self.lib_shown_at.elapsed() < ms(650))
            || self.osd.as_ref().is_some_and(|o| o.at.elapsed() < ms(1000))
            || matches!(self.gesture.mode, GMode::Volume | GMode::Brightness)
            || self.volume_hud_at.is_some_and(|at| at.elapsed() < ms(1450))
            || self
                .brightness_hud_at
                .is_some_and(|at| at.elapsed() < ms(1450))
            || self
                .toast
                .as_ref()
                .is_some_and(|t| t.1.elapsed() < ms(2700))
            || self.tap_seek.is_some()
            || self.pending_tap.is_some()
            || self.gesture.press_at.is_some()
            || self.update_rx.is_some();
        let active_legacy_or_demo = self.playing && (!self.using_mpv() || self.is_demo());
        let busy = active_legacy_or_demo || self.waiting_since.is_some() || continuous_animation;
        if busy {
            ctx.request_repaint();
        } else if self.playing && self.using_mpv() {
            // Video frames trigger immediate repaints via libmpv's render update callback;
            // keep a gentle 100 ms tick for HUD auto-hide, clocks, and progress scrubber.
            ctx.request_repaint_after(ms(100));
        } else if self.scan_rx.is_some() {
            ctx.request_repaint_after(ms(33));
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

/// Strips downloader/app suffixes and hyphens for clean showcase titles without exposing raw filename tags.
pub(crate) fn clean_showcase_title(raw: &str) -> String {
    let mut s = raw.trim().to_string();
    for pat in ["-SnapYT.App", ".SnapYT.App", "SnapYT.App", ".App", ".app"] {
        if let Some(pos) = s.to_lowercase().find(&pat.to_lowercase()) {
            s.replace_range(pos..pos + pat.len(), "");
        }
    }
    let cleaned = s.replace(['-', '_'], " ");
    let collapsed: Vec<&str> = cleaned.split_whitespace().collect();
    if collapsed.is_empty() {
        raw.trim().to_string()
    } else {
        collapsed.join(" ")
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn showcase_title_strips_downloader_tags_and_normalizes() {
        assert_eq!(
            clean_showcase_title("Avengers-Doomsday-2.App"),
            "Avengers Doomsday 2"
        );
        assert_eq!(
            clean_showcase_title("Avengers-Doomsday-SnapYT.App (1)"),
            "Avengers Doomsday (1)"
        );
        assert_eq!(
            clean_showcase_title("Avengers-Doomsday-SnapYT.App"),
            "Avengers Doomsday"
        );
    }

    #[test]
    fn showcase_mode_hides_drive_labels_and_user_folders() {
        let ctx = egui::Context::default();
        let mut app = PlayerApp::new_for_test(&ctx);
        app.showcase = true;
        app.items.push(MediaItem {
            key: r"E:\Doomsday\Avengers-Doomsday-2.App.mp4".into(),
            path: PathBuf::from(r"E:\Doomsday\Avengers-Doomsday-2.App.mp4"),
            folder: PathBuf::from(r"E:\Doomsday"),
            name: clean_showcase_title("Avengers-Doomsday-2.App"),
            size: 132_000_000,
            modified: SystemTime::UNIX_EPOCH,
            has_subs: false,
            info: None,
            thumb: None,
            requested: false,
        });
        let drives = app.drive_summaries();
        assert_eq!(drives.len(), 1);
        assert_eq!(drives[0].label, "Media Vault");
        assert_eq!(drives[0].short_tag, "4K");
    }

    #[test]
    fn play_pause_sound_and_brightness_do_not_trigger_center_osd() {
        let ctx = egui::Context::default();
        let mut app = PlayerApp::new_for_test(&ctx);
        app.in_player = true;
        app.canvas = Rect::from_min_size(pos2(0.0, 0.0), vec2(1280.0, 720.0));

        app.toggle_play();
        assert!(app.osd.is_none());
        app.toggle_play();
        assert!(app.osd.is_none());

        app.set_volume(140.0);
        assert!(app.osd.is_none());
        assert!(app.volume_hud_at.is_some());

        app.toggle_mute();
        assert!(app.osd.is_none());
        assert!(app.volume_hud_at.is_some());

        app.set_brightness(42.0);
        assert!(app.osd.is_none());
        assert!(app.brightness_hud_at.is_some());

        app.gesture.mode = GMode::Brightness;
        let mut out = ctx.run_ui(Default::default(), |ui| {
            app.overlays(ui.ctx());
        });
        assert!(!out.shapes.is_empty());
        out.textures_delta.clear();
        // Verify both side HUDs render with visible opacity immediately on frame 1 while dragging.
        assert!(ctx.memory(|m| m.area_rect(Id::new("brightness-hud")).is_some()));
        assert!(ctx.memory(|m| m.area_rect(Id::new("volume-hud")).is_some()));
        let bri_vis = ctx
            .data(|d| d.get_temp::<(f32, f32)>(Id::new("brightness-hud-vis")))
            .map_or(0.0, |(p, _)| p);
        assert!(
            bri_vis >= 0.25,
            "expected immediate visibility while dragging, got {bri_vis}"
        );
    }

    #[test]
    fn drive_summaries_stay_in_deterministic_order_while_loading() {
        let ctx = egui::Context::default();
        let mut app = PlayerApp::new_for_test(&ctx);
        app.s.sort = SortMode::Date;
        app.s.scan_custom_only = false;

        let initial_tags: Vec<String> = app
            .drive_summaries()
            .into_iter()
            .map(|d| d.short_tag)
            .collect();
        for _ in 0..10 {
            let next_tags: Vec<String> = app
                .drive_summaries()
                .into_iter()
                .map(|d| d.short_tag)
                .collect();
            assert_eq!(
                next_tags, initial_tags,
                "empty drives must not shuffle across frames"
            );
        }

        // Adding newer items on a later drive must not reorder drives in DRIVE LOCATIONS.
        app.items.push(MediaItem {
            key: r"Z:\Clips\clip.mp4".into(),
            path: PathBuf::from(r"Z:\Clips\clip.mp4"),
            folder: PathBuf::from(r"Z:\Clips"),
            name: "clip".into(),
            size: 10_000,
            modified: SystemTime::now(),
            has_subs: false,
            info: None,
            thumb: None,
            requested: false,
        });
        let after_tags: Vec<String> = app
            .drive_summaries()
            .into_iter()
            .map(|d| d.short_tag)
            .collect();
        let mut expected = initial_tags.clone();
        if !expected.iter().any(|t| t == "Z:") {
            expected.push("Z:".into());
            expected.sort_by(|a, b| media::natural_cmp(a, b));
        }
        assert_eq!(after_tags, expected);
    }

    #[test]
    fn ambient_glow_tracks_edge_colors_and_keeps_video_clear() {
        let (w, h) = (32usize, 24usize);
        let mut rgba = vec![0u8; w * h * 4];
        for y in 0..h {
            for x in 0..w {
                let idx = (y * w + x) * 4;
                if x < w / 2 {
                    rgba[idx] = 220;
                    rgba[idx + 1] = 110;
                    rgba[idx + 2] = 40;
                } else {
                    rgba[idx] = 40;
                    rgba[idx + 1] = 180;
                    rgba[idx + 2] = 230;
                }
                rgba[idx + 3] = 255;
            }
        }
        let sample = ambient::sample_frame(w, h, &rgba);
        let canvas = Rect::from_min_size(pos2(0.0, 0.0), vec2(1280.0, 720.0));
        let video = Rect::from_min_size(pos2(160.0, 90.0), vec2(960.0, 540.0));
        let glow = ambient::build_glow_image(canvas, video, &sample.grid, sample.insets, 1.0);
        let mid_y = glow.size[1] / 2;
        let left_px = glow.pixels[mid_y * glow.size[0] + (glow.size[0] / 12)];
        let right_px = glow.pixels[mid_y * glow.size[0] + (glow.size[0] * 11 / 12)];
        assert!(
            left_px.r() > left_px.b(),
            "left halo should lean warm amber: {left_px:?}"
        );
        assert!(
            right_px.b() > right_px.r(),
            "right halo should lean cool cyan: {right_px:?}"
        );
    }

    #[test]
    fn window_title_bar_keeps_minimize_controls_visible_in_narrow_mini_player() {
        let ctx = egui::Context::default();
        let mut app = PlayerApp::new_for_test(&ctx);
        app.in_player = true;
        app.mini = true;
        app.current = Some(Current {
            source: "demo://long".into(),
            title: "WWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWW_Long_Movie_Title".into(),
            info: None,
            demo: true,
        });
        let raw = egui::RawInput {
            screen_rect: Some(Rect::from_min_size(pos2(0.0, 0.0), vec2(560.0, 315.0))),
            ..Default::default()
        };
        let mut controls = None;
        let mut out = ctx.run_ui(raw, |ui| {
            controls = app.window_title_bar(ui);
        });
        out.textures_delta.clear();
        let cr = controls.expect("window_title_bar should return controls rect");
        assert!(
            cr.left() >= 400.0 && cr.right() <= 550.0,
            "controls rect must stay inside 560px titlebar: {cr:?}"
        );
        assert!((cr.width() - k::window_controls_width(true)).abs() < 0.01);
    }

    #[test]
    fn go_home_and_toggle_mini_restore_window_controls_from_fullscreen() {
        let ctx = egui::Context::default();
        let mut app = PlayerApp::new_for_test(&ctx);
        app.in_player = true;
        app.toggle_fullscreen(&ctx);
        assert!(app.fullscreen);

        // Switching to mini player from fullscreen must exit fullscreen so controls stay visible.
        app.toggle_mini(&ctx);
        assert!(app.mini);
        assert!(!app.fullscreen);

        let raw = egui::RawInput {
            screen_rect: Some(Rect::from_min_size(pos2(0.0, 0.0), vec2(560.0, 315.0))),
            ..Default::default()
        };
        let mut controls = None;
        let mut out1 = ctx.run_ui(raw.clone(), |ui| {
            controls = app.window_title_bar(ui);
        });
        out1.textures_delta.clear();
        assert!(
            controls.is_some(),
            "mini player must render minimize/maximize/close controls"
        );

        // Leaving player via Back while fullscreen must also clear fullscreen & mini and keep controls visible on Home.
        app.toggle_fullscreen(&ctx);
        assert!(app.fullscreen);
        assert!(!app.mini);
        app.go_home(&ctx);
        assert!(!app.in_player);
        assert!(!app.fullscreen);
        assert!(!app.mini);

        let mut home_controls = None;
        let mut out2 = ctx.run_ui(raw, |ui| {
            home_controls = app.window_title_bar(ui);
        });
        out2.textures_delta.clear();
        assert!(
            home_controls.is_some(),
            "home screen must always render minimize/maximize/close controls"
        );
    }

    #[test]
    fn window_title_bar_keeps_controls_inside_very_narrow_window() {
        let ctx = egui::Context::default();
        let mut app = PlayerApp::new_for_test(&ctx);
        app.in_player = true;
        let raw = egui::RawInput {
            screen_rect: Some(Rect::from_min_size(pos2(0.0, 0.0), vec2(220.0, 200.0))),
            ..Default::default()
        };
        let mut controls = None;
        let mut out = ctx.run_ui(raw, |ui| {
            controls = app.window_title_bar(ui);
        });
        out.textures_delta.clear();
        let cr = controls.expect("window_title_bar should return controls rect");
        assert!(
            cr.right() <= 210.0,
            "controls rect must stay inside 220px titlebar: {cr:?}"
        );
        assert!((cr.width() - k::window_controls_width(false)).abs() < 0.01);
    }

    #[test]
    fn eye_comfort_tint_preserves_blacks_and_reduces_blue_light() {
        assert_eq!(eye_comfort_tint(1.0, false, 0.28), Color32::WHITE);

        let warm = eye_comfort_tint(1.0, true, 0.28);
        assert_eq!(warm.r(), 255);
        assert!(
            warm.g() < warm.r() && warm.b() < warm.g(),
            "expected R > G > B for warm filter, got {warm:?}"
        );

        // Pure black stays pure black (no orange haze over letterboxes or dark scenes).
        assert_eq!(multiply_color(Color32::BLACK, warm), Color32::BLACK);
        assert_eq!(
            multiply_color(Color32::TRANSPARENT, warm),
            Color32::TRANSPARENT
        );

        // Lowering brightness + eye comfort scales both cleanly without lifting blacks.
        let dimmed = eye_comfort_tint(0.5, true, 0.28);
        assert!(dimmed.r() <= 130 && dimmed.b() < dimmed.g() && dimmed.g() < dimmed.r());
        assert_eq!(multiply_color(Color32::BLACK, dimmed), Color32::BLACK);
    }

    #[test]
    fn ambient_mode_works_for_fullscreen_and_baked_letterbox_videos() {
        // 1. Video with baked-in black bars at top/bottom still captures interior movie colors.
        let (w, h) = (16usize, 12usize);
        let mut rgba = vec![0u8; w * h * 4];
        for y in 0..h {
            for x in 0..w {
                let idx = (y * w + x) * 4;
                if y >= 2 && y < h - 2 {
                    rgba[idx] = 40;
                    rgba[idx + 1] = 150;
                    rgba[idx + 2] = 240;
                }
                rgba[idx + 3] = 255;
            }
        }
        let sample = ambient::sample_frame(w, h, &rgba);
        assert!(sample.insets[1] > 0.1 && sample.insets[3] > 0.1);
        let top_mid = sample.grid[ambient::COLS / 2];
        assert!(
            top_mid[2] > top_mid[0] * 2.0,
            "expected ocean blue despite baked bars: {top_mid:?}"
        );

        // 2. Fullscreen video skips painting ambient glow altogether, keeping video pixels 100% pure.
        let ctx = egui::Context::default();
        let canvas = Rect::from_min_size(pos2(0.0, 0.0), vec2(1280.0, 720.0));
        let mut amb = AmbientLightState::new();
        amb.set_sample(sample);
        let raw = egui::RawInput {
            screen_rect: Some(canvas),
            ..Default::default()
        };
        let mut out = ctx.run_ui(raw, |ui| {
            let p = ui.painter();
            amb.step_and_paint_glow(p, canvas, canvas, ui.ctx(), Color32::WHITE, true, false);
        });
        let has_shapes = !out.shapes.is_empty();
        let uploaded_ambient_tex = out.textures_delta.set.len() > 1;
        out.textures_delta.clear();
        assert!(!has_shapes, "fullscreen ambient must emit zero shapes");
        assert!(
            !uploaded_ambient_tex,
            "fullscreen ambient must not upload any glow texture"
        );
    }

    #[test]
    fn player_screen_all_features_and_inspector_tabs_render_and_update_cleanly() {
        let ctx = egui::Context::default();
        let mut app = PlayerApp::new_for_test(&ctx);
        app.open_demo();
        assert!(app.in_player);
        assert!(app.playing);
        assert!(!app.subs.is_empty());

        // Exercise Eye Comfort + Ambient + Subtitle sync/scroll + A-B Repeat + Bookmarks + Video filters.
        app.s.night_filter_enabled = true;
        app.s.night_filter_strength = 0.35;
        app.s.ambient_light = true;
        app.set_brightness(38.0);
        app.set_volume(130.0);
        app.nudge_sub_delay(0.2);
        assert!((app.sub_delay - 0.2).abs() < 1e-6);

        app.seek(5.0);
        app.mark_ab();
        app.seek(12.0);
        app.mark_ab();
        assert!(app.ab.0.is_some() && app.ab.1.is_some());
        app.add_bookmark();
        assert!(!app.s.bookmarks.is_empty());

        app.tune.rotate = 90;
        app.tune.mirror = true;
        app.tune.flip = true;
        app.tune.deinterlace = true;
        app.tune.brightness = 0.1;
        let vf = app.video_filters();
        assert!(
            vf.contains("yadif")
                && vf.contains("transpose=1")
                && vf.contains("hflip")
                && vf.contains("vflip")
                && vf.contains("eq=")
        );

        // Render full player screen (stage + HUD + all inspector sheets) across frames.
        for sheet in [
            Sheet::Play,
            Sheet::Audio,
            Sheet::Subtitles,
            Sheet::More,
            Sheet::Jam,
        ] {
            app.sheet = Some(sheet);
            let raw = egui::RawInput {
                screen_rect: Some(Rect::from_min_size(pos2(0.0, 0.0), vec2(1280.0, 720.0))),
                ..Default::default()
            };
            let mut out = ctx.run_ui(raw, |ui| {
                egui::Panel::right("test-insp")
                    .exact_size(348.0)
                    .show(ui, |ui| {
                        app.inspector_ui(ui, sheet, 620.0, true);
                    });
                egui::CentralPanel::default().show(ui, |ui| {
                    app.player_ui(ui);
                });
                app.overlays(ui.ctx());
            });
            assert!(
                !out.shapes.is_empty(),
                "expected non-empty draw shapes for sheet {sheet:?}"
            );
            out.textures_delta.clear();
        }

        // Sleep finish pending pauses playback on video end instead of looping.
        app.sleep_finish_pending = true;
        app.on_end();
        assert!(!app.playing);
        assert!(app.ended);
    }

    #[test]
    fn chapters_tick_intro_matching_and_inspector_chapter_jump_work() {
        let ctx = egui::Context::default();
        let mut app = PlayerApp::new_for_test(&ctx);
        app.open_demo();
        if let Some(cur) = &mut app.current {
            cur.info = Some(media::MediaInfo {
                duration: 120.0,
                width: 1280,
                height: 720,
                fps: 30.0,
                video_codec: "h264".into(),
                container: "matroska".into(),
                bit_rate: 1_000_000,
                audio: vec![],
                subtitles: vec![],
                chapters: vec![
                    media::Chapter {
                        start: 0.0,
                        end: 42.0,
                        title: "OP 1".into(),
                    },
                    media::Chapter {
                        start: 42.0,
                        end: 120.0,
                        title: "Part A".into(),
                    },
                ],
            });
        }
        let info = app.info().expect("chapters populated");
        let active = media::active_intro_chapter(&info.chapters, 10.0, 120.0).unwrap();
        assert_eq!(active.title, "OP 1");
        assert_eq!(active.end, 42.0);
        let raw = egui::RawInput {
            screen_rect: Some(Rect::from_min_size(pos2(0.0, 0.0), vec2(1280.0, 720.0))),
            ..Default::default()
        };
        let mut out = ctx.run_ui(raw, |ui| {
            egui::CentralPanel::default().show(ui, |ui| {
                app.player_ui(ui);
            });
            app.overlays(ui.ctx());
        });
        assert!(!out.shapes.is_empty());
        out.textures_delta.clear();
    }
}
