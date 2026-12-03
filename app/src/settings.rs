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
    Settings,
}

#[derive(Serialize, Deserialize, Clone, Copy, PartialEq, Eq, Debug, Default)]
pub enum ThemeMode {
    #[default]
    System,
    White,
    Dark,
}

impl ThemeMode {
    pub const ALL: [ThemeMode; 3] = [ThemeMode::System, ThemeMode::White, ThemeMode::Dark];

    pub fn label(self) -> &'static str {
        match self {
            ThemeMode::System => "System",
            ThemeMode::White => "White",
            ThemeMode::Dark => "Dark",
        }
    }
}

#[derive(Serialize, Deserialize, Clone, PartialEq)]
pub struct Bookmark {
    pub pos: f64,
    pub label: String,
}

#[derive(Serialize, Deserialize, Clone)]
#[serde(default)]
pub struct Settings {
    pub gestures: u32,
    pub seek_step: f64,
    pub fast_speed: f64,
    pub auto_hide_index: u32,
    pub hw_decode: bool,
    pub resume_enabled: bool,
    pub volume_pct: f32,
    /// Brightness level on BrightnessBar's 0..100 scale.
    pub brightness_level: f32,
    pub sub_scale: f32,
    pub sub_bottom: f32,
    pub sub_background: bool,
    pub sub_color: [u8; 3],
    pub sub_border: f32,
    pub sub_alignment: u8,
    pub eq_enabled: bool,
    pub eq_gains: [f32; 5],
    pub eq_preset: String,
    pub bass_boost: f32,
    pub night_mode: bool,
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
    pub folders: Vec<PathBuf>,
    pub resume: HashMap<String, f64>,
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
    pub home_view: HomeViewTab,
    pub theme_mode: ThemeMode,
    #[serde(default)]
    pub jam_relay_only: bool,
    #[serde(default)]
    pub jam_host_stream: bool,
}

impl Default for Settings {
    fn default() -> Self {
        Self {
            gestures: m::DEFAULT_GESTURES,
            seek_step: m::SEEK_STEP_SECONDS,
            fast_speed: m::FAST_SPEED,
            auto_hide_index: m::AUTO_HIDE_DEFAULT_INDEX,
            hw_decode: false,
            resume_enabled: true,
            volume_pct: 100.0,
            brightness_level: m::BRIGHTNESS_STEPS as f32,
            sub_scale: m::subtitle_scale(10.0),
            sub_bottom: 0.0,
            sub_background: true,
            sub_color: [255, 255, 255],
            sub_border: m::subtitle_border(10.0),
            sub_alignment: 3,
            eq_enabled: false,
            eq_gains: [0.0; 5],
            eq_preset: "Flat".into(),
            bass_boost: 0.0,
            night_mode: false,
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
            folders: default_folders(),
            resume: HashMap::new(),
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
            theme_mode: ThemeMode::System,
            jam_relay_only: false,
            jam_host_stream: false,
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
        self.home_view_mode.unwrap_or(if self.home_grid_view {
            VideoViewMode::Grid
        } else {
            VideoViewMode::List
        })
    }

    pub fn set_view_mode(&mut self, mode: VideoViewMode) {
        self.home_view_mode = Some(mode);
        self.home_grid_view = mode.is_card_layout();
    }

    pub fn load() -> Self {
        std::fs::read(file())
            .ok()
            .and_then(|b| serde_json::from_slice(&b).ok())
            .unwrap_or_default()
    }

    pub fn save(&self) {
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
