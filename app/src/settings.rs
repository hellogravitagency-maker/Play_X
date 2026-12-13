//! Preferences, favorites, and resume positions, saved as JSON in the user's app-data folder.

use crate::mechanics as m;
use serde::{Deserialize, Serialize};
use std::collections::{HashMap, HashSet};
use std::path::PathBuf;

#[derive(Serialize, Deserialize, Clone, Copy, PartialEq, Eq, Debug, Default)]
pub enum LoopMode {
    #[default]
    Off,
    One,
    All,
}

impl LoopMode {
    pub fn label(self) -> &'static str {
        match self {
            LoopMode::Off => "Loop off",
            LoopMode::One => "Loop one",
            LoopMode::All => "Loop all",
        }
    }
    #[allow(dead_code)]
    pub fn next(self) -> Self {
        match self {
            LoopMode::Off => LoopMode::One,
            LoopMode::One => LoopMode::All,
            LoopMode::All => LoopMode::Off,
        }
    }
}

#[derive(Serialize, Deserialize, Clone, Copy, PartialEq, Eq, Debug, Default)]
pub enum SortMode {
    #[default]
    Name,
    Date,
    Size,
    Length,
    Type,
    Resolution,
    DrivePath,
    Count,
}

impl SortMode {
    pub const ALL: [SortMode; 8] = [
        SortMode::Name,
        SortMode::Date,
        SortMode::Size,
        SortMode::Length,
        SortMode::Type,
        SortMode::Resolution,
        SortMode::DrivePath,
        SortMode::Count,
    ];

    pub fn label(self) -> &'static str {
        match self {
            SortMode::Name => "Name",
            SortMode::Date => "Date Modified",
            SortMode::Size => "Size",
            SortMode::Length => "Duration",
            SortMode::Type => "File Type",
            SortMode::Resolution => "Resolution",
            SortMode::DrivePath => "Drive / Path",
            SortMode::Count => "Folder Count",
        }
    }

    pub fn dir_labels(self) -> (&'static str, &'static str) {
        match self {
            SortMode::Name => ("A → Z", "Z → A"),
            SortMode::Date => ("Newest", "Oldest"),
            SortMode::Size => ("Largest", "Smallest"),
            SortMode::Length => ("Longest", "Shortest"),
            SortMode::Type => ("A → Z", "Z → A"),
            SortMode::Resolution => ("Highest", "Lowest"),
            SortMode::DrivePath => ("A → Z", "Z → A"),
            SortMode::Count => ("Most Items", "Fewest"),
        }
    }

    #[allow(dead_code)]
    pub fn next(self) -> Self {
        let i = Self::ALL.iter().position(|m| *m == self).unwrap_or(0);
        Self::ALL[(i + 1) % Self::ALL.len()]
    }
}

#[derive(Serialize, Deserialize, Clone, Copy, PartialEq, Eq, Debug, Default)]
pub enum VideoViewMode {
    #[default]
    List,
    Details,
    Grid,
    Flex,
}

impl VideoViewMode {
    pub const ALL: [VideoViewMode; 4] = [
        VideoViewMode::List,
        VideoViewMode::Details,
        VideoViewMode::Grid,
        VideoViewMode::Flex,
    ];

    pub fn label(self) -> &'static str {
        match self {
            VideoViewMode::List => "List",
            VideoViewMode::Details => "Details",
            VideoViewMode::Grid => "Grid",
            VideoViewMode::Flex => "Flex",
        }
    }

    pub fn is_card_layout(self) -> bool {
        matches!(self, VideoViewMode::Grid | VideoViewMode::Flex)
    }
}

#[derive(Serialize, Deserialize, Clone, Copy, PartialEq, Eq, Debug, Default)]
pub enum VideoDisplayMode {
    #[default]
    Standard,
    Compact,
    Clean,
}

impl VideoDisplayMode {
    pub const ALL: [VideoDisplayMode; 3] = [
        VideoDisplayMode::Standard,
        VideoDisplayMode::Compact,
        VideoDisplayMode::Clean,
    ];

    pub fn label(self) -> &'static str {
        match self {
            VideoDisplayMode::Standard => "Standard",
            VideoDisplayMode::Compact => "Compact",
            VideoDisplayMode::Clean => "Clean",
        }
    }
}

#[derive(Serialize, Deserialize, Clone, Copy, PartialEq, Eq, Debug, Default)]
pub enum HomeViewTab {
    #[default]
    Explorer,
    Folders,
    AllVideos,
    Favorites,
    Recent,
    WatchTogether,
    NetworkShares,
    PrivateVault,
    RecycleBin,
    HiddenStatus,
    Downloader,
    Settings,
}

#[derive(Clone, Copy, PartialEq, Eq, Debug, Default)]
pub enum LibraryCategory {
    #[default]
    All,
    Watching,
    Recent,
    Favorites,
    Hd4k,
    Subtitled,
    LongForm,
}

impl LibraryCategory {
    pub const ALL: [LibraryCategory; 7] = [
        LibraryCategory::All,
        LibraryCategory::Watching,
        LibraryCategory::Recent,
        LibraryCategory::Favorites,
        LibraryCategory::Hd4k,
        LibraryCategory::Subtitled,
        LibraryCategory::LongForm,
    ];

    pub fn label(self) -> &'static str {
        match self {
            LibraryCategory::All => "All",
            LibraryCategory::Watching => "Watching",
            LibraryCategory::Recent => "Recent",
            LibraryCategory::Favorites => "Favorites",
            LibraryCategory::Hd4k => "4K / HD",
            LibraryCategory::Subtitled => "Subtitles",
            LibraryCategory::LongForm => "10m+",
        }
    }
}

#[derive(Serialize, Deserialize, Clone, Copy, PartialEq, Eq, Debug)]
pub enum SmartPlaylist {
    Unfinished,
    AddedThisWeek,
    Short,
    LongForm,
}

impl SmartPlaylist {
    pub const ALL: [SmartPlaylist; 4] = [
        SmartPlaylist::Unfinished,
        SmartPlaylist::AddedThisWeek,
        SmartPlaylist::Short,
        SmartPlaylist::LongForm,
    ];

    pub fn label(self) -> &'static str {
        match self {
            SmartPlaylist::Unfinished => "Unfinished",
            SmartPlaylist::AddedThisWeek => "Added this week",
            SmartPlaylist::Short => "Short",
            SmartPlaylist::LongForm => "Long-form",
        }
    }

    pub fn subtitle(self) -> &'static str {
        match self {
            SmartPlaylist::Unfinished => "In progress",
            SmartPlaylist::AddedThisWeek => "Last 7 days",
            SmartPlaylist::Short => "Under 10 min",
            SmartPlaylist::LongForm => "Over 60 min",
        }
    }
}

#[derive(Serialize, Deserialize, Clone, Copy, PartialEq, Eq, Debug, Default)]
pub enum ThemeMode {
    System,
    White,
    #[default]
    Dark,
}

impl ThemeMode {
    pub const ALL: [ThemeMode; 3] = [ThemeMode::System, ThemeMode::White, ThemeMode::Dark];

    pub fn label(self) -> &'static str {
        match self {
            ThemeMode::System => "System",
            ThemeMode::White => "White",
            ThemeMode::Dark => "Black",
        }
    }
}

#[derive(Serialize, Deserialize, Clone, PartialEq)]
pub struct Bookmark {
    pub pos: f64,
    pub label: String,
}

#[derive(Serialize, Deserialize, Clone, Debug, Default, PartialEq)]
pub struct SyncedResumeEntry {
    pub pos: f64,
    pub dur: f64,
    pub ts_ms: i64,
}

#[derive(Serialize, Deserialize, Clone)]
#[serde(default)]
pub struct Settings {
    pub gestures: u32,
    pub seek_step: f64,
    pub fast_speed: f64,
    pub auto_hide_index: u32,
    pub hw_decode: bool,
    #[serde(default)]
    pub legacy_engine: bool,
    pub resume_enabled: bool,
    pub volume_pct: f32,
    /// Brightness level on BrightnessBar's 0..100 scale.
    pub brightness_level: f32,
    pub sub_scale: f32,
    pub sub_bottom: f32,
    pub sub_background: bool,
    #[serde(default)]
    pub sub_borderless_v1: bool,
    pub sub_color: [u8; 3],
    pub sub_border: f32,
    pub sub_alignment: u8,
    pub eq_enabled: bool,
    pub eq_gains: [f32; 5],
    pub eq_preset: String,
    pub bass_boost: f32,
    pub night_mode: bool,
    #[serde(default)]
    pub night_filter_enabled: bool,
    #[serde(default = "default_night_filter_strength")]
    pub night_filter_strength: f32,
    #[serde(default)]
    pub show_remaining_time: bool,
    #[serde(default = "default_user_agent")]
    pub http_user_agent: String,
    #[serde(default = "default_true")]
    pub sub_fade_out: bool,
    #[serde(default)]
    pub sub_preferred_lang: String,
    pub audio_fade_in: bool,
    pub dialogue_boost: bool,
    pub spatial_audio: bool,
    pub mono_audio: bool,
    pub reverse_stereo: bool,
    pub reverb_preset: u8,
    pub normalize_audio: bool,
    pub hq_scaling: bool,
    pub sharpen: bool,
    pub denoise: bool,
    pub ambient_light: bool,
    pub seek_preview: bool,
    pub reduce_motion: bool,
    #[serde(default)]
    pub reduce_transparency: bool,
    pub folders: Vec<PathBuf>,
    pub resume: HashMap<String, f64>,
    #[serde(default)]
    pub recent_files: Vec<String>,
    pub show_library: bool,
    pub loop_mode: LoopMode,
    pub shuffle: bool,
    pub sleep_finish_current: bool,
    pub shortcuts_enabled: bool,
    pub flip_vertical: bool,
    pub show_hidden: bool,
    pub recent_streams: Vec<String>,
    pub bookmarks: HashMap<String, Vec<Bookmark>>,
    pub favorites: HashSet<String>,
    pub sort: SortMode,
    pub sort_desc: bool,
    pub scan_custom_only: bool,
    #[serde(default)]
    pub home_grid_view: bool,
    #[serde(default)]
    pub home_view_mode: Option<VideoViewMode>,
    #[serde(default)]
    pub home_display_mode: VideoDisplayMode,
    pub home_folders_first: bool,
    #[serde(default)]
    pub home_view: HomeViewTab,
    #[serde(default)]
    pub home_rail_collapsed: bool,
    #[serde(default)]
    pub network_servers: Vec<crate::network_shares::NetworkServerConfig>,
    #[serde(default)]
    pub hdr_mode: crate::hdr::HdrMode,
    #[serde(default)]
    pub whisper_model: crate::whisper_subtitles::WhisperModelSize,
    #[serde(default)]
    pub whisper_translate_english: bool,
    #[serde(default = "default_true")]
    pub show_continue_watching: bool,
    pub theme_mode: ThemeMode,
    #[serde(default)]
    pub jam_relay_only: bool,
    #[serde(default = "default_true")]
    pub jam_host_stream: bool,
    #[serde(default)]
    pub jam_stream_default_v2: bool,
    #[serde(default = "default_jam_display_name")]
    pub jam_display_name: String,
    #[serde(default)]
    pub jam_default_host_only: bool,
    #[serde(default = "default_true")]
    pub jam_pause_on_buffer: bool,
    #[serde(default)]
    pub jam_tight_sync: bool,
    #[serde(default = "default_true")]
    pub jam_show_reactions: bool,
    #[serde(default = "default_true")]
    pub jam_show_hud_chip: bool,
    #[serde(default)]
    pub jam_presence_enabled: bool,
    #[serde(default)]
    pub continue_other_device: bool,
    #[serde(default)]
    pub resume_by_fp: HashMap<String, SyncedResumeEntry>,
    #[serde(default = "default_true")]
    pub recycle_bin_enabled: bool,
    #[serde(default = "default_recycle_retention_days")]
    pub recycle_bin_retention_days: u32,
    #[serde(default)]
    pub excluded_folders: Vec<PathBuf>,
    #[serde(default)]
    pub custom_status_folders: Vec<PathBuf>,
    #[serde(default)]
    pub download_dir: Option<PathBuf>,
}

pub fn default_recycle_retention_days() -> u32 {
    30
}

pub fn default_jam_display_name() -> String {
    "Desktop".into()
}

pub fn default_night_filter_strength() -> f32 {
    0.28
}

pub fn default_user_agent() -> String {
    format!("GXPlayer/{} (Windows)", env!("CARGO_PKG_VERSION"))
}

fn default_true() -> bool {
    true
}

impl Default for Settings {
    fn default() -> Self {
        Self {
            gestures: m::DEFAULT_GESTURES,
            seek_step: m::SEEK_STEP_SECONDS,
            fast_speed: m::FAST_SPEED,
            auto_hide_index: m::AUTO_HIDE_DEFAULT_INDEX,
            hw_decode: true,
            legacy_engine: false,
            resume_enabled: true,
            volume_pct: 100.0,
            brightness_level: m::BRIGHTNESS_STEPS as f32,
            sub_scale: m::subtitle_scale(10.0),
            sub_bottom: 0.0,
            sub_background: false,
            sub_borderless_v1: true,
            sub_color: [255, 255, 255],
            sub_border: m::subtitle_border(10.0),
            sub_alignment: 3,
            eq_enabled: false,
            eq_gains: [0.0; 5],
            eq_preset: "Flat".into(),
            bass_boost: 0.0,
            night_mode: false,
            night_filter_enabled: false,
            night_filter_strength: default_night_filter_strength(),
            show_remaining_time: false,
            http_user_agent: default_user_agent(),
            sub_fade_out: true,
            sub_preferred_lang: String::new(),
            audio_fade_in: true,
            dialogue_boost: false,
            spatial_audio: false,
            mono_audio: false,
            reverse_stereo: false,
            reverb_preset: 0,
            normalize_audio: false,
            hq_scaling: true,
            sharpen: false,
            denoise: false,
            ambient_light: true,
            seek_preview: true,
            reduce_motion: false,
            reduce_transparency: false,
            folders: default_folders(),
            resume: HashMap::new(),
            recent_files: Vec::new(),
            show_library: false,
            loop_mode: LoopMode::Off,
            shuffle: false,
            sleep_finish_current: false,
            shortcuts_enabled: true,
            flip_vertical: false,
            show_hidden: false,
            recent_streams: Vec::new(),
            bookmarks: HashMap::new(),
            favorites: HashSet::new(),
            sort: SortMode::Date,
            sort_desc: false,
            scan_custom_only: false,
            home_grid_view: false,
            home_view_mode: Some(VideoViewMode::List),
            home_display_mode: VideoDisplayMode::Standard,
            home_folders_first: true,
            home_view: HomeViewTab::Explorer,
            home_rail_collapsed: false,
            network_servers: Vec::new(),
            hdr_mode: crate::hdr::HdrMode::Auto,
            whisper_model: crate::whisper_subtitles::WhisperModelSize::Small,
            whisper_translate_english: false,
            show_continue_watching: true,
            theme_mode: ThemeMode::Dark,
            jam_relay_only: false,
            jam_host_stream: true,
            jam_stream_default_v2: true,
            jam_display_name: default_jam_display_name(),
            jam_default_host_only: false,
            jam_pause_on_buffer: true,
            jam_tight_sync: false,
            jam_show_reactions: true,
            jam_show_hud_chip: true,
            jam_presence_enabled: false,
            continue_other_device: false,
            resume_by_fp: HashMap::new(),
            recycle_bin_enabled: true,
            recycle_bin_retention_days: default_recycle_retention_days(),
            excluded_folders: Vec::new(),
            custom_status_folders: Vec::new(),
            download_dir: None,
        }
    }
}

pub fn default_folders() -> Vec<PathBuf> {
    let Some(home) = std::env::var_os("USERPROFILE").or_else(|| std::env::var_os("HOME")) else {
        return Vec::new();
    };
    let home = PathBuf::from(home);
    ["Videos", "Movies", "Downloads"]
        .iter()
        .map(|d| home.join(d))
        .filter(|p| p.is_dir())
        .collect()
}

fn file() -> PathBuf {
    let base = std::env::var_os("APPDATA")
        .map(PathBuf::from)
        .or_else(|| std::env::var_os("HOME").map(|h| PathBuf::from(h).join(".config")))
        .unwrap_or_else(std::env::temp_dir);
    base.join("PlayX").join("settings.json")
}

impl Settings {
    pub fn view_mode(&self) -> VideoViewMode {
        let mode = self.home_view_mode.unwrap_or(if self.home_grid_view {
            VideoViewMode::Grid
        } else {
            VideoViewMode::List
        });
        match mode {
            VideoViewMode::Details => VideoViewMode::List,
            VideoViewMode::Flex => VideoViewMode::Grid,
            other => other,
        }
    }

    pub fn set_view_mode(&mut self, mode: VideoViewMode) {
        let normalized = match mode {
            VideoViewMode::Details => VideoViewMode::List,
            VideoViewMode::Flex => VideoViewMode::Grid,
            other => other,
        };
        self.home_view_mode = Some(normalized);
        self.home_grid_view = normalized.is_card_layout();
    }

    pub fn load() -> Self {
        let mut s: Self = std::fs::read(file())
            .ok()
            .and_then(|b| serde_json::from_slice(&b).ok())
            .unwrap_or_default();
        if let Some(m) = s.home_view_mode {
            let migrated = match m {
                VideoViewMode::Details => Some(VideoViewMode::List),
                VideoViewMode::Flex => Some(VideoViewMode::Grid),
                _ => None,
            };
            if let Some(new_m) = migrated {
                s.home_view_mode = Some(new_m);
                s.home_grid_view = new_m.is_card_layout();
                s.save();
            }
        }
        if !s.sub_borderless_v1 {
            s.sub_background = false;
            s.sub_borderless_v1 = true;
            s.save();
        }
        if !s.jam_stream_default_v2 {
            s.jam_host_stream = true;
            s.jam_stream_default_v2 = true;
            s.save();
        }
        s
    }

    pub fn push_recent_file(&mut self, path: &str) {
        if path.trim().is_empty() {
            return;
        }
        self.recent_files.retain(|p| !p.eq_ignore_ascii_case(path));
        self.recent_files.insert(0, path.to_string());
        self.recent_files.truncate(10);
    }

    pub fn save(&self) {
        if cfg!(test) {
            return;
        }
        let path = file();
        if let Some(dir) = path.parent() {
            let _ = std::fs::create_dir_all(dir);
        }
        if let Ok(json) = serde_json::to_vec_pretty(self) {
            let _ = std::fs::write(path, json);
        }
    }

    pub fn has(&self, bit: u32) -> bool {
        self.gestures & bit != 0
    }

    pub fn toggle_favorite(&mut self, key: &str) -> bool {
        let added = if self.favorites.contains(key) {
            self.favorites.remove(key);
            false
        } else {
            self.favorites.insert(key.to_string());
            true
        };
        self.save();
        added
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn desktop_android_parity_defaults() {
        let s = Settings::default();
        assert!(!s.night_filter_enabled);
        assert!((s.night_filter_strength - 0.28).abs() < 1e-5);
        assert!(s.sub_fade_out);
        assert!(!s.show_remaining_time);
        assert!(!s.http_user_agent.trim().is_empty());
        assert_eq!(LibraryCategory::ALL.len(), 7);
        assert_eq!(s.jam_display_name, "Desktop");
        assert!(s.jam_pause_on_buffer);
        assert!(!s.jam_tight_sync);
        assert!(s.jam_show_reactions);
        assert!(s.jam_show_hud_chip);
        assert!(!s.jam_default_host_only);
        assert!(!s.jam_presence_enabled);
        assert!(!s.continue_other_device);
        assert!(s.resume_by_fp.is_empty());
        assert!(s.sub_preferred_lang.is_empty());
    }
}
