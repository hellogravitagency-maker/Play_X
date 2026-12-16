//! Playlist link detection + Universal link-based video & audio downloader
//! (YouTube, Instagram, Pinterest, TikTok, X/Twitter, Facebook, Reddit, Vimeo, Dailymotion,
//! SoundCloud, HLS/DASH, M3U/PLS/XSPF, and direct/web links).

use crate::media::Tools;
use serde::{Deserialize, Serialize};
use std::io::{BufRead, BufReader, Read, Write};
use std::path::{Path, PathBuf};
use std::process::{Command, Stdio};
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::{mpsc, Arc};

static DL_ID_SEQ: AtomicU64 = AtomicU64::new(1);

#[allow(dead_code)]
const DEFAULT_MOBILE_UA: &str = "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36";
const DEFAULT_DESKTOP_UA: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36";

pub fn next_download_id() -> String {
    let seq = DL_ID_SEQ.fetch_add(1, Ordering::Relaxed);
    format!("dl_{}_{seq}", crate::recycle_bin::now_millis())
}

fn no_window_command(program: &Path) -> Command {
    #[allow(unused_mut)]
    let mut cmd = Command::new(program);
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        cmd.creation_flags(0x0800_0000);
    }
    cmd
}

#[derive(Clone, Copy, PartialEq, Eq, Debug, Serialize, Deserialize)]
pub enum PlatformKind {
    Instagram,
    Pinterest,
    YouTube,
    TikTok,
    XTwitter,
    Facebook,
    Reddit,
    Vimeo,
    Twitch,
    Dailymotion,
    SoundCloud,
    Bilibili,
    Threads,
    Snapchat,
    HlsPlaylist,
    DashManifest,
    PlaylistFile,
    DirectVideo,
    DirectAudio,
    DirectImage,
    DirectFile,
    WebPage,
}

impl PlatformKind {
    pub fn label(self) -> &'static str {
        match self {
            PlatformKind::Instagram => "Instagram",
            PlatformKind::Pinterest => "Pinterest",
            PlatformKind::YouTube => "YouTube",
            PlatformKind::TikTok => "TikTok",
            PlatformKind::XTwitter => "X / Twitter",
            PlatformKind::Facebook => "Facebook",
            PlatformKind::Reddit => "Reddit",
            PlatformKind::Vimeo => "Vimeo",
            PlatformKind::Twitch => "Twitch",
            PlatformKind::Dailymotion => "Dailymotion",
            PlatformKind::SoundCloud => "SoundCloud",
            PlatformKind::Bilibili => "Bilibili",
            PlatformKind::Threads => "Threads",
            PlatformKind::Snapchat => "Snapchat",
            PlatformKind::HlsPlaylist => "HLS Stream",
            PlatformKind::DashManifest => "DASH Stream",
            PlatformKind::PlaylistFile => "Playlist",
            PlatformKind::DirectVideo => "Direct Video",
            PlatformKind::DirectAudio => "Direct Audio",
            PlatformKind::DirectImage => "Direct Image",
            PlatformKind::DirectFile => "Direct File",
            PlatformKind::WebPage => "Web Link",
        }
    }
}

#[derive(Clone, Copy, PartialEq, Eq, Debug, Default, Serialize, Deserialize)]
pub enum MediaAssetKind {
    #[default]
    Video,
    Image,
    Audio,
    File,
}

impl MediaAssetKind {
    pub fn label(self) -> &'static str {
        match self {
            MediaAssetKind::Video => "Video",
            MediaAssetKind::Image => "Image",
            MediaAssetKind::Audio => "Audio",
            MediaAssetKind::File => "File",
        }
    }
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct DetectedAsset {
    pub id: String,
    pub kind: MediaAssetKind,
    pub title: String,
    pub url: String,
    pub ext: String,
    pub mime_type: Option<String>,
    pub size_bytes: Option<u64>,
    pub width: Option<u32>,
    pub height: Option<u32>,
    pub thumbnail_url: Option<String>,
    pub source: String,
    pub http_headers: Vec<String>,
    pub selected: bool,
}

#[derive(Clone, Copy, PartialEq, Eq, Debug, Default, Serialize, Deserialize)]
pub enum DownloadMode {
    #[default]
    Video,
    AudioOnly,
}

impl DownloadMode {
    pub fn label(self) -> &'static str {
        match self {
            DownloadMode::Video => "Video",
            DownloadMode::AudioOnly => "Audio Only",
        }
    }
}

#[derive(Clone, Copy, PartialEq, Eq, Debug, Default, Serialize, Deserialize)]
pub enum DownloadQuality {
    #[default]
    Best,
    P2160,
    P1440,
    P1080,
    P720,
    P480,
    P360,
    AudioOnly,
}

impl DownloadQuality {
    pub const ALL: [DownloadQuality; 8] = [
        DownloadQuality::Best,
        DownloadQuality::P2160,
        DownloadQuality::P1440,
        DownloadQuality::P1080,
        DownloadQuality::P720,
        DownloadQuality::P480,
        DownloadQuality::P360,
        DownloadQuality::AudioOnly,
    ];

    pub const VIDEO_PRESETS: [DownloadQuality; 7] = [
        DownloadQuality::Best,
        DownloadQuality::P2160,
        DownloadQuality::P1440,
        DownloadQuality::P1080,
        DownloadQuality::P720,
        DownloadQuality::P480,
        DownloadQuality::P360,
    ];

    pub fn label(self) -> &'static str {
        match self {
            DownloadQuality::Best => "Best",
            DownloadQuality::P2160 => "4K",
            DownloadQuality::P1440 => "1440p",
            DownloadQuality::P1080 => "1080p",
            DownloadQuality::P720 => "720p",
            DownloadQuality::P480 => "480p",
            DownloadQuality::P360 => "360p",
            DownloadQuality::AudioOnly => "Audio",
        }
    }

    pub fn max_height(self) -> Option<u32> {
        match self {
            DownloadQuality::P2160 => Some(2160),
            DownloadQuality::P1440 => Some(1440),
            DownloadQuality::P1080 => Some(1080),
            DownloadQuality::P720 => Some(720),
            DownloadQuality::P480 => Some(480),
            DownloadQuality::P360 => Some(360),
            DownloadQuality::Best | DownloadQuality::AudioOnly => None,
        }
    }

    pub fn ytdlp_format_expr(self) -> &'static str {
        match self {
            DownloadQuality::Best => "bestvideo+bestaudio/best",
            DownloadQuality::P2160 => "bestvideo[height<=2160]+bestaudio/best[height<=2160]/best",
            DownloadQuality::P1440 => "bestvideo[height<=1440]+bestaudio/best[height<=1440]/best",
            DownloadQuality::P1080 => "bestvideo[height<=1080]+bestaudio/best[height<=1080]/best",
            DownloadQuality::P720 => "bestvideo[height<=720]+bestaudio/best[height<=720]/best",
            DownloadQuality::P480 => "bestvideo[height<=480]+bestaudio/best[height<=480]/best",
            DownloadQuality::P360 => "bestvideo[height<=360]+bestaudio/best[height<=360]/best",
            DownloadQuality::AudioOnly => "bestaudio/best",
        }
    }
}

#[derive(Clone, Copy, PartialEq, Eq, Debug, Default, Serialize, Deserialize)]
pub enum AudioQualityPreset {
    #[default]
    Best,
    K320,
    K192,
    K128,
    K64,
}

impl AudioQualityPreset {
    pub const ALL: [AudioQualityPreset; 5] = [
        AudioQualityPreset::Best,
        AudioQualityPreset::K320,
        AudioQualityPreset::K192,
        AudioQualityPreset::K128,
        AudioQualityPreset::K64,
    ];

    pub fn short_label(self) -> &'static str {
        match self {
            AudioQualityPreset::Best => "Best",
            AudioQualityPreset::K320 => "320 kbps",
            AudioQualityPreset::K192 => "192 kbps",
            AudioQualityPreset::K128 => "128 kbps",
            AudioQualityPreset::K64 => "64 kbps",
        }
    }

    pub fn subtitle(self) -> &'static str {
        match self {
            AudioQualityPreset::Best => "Max / Original",
            AudioQualityPreset::K320 => "High Studio",
            AudioQualityPreset::K192 => "Standard",
            AudioQualityPreset::K128 => "Compact",
            AudioQualityPreset::K64 => "Voice / Speech",
        }
    }

    pub fn bitrate_kbps(self) -> Option<u32> {
        match self {
            AudioQualityPreset::Best => None,
            AudioQualityPreset::K320 => Some(320),
            AudioQualityPreset::K192 => Some(192),
            AudioQualityPreset::K128 => Some(128),
            AudioQualityPreset::K64 => Some(64),
        }
    }
}

#[derive(Clone, Copy, PartialEq, Eq, Debug, Default, Serialize, Deserialize)]
pub enum AudioOutputFormat {
    #[default]
    M4a,
    Mp3,
    Opus,
    Flac,
}

impl AudioOutputFormat {
    pub const ALL: [AudioOutputFormat; 4] = [
        AudioOutputFormat::M4a,
        AudioOutputFormat::Mp3,
        AudioOutputFormat::Opus,
        AudioOutputFormat::Flac,
    ];

    pub fn label(self) -> &'static str {
        match self {
            AudioOutputFormat::M4a => "M4A",
            AudioOutputFormat::Mp3 => "MP3",
            AudioOutputFormat::Opus => "Opus",
            AudioOutputFormat::Flac => "FLAC",
        }
    }

    pub fn ext(self) -> &'static str {
        match self {
            AudioOutputFormat::M4a => "m4a",
            AudioOutputFormat::Mp3 => "mp3",
            AudioOutputFormat::Opus => "opus",
            AudioOutputFormat::Flac => "flac",
        }
    }
}

#[derive(Clone, Copy, PartialEq, Eq, Debug, Default, Serialize, Deserialize)]
pub enum VideoOutputFormat {
    #[default]
    Mp4,
    Mkv,
    Webm,
}

impl VideoOutputFormat {
    pub const ALL: [VideoOutputFormat; 3] = [
        VideoOutputFormat::Mp4,
        VideoOutputFormat::Mkv,
        VideoOutputFormat::Webm,
    ];

    pub fn label(self) -> &'static str {
        match self {
            VideoOutputFormat::Mp4 => "MP4",
            VideoOutputFormat::Mkv => "MKV",
            VideoOutputFormat::Webm => "WEBM",
        }
    }

    pub fn ext(self) -> &'static str {
        match self {
            VideoOutputFormat::Mp4 => "mp4",
            VideoOutputFormat::Mkv => "mkv",
            VideoOutputFormat::Webm => "webm",
        }
    }
}

#[derive(Clone, Debug, PartialEq)]
pub struct VideoQualityOption {
    pub id: String,
    pub label: String,
    pub width: Option<u32>,
    pub height: Option<u32>,
    pub fps: Option<u32>,
    pub bitrate_kbps: Option<u32>,
    pub codec: Option<String>,
    pub ext: String,
    pub file_size_bytes: Option<u64>,
    pub stream_url: String,
    pub audio_stream_url: Option<String>,
    pub requires_muxing: bool,
    pub is_ytdlp_format_id: bool,
    pub http_headers: Vec<String>,
}

impl VideoQualityOption {
    pub fn detail_badge(&self) -> String {
        let mut parts = Vec::new();
        if let Some(c) = &self.codec {
            if !c.is_empty() {
                parts.push(c.clone());
            }
        }
        if let Some(fps) = self.fps {
            if fps > 30 {
                parts.push(format!("{fps}fps"));
            }
        }
        if let Some(br) = self.bitrate_kbps {
            if br > 0 {
                parts.push(format!("{br} kbps"));
            }
        }
        if let Some(sz) = self.file_size_bytes {
            if sz > 0 {
                parts.push(format_compact_bytes(sz));
            }
        }
        parts.push(self.ext.to_ascii_uppercase());
        parts.join(" · ")
    }
}

#[derive(Clone, Debug, PartialEq)]
pub struct AudioQualityOption {
    pub id: String,
    pub label: String,
    pub bitrate_kbps: Option<u32>,
    pub codec: Option<String>,
    pub ext: String,
    pub file_size_bytes: Option<u64>,
    pub stream_url: Option<String>,
    pub language: Option<String>,
    pub is_ytdlp_format_id: bool,
    pub http_headers: Vec<String>,
}

impl AudioQualityOption {
    pub fn detail_badge(&self) -> String {
        let mut parts = Vec::new();
        if let Some(c) = &self.codec {
            if !c.is_empty() {
                parts.push(c.clone());
            }
        }
        if let Some(br) = self.bitrate_kbps {
            if br > 0 {
                parts.push(format!("{br} kbps"));
            }
        }
        if let Some(lang) = &self.language {
            if !lang.is_empty() {
                parts.push(lang.to_ascii_uppercase());
            }
        }
        if let Some(sz) = self.file_size_bytes {
            if sz > 0 {
                parts.push(format_compact_bytes(sz));
            }
        }
        parts.join(" · ")
    }
}

#[derive(Clone, Debug, PartialEq)]
pub struct DetectedPlaylistEntry {
    pub title: String,
    pub url: String,
    pub duration_s: Option<f64>,
    pub quality_label: Option<String>,
    pub selected: bool,
    pub thumbnail_url: Option<String>,
    pub author: Option<String>,
}

#[derive(Clone, Debug)]
pub struct UrlInspectionResult {
    pub source_url: String,
    pub platform: PlatformKind,
    pub title: String,
    pub is_playlist: bool,
    pub direct_media_url: Option<String>,
    pub entries: Vec<DetectedPlaylistEntry>,
    pub note: Option<String>,
    pub author: Option<String>,
    pub duration_s: Option<f64>,
    pub thumbnail_url: Option<String>,
    pub preview_audio_url: Option<String>,
    pub http_headers: Vec<String>,
    pub video_qualities: Vec<VideoQualityOption>,
    pub audio_qualities: Vec<AudioQualityOption>,
    pub extractor_badge: String,
    pub detected_assets: Vec<DetectedAsset>,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub enum DownloadStatus {
    Queued,
    Resolving,
    Downloading,
    Processing,
    Completed,
    Failed(String),
    Cancelled,
}

#[derive(Clone, Debug)]
pub struct DownloadJob {
    pub id: String,
    pub url: String,
    pub title: String,
    pub platform: PlatformKind,
    pub quality: DownloadQuality,
    pub status: DownloadStatus,
    pub progress: f32,
    pub speed_text: String,
    pub output_path: Option<PathBuf>,
    pub cancel: Arc<AtomicBool>,
    pub mode: DownloadMode,
    pub quality_summary: String,
    pub is_audio: bool,
    pub asset_kind: MediaAssetKind,
}

pub enum DownloadEvent {
    Progress {
        id: String,
        progress: f32,
        speed_text: String,
        status: DownloadStatus,
        title: Option<String>,
    },
    Finished {
        id: String,
        result: Result<PathBuf, String>,
    },
}

pub fn format_compact_bytes(bytes: u64) -> String {
    if bytes == 0 {
        return String::new();
    }
    let kb = bytes as f64 / 1024.0;
    if kb < 1024.0 {
        return format!("{kb:.0} KB");
    }
    let mb = kb / 1024.0;
    if mb < 1024.0 {
        return format!("{mb:.1} MB");
    }
    format!("{:.2} GB", mb / 1024.0)
}

pub fn default_downloads_dir() -> PathBuf {
    let base = std::env::var_os("USERPROFILE")
        .or_else(|| std::env::var_os("HOME"))
        .map(PathBuf::from)
        .unwrap_or_else(std::env::temp_dir);
    let videos = base.join("Videos").join("GX Downloads");
    if base.join("Videos").is_dir() {
        videos
    } else {
        base.join("Downloads").join("GX Downloads")
    }
}

pub fn extract_first_http_url(raw: &str) -> Option<String> {
    let low = raw.to_ascii_lowercase();
    let idx = low.find("https://").or_else(|| low.find("http://"))?;
    let slice = &raw[idx..];
    let end = slice
        .find(|c: char| c.is_whitespace() || matches!(c, '<' | '>' | '"' | '\'' | ')' | ']'))
        .unwrap_or(slice.len());
    let cleaned = slice[..end].trim_end_matches(['.', ',', ';', '!', '?']);
    if looks_like_http_url(cleaned) {
        Some(cleaned.to_string())
    } else {
        None
    }
}

pub fn normalize_input_url(raw: &str) -> Option<String> {
    let trimmed = raw.trim();
    if looks_like_http_url(trimmed) && !trimmed.chars().any(|c| c.is_whitespace()) {
        return Some(trimmed.to_string());
    }
    extract_first_http_url(trimmed)
}

pub fn read_clipboard_text() -> Option<String> {
    #[cfg(windows)]
    {
        use windows::Win32::Foundation::HGLOBAL;
        use windows::Win32::System::DataExchange::{
            CloseClipboard, GetClipboardData, OpenClipboard,
        };
        use windows::Win32::System::Memory::{GlobalLock, GlobalUnlock};

        unsafe {
            if OpenClipboard(None).is_err() {
                return None;
            }
            let result = (|| {
                let handle = GetClipboardData(13 /* CF_UNICODETEXT */).ok()?;
                let hglobal = HGLOBAL(handle.0);
                let ptr = GlobalLock(hglobal) as *const u16;
                if ptr.is_null() {
                    return None;
                }
                let mut len = 0usize;
                while len < 8192 && *ptr.add(len) != 0 {
                    len += 1;
                }
                let slice = std::slice::from_raw_parts(ptr, len);
                let s = String::from_utf16_lossy(slice);
                let _ = GlobalUnlock(hglobal);
                Some(s)
            })();
            let _ = CloseClipboard();
            result
        }
    }
    #[cfg(not(windows))]
    {
        None
    }
}

pub fn fetch_thumbnail_bytes(url: &str, user_agent: &str, headers: &[String]) -> Option<Vec<u8>> {
    let mut req = ureq::get(url)
        .set("User-Agent", user_agent)
        .timeout(std::time::Duration::from_secs(10));
    for h in headers {
        if let Some((k, v)) = h.split_once(':') {
            let kt = k.trim();
            if !kt.eq_ignore_ascii_case("user-agent") {
                req = req.set(kt, v.trim());
            }
        }
    }
    let resp = req.call().ok()?;
    let mut buf = Vec::new();
    resp.into_reader()
        .take(8 * 1024 * 1024)
        .read_to_end(&mut buf)
        .ok()?;
    if buf.is_empty() {
        None
    } else {
        Some(buf)
    }
}

const IMAGE_EXTS: &[&str] = &[
    ".jpg", ".jpeg", ".png", ".webp", ".gif", ".avif", ".svg", ".bmp", ".ico", ".heic", ".heif",
    ".tiff", ".tif", ".jfif",
];
const VIDEO_EXTS: &[&str] = &[
    ".mp4", ".mkv", ".webm", ".mov", ".ts", ".m4v", ".avi", ".flv", ".3gp", ".ogv", ".m3u8", ".mpd",
];
const AUDIO_EXTS: &[&str] = &[
    ".mp3", ".m4a", ".aac", ".opus", ".ogg", ".flac", ".wav", ".weba",
];
const FILE_EXTS: &[&str] = &[
    ".pdf", ".zip", ".rar", ".7z", ".tar", ".gz", ".bz2", ".xz", ".tgz", ".apk", ".ipa", ".exe",
    ".msi", ".dmg", ".deb", ".rpm", ".iso", ".doc", ".docx", ".xls", ".xlsx", ".ppt", ".pptx",
    ".odt", ".ods", ".csv", ".json", ".xml", ".txt", ".md", ".epub", ".mobi", ".srt", ".vtt",
    ".ass", ".ssa", ".torrent", ".wasm", ".bin",
];

pub fn url_path_lower(raw: &str) -> String {
    raw.trim()
        .split(['?', '#'])
        .next()
        .unwrap_or("")
        .to_ascii_lowercase()
}

pub fn url_ext_lower(raw: &str) -> String {
    let p = url_path_lower(raw);
    let last_seg = p.rsplit('/').next().unwrap_or("");
    if let Some((_, ext)) = last_seg.rsplit_once('.') {
        let clean: String = ext
            .chars()
            .take_while(|c| c.is_ascii_alphanumeric())
            .collect();
        if !clean.is_empty() && clean.len() <= 8 {
            return clean;
        }
    }
    String::new()
}

fn is_image_url_path(no_query_lower: &str) -> bool {
    IMAGE_EXTS.iter().any(|e| no_query_lower.ends_with(e))
}

fn is_file_url_path(no_query_lower: &str) -> bool {
    FILE_EXTS.iter().any(|e| no_query_lower.ends_with(e))
}

pub fn classify_asset_kind_from_url(
    url: &str,
    content_type: Option<&str>,
) -> Option<MediaAssetKind> {
    if let Some(ct) = content_type {
        let ct_low = ct.to_ascii_lowercase();
        if ct_low.starts_with("image/") {
            return Some(MediaAssetKind::Image);
        }
        if ct_low.starts_with("video/") || ct_low.contains("mpegurl") || ct_low.contains("dash+xml")
        {
            return Some(MediaAssetKind::Video);
        }
        if ct_low.starts_with("audio/") {
            return Some(MediaAssetKind::Audio);
        }
        if ct_low.starts_with("application/pdf")
            || ct_low.contains("zip")
            || ct_low.contains("octet-stream")
            || ct_low.contains("msword")
            || ct_low.contains("officedocument")
            || ct_low.contains("vnd.android.package-archive")
            || ct_low.starts_with("text/csv")
        {
            return Some(MediaAssetKind::File);
        }
    }
    let no_query = url_path_lower(url);
    if VIDEO_EXTS.iter().any(|e| no_query.ends_with(e)) {
        return Some(MediaAssetKind::Video);
    }
    if is_image_url_path(&no_query) {
        return Some(MediaAssetKind::Image);
    }
    if AUDIO_EXTS.iter().any(|e| no_query.ends_with(e)) {
        return Some(MediaAssetKind::Audio);
    }
    if is_file_url_path(&no_query) {
        return Some(MediaAssetKind::File);
    }
    // Check query param hints like `?format=jpg` or `?mime=image/png`
    let low = url.to_ascii_lowercase();
    if low.contains("format=jpg")
        || low.contains("format=jpeg")
        || low.contains("format=png")
        || low.contains("format=webp")
        || low.contains("format=gif")
    {
        return Some(MediaAssetKind::Image);
    }
    None
}

fn title_from_url(url: &str, fallback: &str) -> String {
    url.rsplit('/')
        .next()
        .and_then(|s| s.split(['?', '#']).next())
        .filter(|s| !s.is_empty())
        .unwrap_or(fallback)
        .to_string()
}

pub fn classify_url(raw: &str) -> PlatformKind {
    let low = raw.trim().to_ascii_lowercase();
    let no_query = low.split(['?', '#']).next().unwrap_or(&low);
    if no_query.ends_with(".m3u8") {
        return PlatformKind::HlsPlaylist;
    }
    if no_query.ends_with(".mpd") {
        return PlatformKind::DashManifest;
    }
    if no_query.ends_with(".m3u") || no_query.ends_with(".pls") || no_query.ends_with(".xspf") {
        return PlatformKind::PlaylistFile;
    }
    if no_query.ends_with(".mp4")
        || no_query.ends_with(".mkv")
        || no_query.ends_with(".webm")
        || no_query.ends_with(".mov")
        || no_query.ends_with(".ts")
        || no_query.ends_with(".m4v")
        || no_query.ends_with(".avi")
        || no_query.ends_with(".flv")
    {
        return PlatformKind::DirectVideo;
    }
    if no_query.ends_with(".mp3")
        || no_query.ends_with(".m4a")
        || no_query.ends_with(".aac")
        || no_query.ends_with(".opus")
        || no_query.ends_with(".ogg")
        || no_query.ends_with(".flac")
        || no_query.ends_with(".wav")
    {
        return PlatformKind::DirectAudio;
    }
    if is_image_url_path(no_query) {
        return PlatformKind::DirectImage;
    }
    if is_file_url_path(no_query) {
        return PlatformKind::DirectFile;
    }
    if low.contains("instagram.com")
        || low.contains("instagr.am")
        || low.contains("cdninstagram.com")
        || low.contains("ddinstagram.com")
    {
        return PlatformKind::Instagram;
    }
    if low.contains("pinterest.") || low.contains("pin.it") || low.contains("pinimg.com") {
        return PlatformKind::Pinterest;
    }
    if low.contains("youtube.com")
        || low.contains("youtu.be")
        || low.contains("youtube-nocookie.com")
    {
        return PlatformKind::YouTube;
    }
    if low.contains("tiktok.com") {
        return PlatformKind::TikTok;
    }
    if low.contains("twitter.com")
        || low.contains("x.com")
        || low.contains("t.co/")
        || low.contains("fxtwitter.com")
        || low.contains("vxtwitter.com")
    {
        return PlatformKind::XTwitter;
    }
    if low.contains("facebook.com") || low.contains("fb.watch") || low.contains("fb.com") {
        return PlatformKind::Facebook;
    }
    if low.contains("reddit.com") || low.contains("redd.it") || low.contains("v.redd.it") {
        return PlatformKind::Reddit;
    }
    if low.contains("vimeo.com") {
        return PlatformKind::Vimeo;
    }
    if low.contains("twitch.tv") {
        return PlatformKind::Twitch;
    }
    if low.contains("dailymotion.com") || low.contains("dai.ly") {
        return PlatformKind::Dailymotion;
    }
    if low.contains("soundcloud.com") {
        return PlatformKind::SoundCloud;
    }
    if low.contains("bilibili.com") || low.contains("b23.tv") {
        return PlatformKind::Bilibili;
    }
    if low.contains("threads.net") || low.contains("threads.com") {
        return PlatformKind::Threads;
    }
    if low.contains("snapchat.com") {
        return PlatformKind::Snapchat;
    }
    PlatformKind::WebPage
}

pub fn is_probable_playlist_url(raw: &str) -> bool {
    let low = raw.trim().to_ascii_lowercase();
    let no_query = low.split(['?', '#']).next().unwrap_or(&low);
    no_query.ends_with(".m3u")
        || no_query.ends_with(".m3u8")
        || no_query.ends_with(".mpd")
        || no_query.ends_with(".pls")
        || no_query.ends_with(".xspf")
        || low.contains("list=")
        || low.contains("/playlist")
        || low.contains("/album/")
        || low.contains("/sets/")
}

pub fn looks_like_http_url(raw: &str) -> bool {
    let t = raw.trim().to_ascii_lowercase();
    t.starts_with("http://") || t.starts_with("https://")
}

pub fn find_js_runtime_arg() -> Option<String> {
    let candidates: &[(&str, &str)] = if cfg!(windows) {
        &[
            ("deno", "deno.exe"),
            ("node", "node.exe"),
            ("bun", "bun.exe"),
        ]
    } else {
        &[("deno", "deno"), ("node", "node"), ("bun", "bun")]
    };
    let path_var = std::env::var_os("PATH")?;
    for (runtime, bin) in candidates {
        for dir in std::env::split_paths(&path_var) {
            if dir.join(bin).is_file() {
                return Some(runtime.to_string());
            }
        }
    }
    None
}

pub fn find_yt_dlp() -> Option<PathBuf> {
    if let Ok(exe) = std::env::current_exe() {
        if let Some(dir) = exe.parent() {
            for cand in [
                dir.join("yt-dlp.exe"),
                dir.join("tools").join("yt-dlp.exe"),
                dir.join("yt-dlp"),
            ] {
                if cand.is_file() {
                    return Some(cand);
                }
            }
        }
    }
    if let Ok(path_var) = std::env::var("PATH") {
        let sep = if cfg!(windows) { ';' } else { ':' };
        let names: &[&str] = if cfg!(windows) {
            &["yt-dlp.exe", "yt-dlp.cmd", "yt-dlp"]
        } else {
            &["yt-dlp"]
        };
        for dir in path_var.split(sep) {
            for name in names {
                let p = Path::new(dir).join(name);
                if p.is_file() {
                    return Some(p);
                }
            }
        }
    }
    None
}

fn resolve_relative_url(base: &str, rel: &str) -> String {
    let r = rel.trim();
    if r.starts_with("http://") || r.starts_with("https://") {
        return r.to_string();
    }
    if r.starts_with("//") {
        let scheme = base.split("://").next().unwrap_or("https");
        return format!("{scheme}:{r}");
    }
    if r.starts_with('/') {
        if let Some(idx) = base.find("://") {
            let after_scheme = &base[idx + 3..];
            let host_end = after_scheme.find('/').unwrap_or(after_scheme.len());
            return format!("{}{}{}", &base[..idx + 3], &after_scheme[..host_end], r);
        }
    }
    if let Some(slash) = base.rfind('/') {
        if slash > base.find("://").map(|i| i + 2).unwrap_or(0) {
            return format!("{}/{}", &base[..slash], r);
        }
    }
    r.to_string()
}

pub fn friendly_codec_label(raw: &str) -> String {
    let low = raw.to_ascii_lowercase();
    if low.contains("av01") || low.contains("av1") {
        "AV1".into()
    } else if low.contains("hev1")
        || low.contains("hvc1")
        || low.contains("hevc")
        || low.contains("h265")
    {
        "HEVC".into()
    } else if low.contains("avc1") || low.contains("h264") {
        "H.264".into()
    } else if low.contains("vp9") || low.contains("vp09") {
        "VP9".into()
    } else if low.contains("mp4a") || low.contains("aac") {
        "AAC".into()
    } else if low.contains("opus") {
        "Opus".into()
    } else if low.contains("mp3") {
        "MP3".into()
    } else if low.contains("flac") {
        "FLAC".into()
    } else {
        raw.split('.')
            .next()
            .unwrap_or(raw)
            .to_ascii_uppercase()
            .chars()
            .take(10)
            .collect()
    }
}

pub fn parse_m3u_or_hls(base_url: &str, body: &str) -> Vec<DetectedPlaylistEntry> {
    let mut entries = Vec::new();
    let mut pending_title: Option<String> = None;
    let mut pending_dur: Option<f64> = None;
    let mut pending_quality: Option<String> = None;

    for raw_line in body.lines() {
        let line = raw_line.trim();
        if line.is_empty() {
            continue;
        }
        if let Some(rest) = line.strip_prefix("#EXTINF:") {
            let (dur_part, title_part) = rest.split_once(',').unwrap_or((rest, ""));
            let dur_val = dur_part
                .split_whitespace()
                .next()
                .and_then(|d| d.parse::<f64>().ok())
                .filter(|&d| d > 0.0);
            pending_dur = dur_val;
            let clean_title = title_part.trim();
            if !clean_title.is_empty() {
                pending_title = Some(clean_title.to_string());
            }
            continue;
        }
        if let Some(rest) = line.strip_prefix("#EXT-X-STREAM-INF:") {
            let mut res_tag = None;
            let mut bw_tag = None;
            for part in rest.split(',') {
                let p = part.trim();
                if let Some(r) = p.strip_prefix("RESOLUTION=") {
                    res_tag = Some(r.trim().to_string());
                } else if let Some(b) = p.strip_prefix("BANDWIDTH=") {
                    if let Ok(bps) = b.trim().parse::<u64>() {
                        bw_tag = Some(format!("{} kbps", bps / 1000));
                    }
                }
            }
            pending_quality = res_tag.or(bw_tag);
            continue;
        }
        if line.starts_with('#') {
            continue;
        }
        let resolved = resolve_relative_url(base_url, line);
        let fallback_title = pending_quality
            .as_ref()
            .map(|q| format!("Stream ({q})"))
            .unwrap_or_else(|| {
                resolved
                    .rsplit('/')
                    .next()
                    .and_then(|s| s.split('?').next())
                    .filter(|s| !s.is_empty())
                    .unwrap_or("Stream Item")
                    .to_string()
            });
        entries.push(DetectedPlaylistEntry {
            title: pending_title.take().unwrap_or(fallback_title),
            url: resolved,
            duration_s: pending_dur.take(),
            quality_label: pending_quality.take(),
            selected: true,
            thumbnail_url: None,
            author: None,
        });
        if entries.len() >= 250 {
            break;
        }
    }
    entries
}

fn extract_hls_attr(attrs: &str, key: &str) -> Option<String> {
    let key_eq_q = format!("{key}=\"");
    if let Some(i) = attrs.find(&key_eq_q) {
        let s = i + key_eq_q.len();
        if let Some(e) = attrs[s..].find('"') {
            return Some(attrs[s..s + e].to_string());
        }
    }
    let key_eq = format!("{key}=");
    if let Some(i) = attrs.find(&key_eq) {
        let s = i + key_eq.len();
        let e = attrs[s..].find(',').unwrap_or(attrs[s..].len());
        return Some(attrs[s..s + e].trim().to_string());
    }
    None
}

pub fn parse_hls_master_detailed(
    base_url: &str,
    body: &str,
) -> (Vec<VideoQualityOption>, Vec<AudioQualityOption>) {
    let mut video_qualities = Vec::new();
    let mut audio_qualities = Vec::new();
    let mut audio_by_group: std::collections::HashMap<String, String> =
        std::collections::HashMap::new();

    let mut pending_res: Option<(u32, u32)> = None;
    let mut pending_bw_kbps: Option<u32> = None;
    let mut pending_fps: Option<u32> = None;
    let mut pending_codec: Option<String> = None;
    let mut pending_audio_group: Option<String> = None;

    for raw_line in body.lines() {
        let line = raw_line.trim();
        if let Some(attrs) = line.strip_prefix("#EXT-X-MEDIA:") {
            if extract_hls_attr(attrs, "TYPE").is_some_and(|t| t.eq_ignore_ascii_case("AUDIO")) {
                if let Some(uri) = extract_hls_attr(attrs, "URI") {
                    let resolved = resolve_relative_url(base_url, &uri);
                    let group = extract_hls_attr(attrs, "GROUP-ID").unwrap_or_default();
                    let name =
                        extract_hls_attr(attrs, "NAME").unwrap_or_else(|| "Audio Track".into());
                    let lang = extract_hls_attr(attrs, "LANGUAGE");
                    if !group.is_empty() && !audio_by_group.contains_key(&group) {
                        audio_by_group.insert(group, resolved.clone());
                    }
                    let label = match &lang {
                        Some(l) if !name.to_ascii_lowercase().contains(&l.to_ascii_lowercase()) => {
                            format!("{name} ({l})")
                        }
                        _ => name,
                    };
                    audio_qualities.push(AudioQualityOption {
                        id: format!("hls_a_{}", audio_qualities.len()),
                        label,
                        bitrate_kbps: None,
                        codec: Some("AAC".into()),
                        ext: "m4a".into(),
                        file_size_bytes: None,
                        stream_url: Some(resolved),
                        language: lang,
                        is_ytdlp_format_id: false,
                        http_headers: Vec::new(),
                    });
                }
            }
            continue;
        }
        if let Some(attrs) = line.strip_prefix("#EXT-X-STREAM-INF:") {
            pending_res = extract_hls_attr(attrs, "RESOLUTION").and_then(|r| {
                let (w, h) = r.split_once('x')?;
                Some((w.trim().parse().ok()?, h.trim().parse().ok()?))
            });
            pending_bw_kbps = extract_hls_attr(attrs, "BANDWIDTH")
                .and_then(|b| b.parse::<u64>().ok())
                .map(|bps| (bps / 1000) as u32);
            pending_fps = extract_hls_attr(attrs, "FRAME-RATE")
                .and_then(|f| f.parse::<f64>().ok())
                .map(|f| f.round() as u32);
            pending_codec = extract_hls_attr(attrs, "CODECS").map(|c| friendly_codec_label(&c));
            pending_audio_group = extract_hls_attr(attrs, "AUDIO");
            continue;
        }
        if line.starts_with('#') || line.is_empty() {
            continue;
        }
        if pending_res.is_some() || pending_bw_kbps.is_some() {
            let resolved = resolve_relative_url(base_url, line);
            let h = pending_res.map(|(_, h)| h);
            let w = pending_res.map(|(w, _)| w);
            let label = match (h, pending_bw_kbps) {
                (Some(hh), _) if hh >= 2160 => format!("4K ({hh}p)"),
                (Some(hh), _) => format!("{hh}p"),
                (None, Some(bw)) => format!("{bw} kbps"),
                _ => format!("Stream {}", video_qualities.len() + 1),
            };
            let paired_audio = pending_audio_group
                .take()
                .and_then(|g| audio_by_group.get(&g).cloned());
            video_qualities.push(VideoQualityOption {
                id: format!(
                    "hls_{}",
                    h.or(pending_bw_kbps)
                        .unwrap_or(video_qualities.len() as u32)
                ),
                label,
                width: w,
                height: h,
                fps: pending_fps.take(),
                bitrate_kbps: pending_bw_kbps.take(),
                codec: pending_codec.take().or_else(|| Some("HLS".into())),
                ext: "mp4".into(),
                file_size_bytes: None,
                stream_url: resolved,
                requires_muxing: paired_audio.is_some(),
                audio_stream_url: paired_audio,
                is_ytdlp_format_id: false,
                http_headers: Vec::new(),
            });
            pending_res = None;
        }
    }
    video_qualities.sort_by_key(|v| {
        std::cmp::Reverse(
            v.height.unwrap_or(0) as u64 * 100_000 + v.bitrate_kbps.unwrap_or(0) as u64,
        )
    });
    (video_qualities, audio_qualities)
}

pub fn parse_pls_playlist(base_url: &str, body: &str) -> Vec<DetectedPlaylistEntry> {
    let mut files: std::collections::BTreeMap<usize, String> = std::collections::BTreeMap::new();
    let mut titles: std::collections::BTreeMap<usize, String> = std::collections::BTreeMap::new();
    for line in body.lines() {
        let l = line.trim();
        if let Some((k, v)) = l.split_once('=') {
            let kl = k.trim().to_ascii_lowercase();
            if let Some(num_str) = kl.strip_prefix("file") {
                if let Ok(n) = num_str.parse::<usize>() {
                    files.insert(n, resolve_relative_url(base_url, v.trim()));
                }
            } else if let Some(num_str) = kl.strip_prefix("title") {
                if let Ok(n) = num_str.parse::<usize>() {
                    titles.insert(n, v.trim().to_string());
                }
            }
        }
    }
    files
        .into_iter()
        .map(|(n, url)| DetectedPlaylistEntry {
            title: titles.remove(&n).unwrap_or_else(|| format!("Track {n}")),
            url,
            duration_s: None,
            quality_label: None,
            selected: true,
            thumbnail_url: None,
            author: None,
        })
        .collect()
}

pub fn parse_xspf_playlist(base_url: &str, body: &str) -> Vec<DetectedPlaylistEntry> {
    let mut entries = Vec::new();
    let mut pos = 0usize;
    while let Some(loc_start) = body[pos..].find("<location>") {
        let abs_start = pos + loc_start + "<location>".len();
        let Some(loc_end) = body[abs_start..].find("</location>") else {
            break;
        };
        let raw_url = html_unescape(body[abs_start..abs_start + loc_end].trim());
        let resolved = resolve_relative_url(base_url, &raw_url);
        let track_slice_start = body[..abs_start].rfind("<track>").unwrap_or(pos);
        let track_slice = &body[track_slice_start..(abs_start + loc_end).min(body.len())];
        let title = extract_xml_tag(track_slice, "title")
            .map(|t| html_unescape(&t))
            .unwrap_or_else(|| format!("Track {}", entries.len() + 1));
        entries.push(DetectedPlaylistEntry {
            title,
            url: resolved,
            duration_s: None,
            quality_label: None,
            selected: true,
            thumbnail_url: None,
            author: None,
        });
        pos = abs_start + loc_end + "</location>".len();
    }
    entries
}

pub fn parse_mpd_variants(base_url: &str, body: &str) -> Vec<DetectedPlaylistEntry> {
    let mut entries = Vec::new();
    let mut pos = 0usize;
    while let Some(rep_idx) = body[pos..].find("<Representation") {
        let start = pos + rep_idx;
        let Some(tag_end) = body[start..].find('>') else {
            break;
        };
        let attrs = &body[start..start + tag_end];
        let width = extract_attr(attrs, "width");
        let height = extract_attr(attrs, "height");
        let bw = extract_attr(attrs, "bandwidth")
            .and_then(|b| b.parse::<u64>().ok())
            .map(|b| format!("{} kbps", b / 1000));
        let mime = extract_attr(attrs, "mimeType").unwrap_or_default();
        if mime.starts_with("video") || height.is_some() {
            let quality = match (width, height) {
                (Some(w), Some(h)) => Some(format!("{w}x{h}")),
                (None, Some(h)) => Some(format!("{h}p")),
                _ => bw.clone(),
            };
            let title = quality
                .as_ref()
                .map(|q| format!("DASH Video ({q})"))
                .unwrap_or_else(|| "DASH Stream".to_string());
            entries.push(DetectedPlaylistEntry {
                title,
                url: base_url.to_string(),
                duration_s: None,
                quality_label: quality,
                selected: true,
                thumbnail_url: None,
                author: None,
            });
        }
        pos = start + tag_end + 1;
    }
    entries
}

pub fn parse_mpd_detailed(
    base_url: &str,
    body: &str,
) -> (Vec<VideoQualityOption>, Vec<AudioQualityOption>) {
    let mut video_qualities = Vec::new();
    let mut audio_qualities = Vec::new();
    let mut pos = 0usize;
    while let Some(set_idx) = body[pos..].find("<AdaptationSet") {
        let set_start = pos + set_idx;
        let Some(set_tag_end) = body[set_start..].find('>') else {
            break;
        };
        let set_attrs = &body[set_start..set_start + set_tag_end];
        let set_end = body[set_start..]
            .find("</AdaptationSet>")
            .map(|e| set_start + e)
            .unwrap_or(body.len());
        let set_body = &body[set_start..set_end];
        let set_mime = extract_attr(set_attrs, "mimeType").unwrap_or_default();
        let set_ct = extract_attr(set_attrs, "contentType").unwrap_or_default();
        let set_lang = extract_attr(set_attrs, "lang");

        let mut rpos = 0usize;
        while let Some(rep_idx) = set_body[rpos..].find("<Representation") {
            let rstart = rpos + rep_idx;
            let Some(rtag_end) = set_body[rstart..].find('>') else {
                break;
            };
            let rattrs = &set_body[rstart..rstart + rtag_end];
            let rep_end = set_body[rstart..]
                .find("</Representation>")
                .map(|e| rstart + e)
                .unwrap_or(rstart + rtag_end + 1);
            let rinner = &set_body[rstart..rep_end];
            let rmime = extract_attr(rattrs, "mimeType").unwrap_or_else(|| set_mime.clone());
            let codecs = extract_attr(rattrs, "codecs");
            let bw_kbps = extract_attr(rattrs, "bandwidth")
                .and_then(|b| b.parse::<u64>().ok())
                .map(|b| (b / 1000) as u32);
            let w = extract_attr(rattrs, "width").and_then(|v| v.parse::<u32>().ok());
            let h = extract_attr(rattrs, "height").and_then(|v| v.parse::<u32>().ok());
            let rep_url = extract_xml_tag(rinner, "BaseURL")
                .map(|u| resolve_relative_url(base_url, &html_unescape(&u)))
                .unwrap_or_else(|| base_url.to_string());

            let is_audio = rmime.starts_with("audio") || set_ct.eq_ignore_ascii_case("audio");
            let is_video =
                rmime.starts_with("video") || set_ct.eq_ignore_ascii_case("video") || h.is_some();
            if is_audio {
                let cname = codecs
                    .as_deref()
                    .map(friendly_codec_label)
                    .unwrap_or_else(|| "AAC".into());
                let lbl = match bw_kbps {
                    Some(b) => format!("{cname} · {b} kbps"),
                    None => cname.clone(),
                };
                audio_qualities.push(AudioQualityOption {
                    id: format!("dash_a_{}", audio_qualities.len()),
                    label: lbl,
                    bitrate_kbps: bw_kbps,
                    codec: Some(cname),
                    ext: if rmime.contains("webm") {
                        "webm".into()
                    } else {
                        "m4a".into()
                    },
                    file_size_bytes: None,
                    stream_url: Some(rep_url),
                    language: set_lang.clone(),
                    is_ytdlp_format_id: false,
                    http_headers: Vec::new(),
                });
            } else if is_video {
                let lbl = match (h, bw_kbps) {
                    (Some(hh), _) if hh >= 2160 => format!("4K ({hh}p)"),
                    (Some(hh), _) => format!("{hh}p"),
                    (None, Some(b)) => format!("{b} kbps"),
                    _ => "DASH".into(),
                };
                video_qualities.push(VideoQualityOption {
                    id: format!("dash_v_{}", video_qualities.len()),
                    label: lbl,
                    width: w,
                    height: h,
                    fps: None,
                    bitrate_kbps: bw_kbps,
                    codec: codecs.as_deref().map(friendly_codec_label),
                    ext: if rmime.contains("webm") {
                        "webm".into()
                    } else {
                        "mp4".into()
                    },
                    file_size_bytes: None,
                    stream_url: rep_url,
                    audio_stream_url: None,
                    requires_muxing: false,
                    is_ytdlp_format_id: false,
                    http_headers: Vec::new(),
                });
            }
            rpos = rep_end.max(rstart + rtag_end + 1);
        }
        pos = set_end.max(set_start + set_tag_end + 1);
    }
    audio_qualities.sort_by_key(|a| std::cmp::Reverse(a.bitrate_kbps.unwrap_or(0)));
    let best_audio = audio_qualities.first().and_then(|a| a.stream_url.clone());
    if let Some(aurl) = best_audio {
        for v in &mut video_qualities {
            if v.stream_url != base_url && v.stream_url != aurl {
                v.audio_stream_url = Some(aurl.clone());
                v.requires_muxing = true;
            }
        }
    }
    video_qualities.sort_by_key(|v| {
        std::cmp::Reverse(
            v.height.unwrap_or(0) as u64 * 100_000 + v.bitrate_kbps.unwrap_or(0) as u64,
        )
    });
    (video_qualities, audio_qualities)
}

fn extract_xml_tag(slice: &str, tag: &str) -> Option<String> {
    let open = format!("<{tag}>");
    let close = format!("</{tag}>");
    let s = slice.find(&open)? + open.len();
    let e = slice[s..].find(&close)?;
    Some(slice[s..s + e].trim().to_string())
}

fn extract_attr(attrs: &str, key: &str) -> Option<String> {
    let low = attrs.to_ascii_lowercase();
    let key_low = key.to_ascii_lowercase();
    for quote in ['"', '\''] {
        let pat = format!("{key_low}={quote}");
        if let Some(rel) = low.find(&pat) {
            let s = rel + pat.len();
            if let Some(e) = attrs[s..].find(quote) {
                return Some(attrs[s..s + e].to_string());
            }
        }
    }
    None
}

fn html_unescape(raw: &str) -> String {
    raw.replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&#x27;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("\\u0026", "&")
        .replace("\\u002F", "/")
        .replace("\\/", "/")
}

pub fn extract_html_video_candidates(base_url: &str, html: &str) -> (Option<String>, Vec<String>) {
    let mut title = extract_meta_content(html, "og:title")
        .or_else(|| extract_meta_content(html, "twitter:title"))
        .or_else(|| extract_xml_tag(html, "title"));
    if let Some(t) = title.as_mut() {
        *t = html_unescape(t);
    }

    let mut candidates = Vec::new();
    for key in [
        "og:video:secure_url",
        "og:video:url",
        "og:video",
        "twitter:player:stream",
    ] {
        if let Some(val) = extract_meta_content(html, key) {
            let clean = resolve_relative_url(base_url, &html_unescape(&val));
            if looks_like_http_url(&clean) && !candidates.contains(&clean) {
                candidates.push(clean);
            }
        }
    }

    for needle in [
        "https://v.pinimg.com/videos/",
        "https:\\/\\/v.pinimg.com\\/videos\\/",
    ] {
        let mut idx = 0usize;
        while let Some(found) = html[idx..].find(needle) {
            let abs = idx + found;
            let mut max_end = (abs + 260).min(html.len());
            while max_end > abs && !html.is_char_boundary(max_end) {
                max_end -= 1;
            }
            let end = html[abs..]
                .find(|c: char| !c.is_ascii_graphic() || matches!(c, '"' | '\'' | '<' | '>' | '\\'))
                .map(|e| (abs + e).min(max_end))
                .unwrap_or(max_end);
            let raw = html_unescape(&html[abs..end]);
            if (raw.contains(".mp4") || raw.contains(".m3u8")) && !candidates.contains(&raw) {
                candidates.push(raw);
            }
            idx = end.max(abs + needle.len());
        }
    }

    for key in [
        "\"video_url\":\"",
        "\"contentUrl\":\"",
        "\"playbackUrl\":\"",
        "\"playable_url_quality_hd\":\"",
        "\"playable_url\":\"",
        "\"browser_native_hd_url\":\"",
        "\"browser_native_sd_url\":\"",
        "\"hd_src\":\"",
        "\"sd_src\":\"",
    ] {
        let mut idx = 0usize;
        while let Some(found) = html[idx..].find(key) {
            let val_start = idx + found + key.len();
            if let Some(end_rel) = html[val_start..].find('"') {
                let raw = html_unescape(&html[val_start..val_start + end_rel]);
                if looks_like_http_url(&raw) && !candidates.contains(&raw) {
                    candidates.push(raw);
                }
                idx = val_start + end_rel + 1;
            } else {
                break;
            }
        }
    }

    for tag in ["<video", "<source"] {
        let mut idx = 0usize;
        while let Some(found) = html[idx..].find(tag) {
            let abs = idx + found;
            let end = html[abs..].find('>').map(|e| abs + e).unwrap_or(html.len());
            if let Some(src) = extract_attr(&html[abs..end], "src") {
                let clean = resolve_relative_url(base_url, &html_unescape(&src));
                if looks_like_http_url(&clean) && !candidates.contains(&clean) {
                    candidates.push(clean);
                }
            }
            idx = end.max(abs + 1);
        }
    }

    (title, candidates)
}

fn is_noise_image_url(url: &str) -> bool {
    let low = url.to_ascii_lowercase();
    low.starts_with("data:")
        || low.contains("1x1.")
        || low.contains("/1x1")
        || low.contains("pixel.")
        || low.contains("spacer.")
        || low.contains("blank.gif")
        || low.contains("doubleclick.net")
        || low.contains("google-analytics.com")
        || low.contains("facebook.com/tr")
}

fn pick_best_srcset_url(base_url: &str, srcset: &str) -> Option<String> {
    let mut best: Option<(f64, String)> = None;
    for part in srcset.split(',') {
        let tokens: Vec<&str> = part.split_whitespace().collect();
        let Some(raw_url) = tokens.first() else {
            continue;
        };
        let resolved = resolve_relative_url(base_url, &html_unescape(raw_url));
        if !looks_like_http_url(&resolved) {
            continue;
        }
        let score = tokens
            .get(1)
            .and_then(|desc| {
                let d = desc.to_ascii_lowercase();
                if let Some(w) = d.strip_suffix('w') {
                    w.parse::<f64>().ok()
                } else if let Some(x) = d.strip_suffix('x') {
                    x.parse::<f64>().ok().map(|v| v * 1000.0)
                } else {
                    None
                }
            })
            .unwrap_or(1.0);
        if best.as_ref().is_none_or(|(bs, _)| score >= *bs) {
            best = Some((score, resolved));
        }
    }
    best.map(|(_, u)| u)
}

#[derive(Clone, Debug, Default)]
pub struct HtmlExtractedAssets {
    pub title: Option<String>,
    pub thumbnail_url: Option<String>,
    pub author: Option<String>,
    pub assets: Vec<DetectedAsset>,
}

pub fn extract_html_all_assets(base_url: &str, html: &str) -> HtmlExtractedAssets {
    let (title, video_candidates) = extract_html_video_candidates(base_url, html);
    let (thumb, author) = extract_html_thumbnail_and_author(base_url, html);
    let mut assets: Vec<DetectedAsset> = Vec::new();
    let mut seen_urls = std::collections::HashSet::<String>::new();

    let mut push_asset = |kind: MediaAssetKind,
                          url: String,
                          asset_title: Option<String>,
                          width: Option<u32>,
                          height: Option<u32>,
                          source: &str,
                          cap: usize|
     -> bool {
        if assets.len() >= cap || !looks_like_http_url(&url) {
            return false;
        }
        if kind == MediaAssetKind::Image && is_noise_image_url(&url) {
            return false;
        }
        if !seen_urls.insert(url.clone()) {
            return false;
        }
        let ext = {
            let e = url_ext_lower(&url);
            if !e.is_empty() {
                e
            } else {
                match kind {
                    MediaAssetKind::Video => "mp4".into(),
                    MediaAssetKind::Image => "jpg".into(),
                    MediaAssetKind::Audio => "mp3".into(),
                    MediaAssetKind::File => "bin".into(),
                }
            }
        };
        let fallback_name = title_from_url(&url, kind.label());
        let final_title = asset_title
            .map(|t| html_unescape(t.trim()))
            .filter(|t| !t.is_empty())
            .unwrap_or(fallback_name);
        let idx = assets.len();
        assets.push(DetectedAsset {
            id: format!("asset_{idx}"),
            kind,
            title: final_title,
            thumbnail_url: if kind == MediaAssetKind::Image {
                Some(url.clone())
            } else {
                thumb.clone()
            },
            url,
            ext,
            mime_type: None,
            size_bytes: None,
            width,
            height,
            source: source.to_string(),
            http_headers: Vec::new(),
            selected: true,
        });
        true
    };

    // 1. Videos already extracted
    for (i, v) in video_candidates.into_iter().enumerate() {
        let lbl = title.as_ref().map(|t| {
            if i == 0 {
                t.clone()
            } else {
                format!("{t} (#{})", i + 1)
            }
        });
        push_asset(MediaAssetKind::Video, v, lbl, None, None, "HTML Video", 300);
    }

    // 2. OpenGraph / Twitter / Link icon images
    for meta_key in [
        "og:image:secure_url",
        "og:image:url",
        "og:image",
        "twitter:image:src",
        "twitter:image",
    ] {
        if let Some(val) = extract_meta_content(html, meta_key) {
            let clean = resolve_relative_url(base_url, &html_unescape(&val));
            push_asset(
                MediaAssetKind::Image,
                clean,
                title.clone(),
                None,
                None,
                "OpenGraph",
                300,
            );
        }
    }

    let low = html.to_ascii_lowercase();

    // 3. <img ...> tags (src, data-src, data-lazy-src, data-original, srcset, data-srcset)
    let mut pos = 0usize;
    let mut img_tags = 0usize;
    while let Some(rel) = low[pos..].find("<img") {
        let abs = pos + rel;
        let Some(end_rel) = html[abs..].find('>') else {
            break;
        };
        let tag = &html[abs..abs + end_rel + 1];
        let alt = extract_attr(tag, "alt").or_else(|| extract_attr(tag, "title"));
        let w = extract_attr(tag, "width").and_then(|s| s.parse::<u32>().ok());
        let h = extract_attr(tag, "height").and_then(|s| s.parse::<u32>().ok());
        let is_tiny = w.is_some_and(|ww| ww <= 2) || h.is_some_and(|hh| hh <= 2);
        if !is_tiny {
            let mut chosen = extract_attr(tag, "data-srcset")
                .or_else(|| extract_attr(tag, "srcset"))
                .and_then(|ss| pick_best_srcset_url(base_url, &ss));
            if chosen.is_none() {
                for attr in [
                    "data-original",
                    "data-src",
                    "data-lazy-src",
                    "data-url",
                    "data-image",
                    "src",
                ] {
                    if let Some(raw) = extract_attr(tag, attr) {
                        let resolved = resolve_relative_url(base_url, &html_unescape(&raw));
                        if looks_like_http_url(&resolved) {
                            chosen = Some(resolved);
                            break;
                        }
                    }
                }
            }
            if let Some(img_url) = chosen {
                push_asset(MediaAssetKind::Image, img_url, alt, w, h, "HTML <img>", 300);
            }
        }
        pos = abs + end_rel + 1;
        img_tags += 1;
        if img_tags >= 300 {
            break;
        }
    }

    // 4. <picture><source srcset=...> and <video poster=...>
    pos = 0;
    let mut src_tags = 0usize;
    while let Some(rel) = low[pos..].find("<source") {
        let abs = pos + rel;
        let Some(end_rel) = html[abs..].find('>') else {
            break;
        };
        let tag = &html[abs..abs + end_rel + 1];
        if let Some(ss) = extract_attr(tag, "srcset") {
            if let Some(img_url) = pick_best_srcset_url(base_url, &ss) {
                push_asset(
                    MediaAssetKind::Image,
                    img_url,
                    None,
                    None,
                    None,
                    "HTML <picture>",
                    350,
                );
            }
        }
        if let Some(src) = extract_attr(tag, "src") {
            let resolved = resolve_relative_url(base_url, &html_unescape(&src));
            if let Some(kind) = classify_asset_kind_from_url(&resolved, None) {
                push_asset(kind, resolved, None, None, None, "HTML <source>", 350);
            }
        }
        pos = abs + end_rel + 1;
        src_tags += 1;
        if src_tags >= 200 {
            break;
        }
    }

    pos = 0;
    while let Some(rel) = low[pos..].find("<video") {
        let abs = pos + rel;
        let Some(end_rel) = html[abs..].find('>') else {
            break;
        };
        let tag = &html[abs..abs + end_rel + 1];
        if let Some(poster) = extract_attr(tag, "poster") {
            let resolved = resolve_relative_url(base_url, &html_unescape(&poster));
            push_asset(
                MediaAssetKind::Image,
                resolved,
                Some("Video Poster".into()),
                None,
                None,
                "Video Poster",
                360,
            );
        }
        pos = abs + end_rel + 1;
    }

    // 5. <audio ...> tags
    pos = 0;
    while let Some(rel) = low[pos..].find("<audio") {
        let abs = pos + rel;
        let Some(end_rel) = html[abs..].find('>') else {
            break;
        };
        let tag = &html[abs..abs + end_rel + 1];
        if let Some(src) = extract_attr(tag, "src") {
            let resolved = resolve_relative_url(base_url, &html_unescape(&src));
            push_asset(
                MediaAssetKind::Audio,
                resolved,
                None,
                None,
                None,
                "HTML <audio>",
                380,
            );
        }
        pos = abs + end_rel + 1;
    }

    // 6. <a ... href="..."> links to videos, images, audio, or files (or <a download>)
    pos = 0;
    let mut a_tags = 0usize;
    while let Some(rel) = low[pos..].find("<a ") {
        let abs = pos + rel;
        let Some(end_rel) = html[abs..].find('>') else {
            break;
        };
        let tag = &html[abs..abs + end_rel + 1];
        if let Some(href) = extract_attr(tag, "href") {
            let resolved = resolve_relative_url(base_url, &html_unescape(&href));
            if looks_like_http_url(&resolved) {
                let has_download_attr = tag.to_ascii_lowercase().contains(" download");
                let detected_kind =
                    classify_asset_kind_from_url(&resolved, None).or(if has_download_attr {
                        Some(MediaAssetKind::File)
                    } else {
                        None
                    });
                if let Some(kind) = detected_kind {
                    let link_title = extract_attr(tag, "title")
                        .or_else(|| extract_attr(tag, "download"))
                        .filter(|s| !s.is_empty());
                    push_asset(kind, resolved, link_title, None, None, "HTML Link", 420);
                }
            }
        }
        pos = abs + end_rel + 1;
        a_tags += 1;
        if a_tags >= 400 {
            break;
        }
    }

    // 7. CSS url(...) images
    pos = 0;
    let mut css_count = 0usize;
    while let Some(rel) = low[pos..].find("url(") {
        let abs = pos + rel + 4;
        let Some(end_rel) = html[abs..].find(')') else {
            break;
        };
        let raw_inner = html[abs..abs + end_rel]
            .trim()
            .trim_matches(|c| c == '"' || c == '\'');
        let resolved = resolve_relative_url(base_url, &html_unescape(raw_inner));
        if classify_asset_kind_from_url(&resolved, None) == Some(MediaAssetKind::Image)
            && push_asset(
                MediaAssetKind::Image,
                resolved,
                None,
                None,
                None,
                "CSS",
                460,
            )
        {
            css_count += 1;
            if css_count >= 40 {
                break;
            }
        }
        pos = abs + end_rel + 1;
    }

    // 8. Social JSON image URLs (Pinterest originals, Instagram display_url, etc.)
    for key in [
        "\"display_url\":\"",
        "\"media_url_https\":\"",
        "\"image_url\":\"",
    ] {
        let mut idx = 0usize;
        while let Some(found) = html[idx..].find(key) {
            let val_start = idx + found + key.len();
            if let Some(end_rel) = html[val_start..].find('"') {
                let raw = html_unescape(&html[val_start..val_start + end_rel]);
                if looks_like_http_url(&raw) {
                    push_asset(
                        MediaAssetKind::Image,
                        raw,
                        None,
                        None,
                        None,
                        "Page JSON",
                        500,
                    );
                }
                idx = val_start + end_rel + 1;
            } else {
                break;
            }
        }
    }

    let final_thumb = thumb.or_else(|| {
        assets
            .iter()
            .find(|a| a.kind == MediaAssetKind::Image)
            .map(|a| a.url.clone())
    });

    HtmlExtractedAssets {
        title,
        thumbnail_url: final_thumb,
        author,
        assets,
    }
}

fn extract_html_thumbnail_and_author(
    base_url: &str,
    html: &str,
) -> (Option<String>, Option<String>) {
    let thumb = extract_meta_content(html, "og:image:secure_url")
        .or_else(|| extract_meta_content(html, "og:image"))
        .or_else(|| extract_meta_content(html, "twitter:image"))
        .map(|u| resolve_relative_url(base_url, &html_unescape(&u)))
        .filter(|u| looks_like_http_url(u));
    let author = extract_meta_content(html, "author")
        .or_else(|| extract_meta_content(html, "og:site_name"))
        .map(|s| html_unescape(s.trim()))
        .filter(|s| !s.is_empty());
    (thumb, author)
}

fn extract_meta_content(html: &str, prop_or_name: &str) -> Option<String> {
    let low = html.to_ascii_lowercase();
    let mut pos = 0usize;
    while let Some(idx) = low[pos..].find("<meta") {
        let abs = pos + idx;
        let Some(end_rel) = html[abs..].find('>') else {
            break;
        };
        let tag = &html[abs..abs + end_rel + 1];
        let matches_prop =
            extract_attr(tag, "property").is_some_and(|v| v.eq_ignore_ascii_case(prop_or_name));
        let matches_name =
            extract_attr(tag, "name").is_some_and(|v| v.eq_ignore_ascii_case(prop_or_name));
        if matches_prop || matches_name {
            if let Some(c) = extract_attr(tag, "content") {
                if !c.trim().is_empty() {
                    return Some(c);
                }
            }
        }
        pos = abs + end_rel + 1;
    }
    None
}

fn probe_content_length(url: &str, user_agent: &str) -> Option<u64> {
    let resp = ureq::head(url)
        .set("User-Agent", user_agent)
        .timeout(std::time::Duration::from_secs(5))
        .call()
        .ok()?;
    resp.header("Content-Length")
        .and_then(|s| s.parse::<u64>().ok())
        .filter(|&n| n > 0)
}

fn parse_ytdlp_formats(
    v: &serde_json::Value,
    default_headers: &[String],
) -> (
    Vec<VideoQualityOption>,
    Vec<AudioQualityOption>,
    Option<String>,
) {
    let mut video_opts = Vec::new();
    let mut audio_opts = Vec::new();
    let mut best_progressive: Option<(u32, String)> = None;

    let Some(formats) = v.get("formats").and_then(|f| f.as_array()) else {
        return (video_opts, audio_opts, None);
    };

    for f in formats {
        let Some(fmt_id) = f.get("format_id").and_then(|s| s.as_str()) else {
            continue;
        };
        let Some(f_url) = f
            .get("url")
            .and_then(|s| s.as_str())
            .filter(|u| looks_like_http_url(u))
        else {
            continue;
        };
        let vcodec = f.get("vcodec").and_then(|s| s.as_str()).unwrap_or("none");
        let acodec = f.get("acodec").and_then(|s| s.as_str()).unwrap_or("none");
        let ext = f.get("ext").and_then(|s| s.as_str()).unwrap_or("mp4");
        let size = f
            .get("filesize")
            .or_else(|| f.get("filesize_approx"))
            .and_then(|s| s.as_u64());

        if vcodec == "none" && acodec != "none" {
            let abr = f
                .get("abr")
                .and_then(|a| a.as_f64())
                .map(|a| a.round() as u32);
            let cname = friendly_codec_label(acodec);
            let label = match abr {
                Some(b) => format!("{cname} · {b} kbps"),
                None => cname.clone(),
            };
            audio_opts.push(AudioQualityOption {
                id: fmt_id.to_string(),
                label,
                bitrate_kbps: abr,
                codec: Some(cname),
                ext: ext.to_string(),
                file_size_bytes: size,
                stream_url: Some(f_url.to_string()),
                language: f
                    .get("language")
                    .and_then(|s| s.as_str())
                    .map(str::to_string),
                is_ytdlp_format_id: true,
                http_headers: default_headers.to_vec(),
            });
        } else if vcodec != "none" {
            let h = f.get("height").and_then(|x| x.as_u64()).map(|x| x as u32);
            let w = f.get("width").and_then(|x| x.as_u64()).map(|x| x as u32);
            let fps = f
                .get("fps")
                .and_then(|x| x.as_f64())
                .map(|x| x.round() as u32);
            let tbr = f
                .get("tbr")
                .and_then(|x| x.as_f64())
                .map(|x| x.round() as u32);
            let cname = friendly_codec_label(vcodec);
            let is_muxed = acodec != "none";
            if is_muxed {
                let score = h.unwrap_or(0);
                if best_progressive.as_ref().is_none_or(|(bh, _)| score >= *bh) {
                    best_progressive = Some((score, f_url.to_string()));
                }
            }
            let label = match h {
                Some(hh) if hh >= 2160 => format!("4K ({hh}p)"),
                Some(hh) => format!("{hh}p"),
                None => f
                    .get("format_note")
                    .and_then(|s| s.as_str())
                    .unwrap_or("Video")
                    .to_string(),
            };
            video_opts.push(VideoQualityOption {
                id: fmt_id.to_string(),
                label,
                width: w,
                height: h,
                fps,
                bitrate_kbps: tbr,
                codec: Some(cname),
                ext: ext.to_string(),
                file_size_bytes: size,
                stream_url: f_url.to_string(),
                audio_stream_url: None,
                requires_muxing: !is_muxed,
                is_ytdlp_format_id: true,
                http_headers: default_headers.to_vec(),
            });
        }
    }

    audio_opts.sort_by_key(|a| std::cmp::Reverse(a.bitrate_kbps.unwrap_or(0)));
    // Deduplicate audio by (codec, bitrate)
    let mut seen_a = std::collections::HashSet::new();
    audio_opts.retain(|a| seen_a.insert((a.codec.clone(), a.bitrate_kbps)));

    let best_audio_url = audio_opts
        .iter()
        .find(|a| a.ext == "m4a" || a.ext == "mp4")
        .or_else(|| audio_opts.first())
        .and_then(|a| a.stream_url.clone());

    for v in &mut video_opts {
        if v.requires_muxing && v.audio_stream_url.is_none() {
            v.audio_stream_url = best_audio_url.clone();
        }
    }

    video_opts.sort_by_key(|v| {
        let ext_pref = if v.ext == "mp4" { 2 } else { 1 };
        let mux_pref = if !v.requires_muxing { 1 } else { 0 };
        std::cmp::Reverse((
            v.height.unwrap_or(0),
            ext_pref,
            v.fps.unwrap_or(0),
            mux_pref,
            v.bitrate_kbps.unwrap_or(0),
        ))
    });
    let mut seen_v = std::collections::HashSet::new();
    video_opts.retain(|v| seen_v.insert((v.height, v.fps, v.ext.clone())));

    let preview_url = best_progressive
        .map(|(_, u)| u)
        .or_else(|| video_opts.first().map(|v| v.stream_url.clone()));

    (video_opts, audio_opts, preview_url)
}

fn extract_headers_from_json(v: &serde_json::Value) -> Vec<String> {
    let mut out = Vec::new();
    if let Some(obj) = v.get("http_headers").and_then(|h| h.as_object()) {
        for (k, val) in obj {
            if let Some(s) = val.as_str() {
                out.push(format!("{k}: {s}"));
            }
        }
    }
    out
}

pub fn inspect_url(url: &str, user_agent: &str) -> Result<UrlInspectionResult, String> {
    let clean_url = normalize_input_url(url)
        .ok_or_else(|| "Enter a valid http:// or https:// link".to_string())?;
    let platform = classify_url(&clean_url);

    // 1. Direct playlist or manifest inspection via HTTP
    if matches!(
        platform,
        PlatformKind::HlsPlaylist | PlatformKind::DashManifest | PlatformKind::PlaylistFile
    ) {
        let resp = ureq::get(&clean_url)
            .set("User-Agent", user_agent)
            .timeout(std::time::Duration::from_secs(15))
            .call()
            .map_err(|e| format!("Failed fetching playlist: {e}"))?;
        let final_url = resp.get_url().to_string();
        let body = resp
            .into_string()
            .map_err(|e| format!("Failed reading playlist body: {e}"))?;
        let entries = if platform == PlatformKind::DashManifest {
            parse_mpd_variants(&final_url, &body)
        } else if final_url.to_ascii_lowercase().ends_with(".pls") {
            parse_pls_playlist(&final_url, &body)
        } else if final_url.to_ascii_lowercase().ends_with(".xspf") {
            parse_xspf_playlist(&final_url, &body)
        } else {
            parse_m3u_or_hls(&final_url, &body)
        };
        let (v_quals, a_quals) = if platform == PlatformKind::DashManifest {
            parse_mpd_detailed(&final_url, &body)
        } else if body.contains("#EXT-X-STREAM-INF") {
            parse_hls_master_detailed(&final_url, &body)
        } else {
            (Vec::new(), Vec::new())
        };
        let is_playlist =
            entries.len() > 1 || (entries.len() == 1 && !body.contains("#EXT-X-TARGETDURATION"));
        let title = final_url
            .rsplit('/')
            .next()
            .and_then(|s| s.split('?').next())
            .filter(|s| !s.is_empty())
            .unwrap_or("Playlist")
            .to_string();
        let badge = if !v_quals.is_empty() {
            format!("{} · {} qualities", platform.label(), v_quals.len())
        } else {
            format!("Playlist ({})", entries.len())
        };
        return Ok(UrlInspectionResult {
            source_url: clean_url.clone(),
            platform,
            title,
            is_playlist,
            direct_media_url: Some(final_url),
            entries,
            note: None,
            author: None,
            duration_s: None,
            thumbnail_url: None,
            preview_audio_url: None,
            http_headers: Vec::new(),
            video_qualities: v_quals,
            audio_qualities: a_quals,
            extractor_badge: badge,
            detected_assets: Vec::new(),
        });
    }

    // 2. Direct video, audio, image, or file
    if matches!(
        platform,
        PlatformKind::DirectVideo
            | PlatformKind::DirectAudio
            | PlatformKind::DirectImage
            | PlatformKind::DirectFile
    ) {
        let is_audio = platform == PlatformKind::DirectAudio;
        let is_image = platform == PlatformKind::DirectImage;
        let is_file = platform == PlatformKind::DirectFile;
        let title = title_from_url(
            &clean_url,
            if is_audio {
                "Audio"
            } else if is_image {
                "Image"
            } else if is_file {
                "File"
            } else {
                "Video"
            },
        );
        let size = probe_content_length(&clean_url, user_agent);
        let ext = {
            let e = url_ext_lower(&clean_url);
            if !e.is_empty() {
                e
            } else if is_audio {
                "m4a".into()
            } else if is_image {
                "jpg".into()
            } else if is_file {
                "bin".into()
            } else {
                "mp4".into()
            }
        };
        let asset_kind = if is_audio {
            MediaAssetKind::Audio
        } else if is_image {
            MediaAssetKind::Image
        } else if is_file {
            MediaAssetKind::File
        } else {
            MediaAssetKind::Video
        };
        let v_quals = if platform == PlatformKind::DirectVideo {
            vec![VideoQualityOption {
                id: "direct_best".into(),
                label: "Original".into(),
                width: None,
                height: None,
                fps: None,
                bitrate_kbps: None,
                codec: None,
                ext: ext.clone(),
                file_size_bytes: size,
                stream_url: clean_url.clone(),
                audio_stream_url: None,
                requires_muxing: false,
                is_ytdlp_format_id: false,
                http_headers: Vec::new(),
            }]
        } else {
            Vec::new()
        };
        let a_quals = if is_audio {
            vec![AudioQualityOption {
                id: "direct_audio".into(),
                label: format!("Original {}", ext.to_ascii_uppercase()),
                bitrate_kbps: None,
                codec: Some(ext.to_ascii_uppercase()),
                ext: ext.clone(),
                file_size_bytes: size,
                stream_url: Some(clean_url.clone()),
                language: None,
                is_ytdlp_format_id: false,
                http_headers: Vec::new(),
            }]
        } else {
            Vec::new()
        };
        let asset = DetectedAsset {
            id: "direct_0".into(),
            kind: asset_kind,
            title: title.clone(),
            url: clean_url.clone(),
            ext: ext.clone(),
            mime_type: None,
            size_bytes: size,
            width: None,
            height: None,
            thumbnail_url: if is_image {
                Some(clean_url.clone())
            } else {
                None
            },
            source: "Direct URL".into(),
            http_headers: Vec::new(),
            selected: true,
        };
        return Ok(UrlInspectionResult {
            source_url: clean_url.clone(),
            platform,
            title: title.clone(),
            is_playlist: false,
            direct_media_url: Some(clean_url.clone()),
            entries: vec![DetectedPlaylistEntry {
                title,
                url: clean_url.clone(),
                duration_s: None,
                quality_label: None,
                selected: true,
                thumbnail_url: if is_image { Some(clean_url) } else { None },
                author: None,
            }],
            note: None,
            author: None,
            duration_s: None,
            thumbnail_url: asset.thumbnail_url.clone(),
            preview_audio_url: None,
            http_headers: Vec::new(),
            video_qualities: v_quals,
            audio_qualities: a_quals,
            extractor_badge: format!("{} · {}", platform.label(), ext.to_ascii_uppercase()),
            detected_assets: vec![asset],
        });
    }

    // 3. Fast native YouTube InnerTube extraction for single video links
    if platform == PlatformKind::YouTube && !is_probable_playlist_url(&clean_url) {
        if let Some(res) = extract_youtube_native(&clean_url, user_agent) {
            if !res.video_qualities.is_empty()
                || !res.audio_qualities.is_empty()
                || res.direct_media_url.is_some()
            {
                return Ok(res);
            }
        }
    }

    // 3b. For generic webpages, probe HTTP response early so direct files/images
    // and static HTML galleries/videos/audio/files resolve without stalling on yt-dlp.
    let mut prefetched_webpage: Option<UrlInspectionResult> = None;
    if platform == PlatformKind::WebPage {
        if let Ok(res) = inspect_http_page_or_file(&clean_url, platform) {
            if res.platform != PlatformKind::WebPage || !res.video_qualities.is_empty() {
                return Ok(res);
            }
            prefetched_webpage = Some(res);
        }
    }

    // 4. yt-dlp full JSON format + metadata extraction
    if let Some(ytdlp) = find_yt_dlp() {
        let mut cmd = no_window_command(&ytdlp);
        if let Some(js_rt) = find_js_runtime_arg() {
            cmd.args(["--js-runtimes", &js_rt]);
        }
        if let Ok(out) = cmd
            .args([
                "--flat-playlist",
                "--dump-single-json",
                "--no-warnings",
                &clean_url,
            ])
            .output()
        {
            if out.status.success() {
                if let Ok(v) = serde_json::from_slice::<serde_json::Value>(&out.stdout) {
                    let title = v
                        .get("title")
                        .and_then(|t| t.as_str())
                        .unwrap_or("Detected Media")
                        .to_string();
                    let author = v
                        .get("uploader")
                        .or_else(|| v.get("channel"))
                        .and_then(|t| t.as_str())
                        .map(str::to_string);
                    let duration_s = v.get("duration").and_then(|d| d.as_f64());
                    let thumbnail_url = v
                        .get("thumbnail")
                        .and_then(|t| t.as_str())
                        .filter(|u| looks_like_http_url(u))
                        .map(str::to_string);
                    let headers = extract_headers_from_json(&v);

                    if let Some(arr) = v.get("entries").and_then(|e| e.as_array()) {
                        let mut entries = Vec::new();
                        for item in arr.iter().take(200) {
                            let item_title = item
                                .get("title")
                                .and_then(|t| t.as_str())
                                .unwrap_or("Playlist Item")
                                .to_string();
                            let item_url = item
                                .get("webpage_url")
                                .or_else(|| item.get("url"))
                                .and_then(|u| u.as_str())
                                .unwrap_or("")
                                .to_string();
                            if looks_like_http_url(&item_url) {
                                entries.push(DetectedPlaylistEntry {
                                    title: item_title,
                                    url: item_url,
                                    duration_s: item.get("duration").and_then(|d| d.as_f64()),
                                    quality_label: item
                                        .get("height")
                                        .and_then(|h| h.as_u64())
                                        .map(|h| format!("{h}p")),
                                    selected: true,
                                    thumbnail_url: item
                                        .get("thumbnail")
                                        .and_then(|t| t.as_str())
                                        .map(str::to_string),
                                    author: item
                                        .get("uploader")
                                        .and_then(|t| t.as_str())
                                        .map(str::to_string),
                                });
                            }
                        }
                        if !entries.is_empty() {
                            return Ok(UrlInspectionResult {
                                source_url: clean_url,
                                platform,
                                title,
                                is_playlist: entries.len() > 1,
                                direct_media_url: entries.first().map(|e| e.url.clone()),
                                thumbnail_url: thumbnail_url.or_else(|| {
                                    entries.first().and_then(|e| e.thumbnail_url.clone())
                                }),
                                entries,
                                note: Some("Resolved via yt-dlp".into()),
                                author,
                                duration_s,
                                preview_audio_url: None,
                                http_headers: headers,
                                video_qualities: Vec::new(),
                                audio_qualities: Vec::new(),
                                extractor_badge: "yt-dlp Playlist".into(),
                                detected_assets: Vec::new(),
                            });
                        }
                    }

                    let (v_quals, a_quals, preview_url) = parse_ytdlp_formats(&v, &headers);
                    let direct = preview_url.or_else(|| {
                        v.get("url")
                            .and_then(|u| u.as_str())
                            .map(str::to_string)
                            .filter(|u| looks_like_http_url(u))
                    });
                    if !v_quals.is_empty() || !a_quals.is_empty() || direct.is_some() {
                        let preview_audio = v_quals.first().and_then(|vq| {
                            if vq.requires_muxing {
                                vq.audio_stream_url.clone()
                            } else {
                                None
                            }
                        });
                        let badge =
                            format!("yt-dlp · {} video · {} audio", v_quals.len(), a_quals.len());
                        let mut detected_assets = Vec::new();
                        let mut seen_asset_urls = std::collections::HashSet::new();
                        if let Some(d_url) = &direct {
                            if seen_asset_urls.insert(d_url.clone()) {
                                let d_ext = guess_extension(d_url, "").to_string();
                                detected_assets.push(DetectedAsset {
                                    id: "ytdlp_video_0".into(),
                                    kind: MediaAssetKind::Video,
                                    title: title.clone(),
                                    url: d_url.clone(),
                                    ext: d_ext,
                                    mime_type: None,
                                    size_bytes: v_quals.first().and_then(|q| q.file_size_bytes),
                                    width: v_quals.first().and_then(|q| q.width),
                                    height: v_quals.first().and_then(|q| q.height),
                                    thumbnail_url: thumbnail_url.clone(),
                                    source: "yt-dlp Video".into(),
                                    http_headers: headers.clone(),
                                    selected: true,
                                });
                            }
                        }
                        if let Some(a0) = a_quals.first() {
                            if let Some(a_url) = &a0.stream_url {
                                if seen_asset_urls.insert(a_url.clone()) {
                                    detected_assets.push(DetectedAsset {
                                        id: "ytdlp_audio_0".into(),
                                        kind: MediaAssetKind::Audio,
                                        title: format!("{title} (Audio)"),
                                        url: a_url.clone(),
                                        ext: a0.ext.clone(),
                                        mime_type: None,
                                        size_bytes: a0.file_size_bytes,
                                        width: None,
                                        height: None,
                                        thumbnail_url: thumbnail_url.clone(),
                                        source: "yt-dlp Audio".into(),
                                        http_headers: headers.clone(),
                                        selected: true,
                                    });
                                }
                            }
                        }
                        if let Some(thumb) = &thumbnail_url {
                            if seen_asset_urls.insert(thumb.clone()) {
                                let t_ext = guess_extension(thumb, "image/jpeg").to_string();
                                detected_assets.push(DetectedAsset {
                                    id: "ytdlp_thumb_0".into(),
                                    kind: MediaAssetKind::Image,
                                    title: format!("{title} (Thumbnail)"),
                                    url: thumb.clone(),
                                    ext: t_ext,
                                    mime_type: None,
                                    size_bytes: None,
                                    width: None,
                                    height: None,
                                    thumbnail_url: Some(thumb.clone()),
                                    source: "Thumbnail".into(),
                                    http_headers: Vec::new(),
                                    selected: true,
                                });
                            }
                        }
                        if let Some(pre) = prefetched_webpage.take() {
                            for asset in pre.detected_assets {
                                if seen_asset_urls.insert(asset.url.clone()) {
                                    detected_assets.push(asset);
                                }
                            }
                        }
                        return Ok(UrlInspectionResult {
                            source_url: clean_url.clone(),
                            platform,
                            title: title.clone(),
                            is_playlist: false,
                            direct_media_url: direct.clone(),
                            entries: vec![DetectedPlaylistEntry {
                                title,
                                url: direct.unwrap_or(clean_url),
                                duration_s,
                                quality_label: v_quals.first().map(|q| q.label.clone()).or_else(
                                    || {
                                        v.get("height")
                                            .and_then(|h| h.as_u64())
                                            .map(|h| format!("{h}p"))
                                    },
                                ),
                                selected: true,
                                thumbnail_url: thumbnail_url.clone(),
                                author: author.clone(),
                            }],
                            note: None,
                            author,
                            duration_s,
                            thumbnail_url,
                            preview_audio_url: preview_audio,
                            http_headers: headers,
                            video_qualities: v_quals,
                            audio_qualities: a_quals,
                            extractor_badge: badge,
                            detected_assets,
                        });
                    }
                }
            }
        }
    }

    // 4. Native Platform Extractors (YouTube InnerTube, Reddit JSON, X syndication, Vimeo, Dailymotion)
    match platform {
        PlatformKind::YouTube => {
            if let Some(res) = extract_youtube_native(&clean_url, user_agent) {
                return Ok(res);
            }
        }
        PlatformKind::Reddit => {
            if let Some(res) = extract_reddit_native(&clean_url) {
                return Ok(res);
            }
        }
        PlatformKind::XTwitter => {
            if let Some(res) = extract_x_native(&clean_url) {
                return Ok(res);
            }
        }
        PlatformKind::Vimeo => {
            if let Some(res) = extract_vimeo_native(&clean_url) {
                return Ok(res);
            }
        }
        PlatformKind::Dailymotion => {
            if let Some(res) = extract_dailymotion_native(&clean_url) {
                return Ok(res);
            }
        }
        _ => {}
    }

    // 5. Native Rust HTML / OpenGraph / Pinterest / Instagram / Facebook / Generic page extractor fallback
    if let Some(pre) = prefetched_webpage {
        return Ok(pre);
    }
    inspect_http_page_or_file(&clean_url, platform)
}

fn inspect_http_page_or_file(
    clean_url: &str,
    platform: PlatformKind,
) -> Result<UrlInspectionResult, String> {
    let resp = ureq::get(clean_url)
        .set("User-Agent", DEFAULT_DESKTOP_UA)
        .timeout(std::time::Duration::from_secs(15))
        .call()
        .map_err(|e| format!("Request failed: {e}"))?;
    let final_url = resp.get_url().to_string();
    let content_type = resp.content_type().to_ascii_lowercase();
    let content_disp = resp.header("Content-Disposition").map(str::to_string);
    if !content_type.contains("text/html") && !content_type.contains("application/xhtml") {
        if let Some(kind) =
            classify_asset_kind_from_url(&final_url, Some(&content_type)).or_else(|| {
                content_disp
                    .as_deref()
                    .is_some_and(|d| d.to_ascii_lowercase().contains("attachment"))
                    .then_some(MediaAssetKind::File)
            })
        {
            let title = content_disp
                .as_deref()
                .and_then(parse_content_disposition_filename)
                .unwrap_or_else(|| title_from_url(&final_url, kind.label()));
            let ext = guess_extension(&final_url, &content_type).to_string();
            let size = resp
                .header("Content-Length")
                .and_then(|s| s.parse::<u64>().ok())
                .filter(|&s| s > 0);
            let is_image = kind == MediaAssetKind::Image;
            let is_video = kind == MediaAssetKind::Video;
            let is_audio = kind == MediaAssetKind::Audio;
            return Ok(UrlInspectionResult {
                source_url: clean_url.to_string(),
                platform: match kind {
                    MediaAssetKind::Image => PlatformKind::DirectImage,
                    MediaAssetKind::Audio => PlatformKind::DirectAudio,
                    MediaAssetKind::File => PlatformKind::DirectFile,
                    MediaAssetKind::Video => platform,
                },
                title: title.clone(),
                is_playlist: false,
                direct_media_url: Some(final_url.clone()),
                entries: vec![DetectedPlaylistEntry {
                    title: title.clone(),
                    url: final_url.clone(),
                    duration_s: None,
                    quality_label: None,
                    selected: true,
                    thumbnail_url: if is_image {
                        Some(final_url.clone())
                    } else {
                        None
                    },
                    author: None,
                }],
                note: None,
                author: None,
                duration_s: None,
                thumbnail_url: if is_image {
                    Some(final_url.clone())
                } else {
                    None
                },
                preview_audio_url: None,
                http_headers: Vec::new(),
                video_qualities: if is_video {
                    vec![VideoQualityOption {
                        id: "native_direct".into(),
                        label: "Original".into(),
                        width: None,
                        height: None,
                        fps: None,
                        bitrate_kbps: None,
                        codec: None,
                        ext: ext.clone(),
                        file_size_bytes: size,
                        stream_url: final_url.clone(),
                        audio_stream_url: None,
                        requires_muxing: false,
                        is_ytdlp_format_id: false,
                        http_headers: Vec::new(),
                    }]
                } else {
                    Vec::new()
                },
                audio_qualities: if is_audio {
                    vec![AudioQualityOption {
                        id: "native_audio".into(),
                        label: format!("Original {}", ext.to_ascii_uppercase()),
                        bitrate_kbps: None,
                        codec: Some(ext.to_ascii_uppercase()),
                        ext: ext.clone(),
                        file_size_bytes: size,
                        stream_url: Some(final_url.clone()),
                        language: None,
                        is_ytdlp_format_id: false,
                        http_headers: Vec::new(),
                    }]
                } else {
                    Vec::new()
                },
                extractor_badge: format!("Direct {}", kind.label()),
                detected_assets: vec![DetectedAsset {
                    id: "direct_http_0".into(),
                    kind,
                    title,
                    url: final_url.clone(),
                    ext,
                    mime_type: Some(content_type),
                    size_bytes: size,
                    width: None,
                    height: None,
                    thumbnail_url: if is_image { Some(final_url) } else { None },
                    source: "HTTP Response".into(),
                    http_headers: Vec::new(),
                    selected: true,
                }],
            });
        }
    }
    let body = resp
        .into_string()
        .map_err(|e| format!("Failed reading page: {e}"))?;
    let extracted = extract_html_all_assets(&final_url, &body);
    let title = extracted
        .title
        .clone()
        .unwrap_or_else(|| format!("{} Page", platform.label()));
    let video_urls: Vec<String> = extracted
        .assets
        .iter()
        .filter(|a| a.kind == MediaAssetKind::Video)
        .map(|a| a.url.clone())
        .collect();
    let entries: Vec<DetectedPlaylistEntry> = video_urls
        .iter()
        .enumerate()
        .map(|(i, c)| DetectedPlaylistEntry {
            title: if video_urls.len() == 1 {
                title.clone()
            } else {
                format!("{title} (#{})", i + 1)
            },
            url: c.clone(),
            duration_s: None,
            quality_label: None,
            selected: true,
            thumbnail_url: extracted.thumbnail_url.clone(),
            author: extracted.author.clone(),
        })
        .collect();
    let v_quals: Vec<VideoQualityOption> = video_urls
        .iter()
        .enumerate()
        .map(|(i, c)| VideoQualityOption {
            id: format!("web_{i}"),
            label: if video_urls.len() == 1 {
                "Best".into()
            } else {
                format!("Source #{}", i + 1)
            },
            width: None,
            height: None,
            fps: None,
            bitrate_kbps: None,
            codec: None,
            ext: if c.to_ascii_lowercase().contains(".webm") {
                "webm".into()
            } else {
                "mp4".into()
            },
            file_size_bytes: None,
            stream_url: c.clone(),
            audio_stream_url: None,
            requires_muxing: false,
            is_ytdlp_format_id: false,
            http_headers: Vec::new(),
        })
        .collect();
    let a_quals: Vec<AudioQualityOption> = extracted
        .assets
        .iter()
        .filter(|a| a.kind == MediaAssetKind::Audio)
        .enumerate()
        .map(|(i, a)| AudioQualityOption {
            id: format!("web_a_{i}"),
            label: a.title.clone(),
            bitrate_kbps: None,
            codec: Some(a.ext.to_ascii_uppercase()),
            ext: a.ext.clone(),
            file_size_bytes: a.size_bytes,
            stream_url: Some(a.url.clone()),
            language: None,
            is_ytdlp_format_id: false,
            http_headers: Vec::new(),
        })
        .collect();
    let vid_count = video_urls.len();
    let img_count = extracted
        .assets
        .iter()
        .filter(|a| a.kind == MediaAssetKind::Image)
        .count();
    let aud_count = a_quals.len();
    let file_count = extracted
        .assets
        .iter()
        .filter(|a| a.kind == MediaAssetKind::File)
        .count();
    let badge = if extracted.assets.is_empty() {
        "Web Page (Open in Browser tab for JS/Auth sites)".to_string()
    } else {
        format!(
            "Page · {} video · {} img · {} audio · {} files",
            vid_count, img_count, aud_count, file_count
        )
    };
    Ok(UrlInspectionResult {
        source_url: clean_url.to_string(),
        platform,
        title,
        is_playlist: entries.len() > 1,
        direct_media_url: video_urls
            .into_iter()
            .next()
            .or_else(|| extracted.assets.first().map(|a| a.url.clone())),
        entries,
        note: if extracted.assets.is_empty() {
            Some("No static media found. Use Browser mode to load JS/dynamic content.".into())
        } else {
            None
        },
        author: extracted.author,
        duration_s: None,
        thumbnail_url: extracted.thumbnail_url,
        preview_audio_url: None,
        http_headers: Vec::new(),
        video_qualities: v_quals,
        audio_qualities: a_quals,
        extractor_badge: badge,
        detected_assets: extracted.assets,
    })
}

fn extract_youtube_video_id(url: &str) -> Option<String> {
    for pat in ["v=", "youtu.be/", "/shorts/", "/live/", "/embed/"] {
        if let Some(i) = url.find(pat) {
            let after = &url[i + pat.len()..];
            let id: String = after
                .chars()
                .take_while(|c| c.is_ascii_alphanumeric() || *c == '_' || *c == '-')
                .collect();
            if id.len() == 11 {
                return Some(id);
            }
        }
    }
    None
}

fn extract_youtube_native(clean_url: &str, user_agent: &str) -> Option<UrlInspectionResult> {
    let vid = extract_youtube_video_id(clean_url)?;
    let clients = [
        (
            "IOS_PRODUCER",
            "0.147.945",
            "com.google.ios.youtubeproducer/0.147.945 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
            "92",
            true,
        ),
        (
            "IOS",
            "21.26.4",
            "com.google.ios.youtube/21.26.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
            "5",
            true,
        ),
        (
            "ANDROID",
            "20.10.38",
            "com.google.android.youtube/20.10.38 (Linux; U; Android 14) gzip",
            "3",
            false,
        ),
        (
            "ANDROID_VR",
            "1.61.48",
            "com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
            "28",
            false,
        ),
    ];

    for (client_name, client_ver, client_ua, client_id, is_apple_device) in clients {
        let client_obj = if is_apple_device {
            serde_json::json!({
                "clientName": client_name,
                "clientVersion": client_ver,
                "deviceMake": "Apple",
                "deviceModel": "iPhone16,2",
                "osName": "iPhone",
                "osVersion": "18.3.2.22D82",
                "hl": "en",
                "gl": "US"
            })
        } else {
            serde_json::json!({
                "clientName": client_name,
                "clientVersion": client_ver,
                "hl": "en",
                "gl": "US"
            })
        };
        let payload = serde_json::json!({
            "videoId": vid,
            "contentCheckOk": true,
            "racyCheckOk": true,
            "context": {
                "client": client_obj
            }
        });
        let Ok(resp) = ureq::post("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .set("Content-Type", "application/json")
            .set("User-Agent", client_ua)
            .set("Origin", "https://www.youtube.com")
            .set("Referer", &format!("https://www.youtube.com/watch?v={vid}"))
            .set("X-YouTube-Client-Name", client_id)
            .set("X-YouTube-Client-Version", client_ver)
            .timeout(std::time::Duration::from_secs(12))
            .send_json(payload)
        else {
            continue;
        };
        let Ok(v) = resp.into_json::<serde_json::Value>() else {
            continue;
        };
        let Some(sd) = v.get("streamingData") else {
            continue;
        };
        let details = v.get("videoDetails");
        let title = details
            .and_then(|d| d.get("title"))
            .and_then(|t| t.as_str())
            .filter(|s| !s.is_empty())
            .unwrap_or("YouTube Video")
            .to_string();
        let author = details
            .and_then(|d| d.get("author"))
            .and_then(|t| t.as_str())
            .filter(|s| !s.is_empty())
            .map(str::to_string);
        let duration_s = details
            .and_then(|d| d.get("lengthSeconds"))
            .and_then(|s| s.as_str())
            .and_then(|s| s.parse::<f64>().ok());
        let thumb = details
            .and_then(|d| d.get("thumbnail"))
            .and_then(|t| t.get("thumbnails"))
            .and_then(|a| a.as_array())
            .and_then(|a| a.last())
            .and_then(|t| t.get("url"))
            .and_then(|u| u.as_str())
            .filter(|u| looks_like_http_url(u))
            .map(str::to_string)
            .unwrap_or_else(|| format!("https://i.ytimg.com/vi/{vid}/hqdefault.jpg"));
        let hls_manifest = sd
            .get("hlsManifestUrl")
            .and_then(|u| u.as_str())
            .filter(|u| looks_like_http_url(u))
            .map(str::to_string);

        let mut combined = serde_json::json!({ "formats": [] });
        if let Some(arr) = combined.get_mut("formats").and_then(|x| x.as_array_mut()) {
            for key in ["formats", "adaptiveFormats"] {
                if let Some(list) = sd.get(key).and_then(|a| a.as_array()) {
                    for item in list {
                        let Some(stream_u) = item.get("url").and_then(|u| u.as_str()) else {
                            continue;
                        };
                        if !looks_like_http_url(stream_u) {
                            continue;
                        }
                        let mut cloned = item.clone();
                        if cloned.get("format_id").is_none() {
                            if let Some(itag) = cloned.get("itag").and_then(|i| i.as_u64()) {
                                cloned["format_id"] = serde_json::Value::String(itag.to_string());
                            }
                        }
                        if cloned.get("filesize").is_none() {
                            if let Some(bytes) = cloned.get("contentLength").and_then(|c| {
                                c.as_str()
                                    .and_then(|s| s.parse::<u64>().ok())
                                    .or_else(|| c.as_u64())
                            }) {
                                cloned["filesize"] = serde_json::Value::from(bytes);
                            }
                        }
                        let avg_kbps = cloned
                            .get("averageBitrate")
                            .or_else(|| cloned.get("bitrate"))
                            .and_then(|b| b.as_u64())
                            .map(|b| (b as f64) / 1000.0);
                        if let Some(kbps) = avg_kbps {
                            if cloned.get("abr").is_none() {
                                cloned["abr"] = serde_json::Value::from(kbps);
                            }
                            if cloned.get("tbr").is_none() {
                                cloned["tbr"] = serde_json::Value::from(kbps);
                            }
                        }
                        if let Some(mime) = cloned
                            .get("mimeType")
                            .and_then(|m| m.as_str())
                            .map(str::to_string)
                        {
                            let codec_part = mime
                                .split("codecs=\"")
                                .nth(1)
                                .and_then(|s| s.split('"').next())
                                .unwrap_or(&mime)
                                .to_string();
                            cloned["ext"] = serde_json::Value::String(
                                if mime.contains("webm") {
                                    "webm"
                                } else if mime.starts_with("audio/mp4") {
                                    "m4a"
                                } else {
                                    "mp4"
                                }
                                .into(),
                            );
                            if mime.starts_with("audio/") {
                                cloned["vcodec"] = serde_json::Value::String("none".into());
                                cloned["acodec"] = serde_json::Value::String(codec_part);
                            } else if mime.starts_with("video/") {
                                cloned["vcodec"] = serde_json::Value::String(codec_part);
                                cloned["acodec"] = serde_json::Value::String(
                                    if key == "formats" { "aac" } else { "none" }.into(),
                                );
                            }
                        }
                        arr.push(cloned);
                    }
                }
            }
        }
        let headers = vec![format!("User-Agent: {client_ua}")];
        let (mut v_quals, mut a_quals, preview_url) = parse_ytdlp_formats(&combined, &headers);
        for vq in &mut v_quals {
            vq.is_ytdlp_format_id = false;
        }
        for aq in &mut a_quals {
            aq.is_ytdlp_format_id = false;
        }
        if !v_quals.is_empty() || !a_quals.is_empty() || hls_manifest.is_some() {
            let direct = preview_url.or(hls_manifest);
            let preview_audio = v_quals.first().and_then(|vq| vq.audio_stream_url.clone());
            return Some(UrlInspectionResult {
                source_url: clean_url.to_string(),
                platform: PlatformKind::YouTube,
                title: title.clone(),
                is_playlist: false,
                direct_media_url: direct.clone(),
                entries: vec![DetectedPlaylistEntry {
                    title,
                    url: direct.unwrap_or_else(|| clean_url.to_string()),
                    duration_s,
                    quality_label: v_quals.first().map(|q| q.label.clone()),
                    selected: true,
                    thumbnail_url: Some(thumb.clone()),
                    author: author.clone(),
                }],
                note: None,
                author,
                duration_s,
                thumbnail_url: Some(thumb),
                preview_audio_url: preview_audio,
                http_headers: headers,
                extractor_badge: format!(
                    "YouTube Native · {} video · {} audio",
                    v_quals.len(),
                    a_quals.len()
                ),
                video_qualities: v_quals,
                audio_qualities: a_quals,
                detected_assets: Vec::new(),
            });
        }
    }
    // oEmbed metadata fallback
    let oe_url = format!(
        "https://www.youtube.com/oembed?url=https://www.youtube.com/watch?v={vid}&format=json"
    );
    let oe = ureq::get(&oe_url)
        .set("User-Agent", user_agent)
        .call()
        .ok()?
        .into_json::<serde_json::Value>()
        .ok()?;
    Some(UrlInspectionResult {
        source_url: clean_url.to_string(),
        platform: PlatformKind::YouTube,
        title: oe
            .get("title")
            .and_then(|t| t.as_str())
            .unwrap_or("YouTube Video")
            .to_string(),
        is_playlist: false,
        direct_media_url: None,
        entries: Vec::new(),
        note: Some("Install yt-dlp for protected YouTube streams".into()),
        author: oe
            .get("author_name")
            .and_then(|a| a.as_str())
            .map(str::to_string),
        duration_s: None,
        thumbnail_url: oe
            .get("thumbnail_url")
            .and_then(|t| t.as_str())
            .map(str::to_string),
        preview_audio_url: None,
        http_headers: Vec::new(),
        video_qualities: Vec::new(),
        audio_qualities: Vec::new(),
        extractor_badge: "YouTube Metadata".into(),
        detected_assets: Vec::new(),
    })
}

fn extract_reddit_native(clean_url: &str) -> Option<UrlInspectionResult> {
    let resp = ureq::get(clean_url)
        .set("User-Agent", DEFAULT_DESKTOP_UA)
        .timeout(std::time::Duration::from_secs(12))
        .call()
        .ok()?;
    let final_url = resp
        .get_url()
        .split('?')
        .next()
        .unwrap_or(clean_url)
        .trim_end_matches('/')
        .to_string();
    let json_url = format!("{final_url}.json?raw_json=1");
    let v: serde_json::Value = ureq::get(&json_url)
        .set("User-Agent", DEFAULT_DESKTOP_UA)
        .timeout(std::time::Duration::from_secs(12))
        .call()
        .ok()?
        .into_json()
        .ok()?;
    let post = v
        .get(0)?
        .get("data")?
        .get("children")?
        .get(0)?
        .get("data")?;
    let title = post
        .get("title")
        .and_then(|t| t.as_str())
        .unwrap_or("Reddit Post")
        .to_string();
    let author = post
        .get("author")
        .and_then(|a| a.as_str())
        .map(|a| format!("u/{a}"));
    let thumb = post
        .get("preview")
        .and_then(|p| p.get("images"))
        .and_then(|i| i.get(0))
        .and_then(|i| i.get("source"))
        .and_then(|s| s.get("url"))
        .and_then(|u| u.as_str())
        .map(html_unescape);

    let mut detected_assets = Vec::new();
    let mut seen_urls = std::collections::HashSet::new();
    // Collect gallery images from media_metadata
    if let Some(meta) = post.get("media_metadata").and_then(|m| m.as_object()) {
        for (idx, (_, item)) in meta.iter().enumerate() {
            if let Some(u) = item
                .get("s")
                .and_then(|s| s.get("u").or_else(|| s.get("gif")))
                .and_then(|s| s.as_str())
                .map(html_unescape)
                .filter(|u| looks_like_http_url(u))
            {
                if seen_urls.insert(u.clone()) {
                    let ext = url_ext_lower(&u);
                    detected_assets.push(DetectedAsset {
                        id: format!("reddit_img_{idx}"),
                        kind: MediaAssetKind::Image,
                        title: format!("{title} (#{})", idx + 1),
                        thumbnail_url: Some(u.clone()),
                        url: u,
                        ext: if ext.is_empty() { "jpg".into() } else { ext },
                        mime_type: None,
                        size_bytes: None,
                        width: item
                            .get("s")
                            .and_then(|s| s.get("x"))
                            .and_then(|x| x.as_u64())
                            .map(|n| n as u32),
                        height: item
                            .get("s")
                            .and_then(|s| s.get("y"))
                            .and_then(|y| y.as_u64())
                            .map(|n| n as u32),
                        source: "Reddit Gallery".into(),
                        http_headers: Vec::new(),
                        selected: true,
                    });
                }
            }
        }
    }
    if let Some(dest) = post
        .get("url_overridden_by_dest")
        .and_then(|u| u.as_str())
        .map(html_unescape)
        .filter(|u| looks_like_http_url(u))
    {
        if classify_asset_kind_from_url(&dest, None) == Some(MediaAssetKind::Image)
            && seen_urls.insert(dest.clone())
        {
            let ext = url_ext_lower(&dest);
            detected_assets.push(DetectedAsset {
                id: "reddit_dest_img".into(),
                kind: MediaAssetKind::Image,
                title: title.clone(),
                thumbnail_url: Some(dest.clone()),
                url: dest,
                ext: if ext.is_empty() { "jpg".into() } else { ext },
                mime_type: None,
                size_bytes: None,
                width: None,
                height: None,
                source: "Reddit Image".into(),
                http_headers: Vec::new(),
                selected: true,
            });
        }
    }

    let rv_opt = post
        .get("secure_media")
        .and_then(|m| m.get("reddit_video"))
        .or_else(|| post.get("media").and_then(|m| m.get("reddit_video")))
        .or_else(|| {
            post.get("crosspost_parent_list")
                .and_then(|c| c.get(0))
                .and_then(|p| p.get("secure_media"))
                .and_then(|m| m.get("reddit_video"))
        });

    if let Some(rv) = rv_opt {
        if let Some(fallback) = rv
            .get("fallback_url")
            .and_then(|u| u.as_str())
            .map(str::to_string)
        {
            let duration_s = rv.get("duration").and_then(|d| d.as_f64());
            let h = rv.get("height").and_then(|x| x.as_u64()).map(|x| x as u32);
            let w = rv.get("width").and_then(|x| x.as_u64()).map(|x| x as u32);
            let mut audio_url = None;
            if let Some((base_dir, _)) = fallback.rsplit_once('/') {
                for cand in ["DASH_AUDIO_128.mp4", "DASH_AUDIO_64.mp4", "DASH_audio.mp4"] {
                    let test_u = format!("{base_dir}/{cand}");
                    if ureq::head(&test_u)
                        .set("User-Agent", DEFAULT_DESKTOP_UA)
                        .call()
                        .is_ok()
                    {
                        audio_url = Some(test_u);
                        break;
                    }
                }
            }
            let v_opt = VideoQualityOption {
                id: "reddit_best".into(),
                label: h.map(|hh| format!("{hh}p")).unwrap_or_else(|| "MP4".into()),
                width: w,
                height: h,
                fps: None,
                bitrate_kbps: None,
                codec: Some("H.264".into()),
                ext: "mp4".into(),
                file_size_bytes: None,
                stream_url: fallback.clone(),
                requires_muxing: audio_url.is_some(),
                audio_stream_url: audio_url.clone(),
                is_ytdlp_format_id: false,
                http_headers: Vec::new(),
            };
            let a_quals = if let Some(au) = &audio_url {
                vec![AudioQualityOption {
                    id: "reddit_a".into(),
                    label: "Reddit Audio · 128 kbps".into(),
                    bitrate_kbps: Some(128),
                    codec: Some("AAC".into()),
                    ext: "m4a".into(),
                    file_size_bytes: None,
                    stream_url: Some(au.clone()),
                    language: None,
                    is_ytdlp_format_id: false,
                    http_headers: Vec::new(),
                }]
            } else {
                Vec::new()
            };
            return Some(UrlInspectionResult {
                source_url: clean_url.to_string(),
                platform: PlatformKind::Reddit,
                title: title.clone(),
                is_playlist: false,
                direct_media_url: Some(fallback.clone()),
                entries: vec![DetectedPlaylistEntry {
                    title,
                    url: fallback,
                    duration_s,
                    quality_label: Some(v_opt.label.clone()),
                    selected: true,
                    thumbnail_url: thumb.clone(),
                    author: author.clone(),
                }],
                note: None,
                author,
                duration_s,
                thumbnail_url: thumb,
                preview_audio_url: audio_url,
                http_headers: Vec::new(),
                video_qualities: vec![v_opt],
                audio_qualities: a_quals,
                extractor_badge: "Reddit Native".into(),
                detected_assets,
            });
        }
    }

    if !detected_assets.is_empty() {
        let first_url = detected_assets[0].url.clone();
        let eff_thumb = thumb.or_else(|| Some(first_url.clone()));
        return Some(UrlInspectionResult {
            source_url: clean_url.to_string(),
            platform: PlatformKind::Reddit,
            title: title.clone(),
            is_playlist: detected_assets.len() > 1,
            direct_media_url: Some(first_url),
            entries: Vec::new(),
            note: None,
            author,
            duration_s: None,
            thumbnail_url: eff_thumb,
            preview_audio_url: None,
            http_headers: Vec::new(),
            video_qualities: Vec::new(),
            audio_qualities: Vec::new(),
            extractor_badge: format!("Reddit · {} images", detected_assets.len()),
            detected_assets,
        });
    }
    None
}

fn extract_x_native(clean_url: &str) -> Option<UrlInspectionResult> {
    let idx = clean_url.find("/status/")? + "/status/".len();
    let tid: String = clean_url[idx..]
        .chars()
        .take_while(|c| c.is_ascii_digit())
        .collect();
    if tid.is_empty() {
        return None;
    }
    let api = format!("https://cdn.syndication.twimg.com/tweet-result?id={tid}&token=x");
    let v: serde_json::Value = ureq::get(&api)
        .set("User-Agent", DEFAULT_DESKTOP_UA)
        .timeout(std::time::Duration::from_secs(10))
        .call()
        .ok()?
        .into_json()
        .ok()?;
    let text = v
        .get("text")
        .and_then(|t| t.as_str())
        .unwrap_or("X Post")
        .chars()
        .take(100)
        .collect::<String>();
    let author = v
        .get("user")
        .and_then(|u| u.get("name"))
        .and_then(|n| n.as_str())
        .map(str::to_string);
    let media = v.get("mediaDetails")?.as_array()?;
    let mut thumb = None;
    let mut duration_s = None;
    let mut v_quals = Vec::new();
    let mut detected_assets = Vec::new();
    for (m_idx, m) in media.iter().enumerate() {
        if let Some(m_url) = m.get("media_url_https").and_then(|u| u.as_str()) {
            if thumb.is_none() {
                thumb = Some(m_url.to_string());
            }
            if m.get("type").and_then(|t| t.as_str()) == Some("photo") {
                let orig_url = if m_url.contains('?') {
                    m_url.to_string()
                } else {
                    format!("{m_url}?name=orig")
                };
                let ext = url_ext_lower(m_url);
                detected_assets.push(DetectedAsset {
                    id: format!("x_img_{m_idx}"),
                    kind: MediaAssetKind::Image,
                    title: if media.len() == 1 {
                        text.clone()
                    } else {
                        format!("{text} (#{})", m_idx + 1)
                    },
                    thumbnail_url: Some(m_url.to_string()),
                    url: orig_url,
                    ext: if ext.is_empty() { "jpg".into() } else { ext },
                    mime_type: None,
                    size_bytes: None,
                    width: None,
                    height: None,
                    source: "X Photo".into(),
                    http_headers: Vec::new(),
                    selected: true,
                });
            }
        }
        let Some(vi) = m.get("video_info") else {
            continue;
        };
        duration_s = vi
            .get("duration_millis")
            .and_then(|d| d.as_f64())
            .map(|d| d / 1000.0);
        if let Some(vars) = vi.get("variants").and_then(|x| x.as_array()) {
            for (j, var) in vars.iter().enumerate() {
                if var.get("content_type").and_then(|c| c.as_str()) == Some("video/mp4") {
                    if let Some(u) = var.get("url").and_then(|s| s.as_str()) {
                        let br = var
                            .get("bitrate")
                            .and_then(|b| b.as_u64())
                            .map(|b| (b / 1000) as u32);
                        v_quals.push(VideoQualityOption {
                            id: format!("x_{j}"),
                            label: br
                                .map(|b| format!("{b} kbps"))
                                .unwrap_or_else(|| "MP4".into()),
                            width: None,
                            height: None,
                            fps: None,
                            bitrate_kbps: br,
                            codec: Some("H.264".into()),
                            ext: "mp4".into(),
                            file_size_bytes: None,
                            stream_url: u.to_string(),
                            audio_stream_url: None,
                            requires_muxing: false,
                            is_ytdlp_format_id: false,
                            http_headers: Vec::new(),
                        });
                    }
                }
            }
        }
    }
    v_quals.sort_by_key(|q| std::cmp::Reverse(q.bitrate_kbps.unwrap_or(0)));
    if let Some(primary) = v_quals.first().map(|q| q.stream_url.clone()) {
        return Some(UrlInspectionResult {
            source_url: clean_url.to_string(),
            platform: PlatformKind::XTwitter,
            title: text.clone(),
            is_playlist: false,
            direct_media_url: Some(primary.clone()),
            entries: vec![DetectedPlaylistEntry {
                title: text,
                url: primary,
                duration_s,
                quality_label: v_quals.first().map(|q| q.label.clone()),
                selected: true,
                thumbnail_url: thumb.clone(),
                author: author.clone(),
            }],
            note: None,
            author,
            duration_s,
            thumbnail_url: thumb,
            preview_audio_url: None,
            http_headers: Vec::new(),
            extractor_badge: format!("X Native · {} qualities", v_quals.len()),
            video_qualities: v_quals,
            audio_qualities: Vec::new(),
            detected_assets,
        });
    }
    if !detected_assets.is_empty() {
        let first_url = detected_assets[0].url.clone();
        return Some(UrlInspectionResult {
            source_url: clean_url.to_string(),
            platform: PlatformKind::XTwitter,
            title: text,
            is_playlist: detected_assets.len() > 1,
            direct_media_url: Some(first_url),
            entries: Vec::new(),
            note: None,
            author,
            duration_s: None,
            thumbnail_url: thumb,
            preview_audio_url: None,
            http_headers: Vec::new(),
            extractor_badge: format!("X · {} images", detected_assets.len()),
            video_qualities: Vec::new(),
            audio_qualities: Vec::new(),
            detected_assets,
        });
    }
    None
}

fn extract_vimeo_native(clean_url: &str) -> Option<UrlInspectionResult> {
    let vid: String = clean_url
        .split('/')
        .rev()
        .find(|seg| !seg.is_empty() && seg.chars().all(|c| c.is_ascii_digit()))?
        .to_string();
    let cfg: serde_json::Value = ureq::get(&format!("https://player.vimeo.com/video/{vid}/config"))
        .set("User-Agent", DEFAULT_DESKTOP_UA)
        .set("Referer", "https://vimeo.com/")
        .timeout(std::time::Duration::from_secs(10))
        .call()
        .ok()?
        .into_json()
        .ok()?;
    let vobj = cfg.get("video");
    let title = vobj
        .and_then(|v| v.get("title"))
        .and_then(|t| t.as_str())
        .unwrap_or("Vimeo Video")
        .to_string();
    let duration_s = vobj
        .and_then(|v| v.get("duration"))
        .and_then(|d| d.as_f64());
    let author = vobj
        .and_then(|v| v.get("owner"))
        .and_then(|o| o.get("name"))
        .and_then(|n| n.as_str())
        .map(str::to_string);
    let thumb = vobj
        .and_then(|v| v.get("thumbs"))
        .and_then(|t| {
            t.get("1280")
                .or_else(|| t.get("640"))
                .or_else(|| t.get("base"))
        })
        .and_then(|u| u.as_str())
        .map(str::to_string);
    let prog = cfg
        .get("request")?
        .get("files")?
        .get("progressive")?
        .as_array()?;
    let mut v_quals = Vec::new();
    for (i, p) in prog.iter().enumerate() {
        let Some(u) = p.get("url").and_then(|s| s.as_str()) else {
            continue;
        };
        let h = p.get("height").and_then(|x| x.as_u64()).map(|x| x as u32);
        let w = p.get("width").and_then(|x| x.as_u64()).map(|x| x as u32);
        let fps = p.get("fps").and_then(|x| x.as_u64()).map(|x| x as u32);
        v_quals.push(VideoQualityOption {
            id: format!("vimeo_{i}"),
            label: p
                .get("quality")
                .and_then(|s| s.as_str())
                .map(str::to_string)
                .unwrap_or_else(|| h.map(|hh| format!("{hh}p")).unwrap_or_else(|| "MP4".into())),
            width: w,
            height: h,
            fps,
            bitrate_kbps: None,
            codec: Some("H.264".into()),
            ext: "mp4".into(),
            file_size_bytes: None,
            stream_url: u.to_string(),
            audio_stream_url: None,
            requires_muxing: false,
            is_ytdlp_format_id: false,
            http_headers: Vec::new(),
        });
    }
    v_quals.sort_by_key(|q| std::cmp::Reverse(q.height.unwrap_or(0)));
    let primary = v_quals.first()?.stream_url.clone();
    Some(UrlInspectionResult {
        source_url: clean_url.to_string(),
        platform: PlatformKind::Vimeo,
        title: title.clone(),
        is_playlist: false,
        direct_media_url: Some(primary.clone()),
        entries: vec![DetectedPlaylistEntry {
            title,
            url: primary,
            duration_s,
            quality_label: v_quals.first().map(|q| q.label.clone()),
            selected: true,
            thumbnail_url: thumb.clone(),
            author: author.clone(),
        }],
        note: None,
        author,
        duration_s,
        thumbnail_url: thumb,
        preview_audio_url: None,
        http_headers: Vec::new(),
        extractor_badge: format!("Vimeo Native · {} qualities", v_quals.len()),
        video_qualities: v_quals,
        audio_qualities: Vec::new(),
        detected_assets: Vec::new(),
    })
}

fn extract_dailymotion_native(clean_url: &str) -> Option<UrlInspectionResult> {
    let vid = clean_url
        .split(['/', '?'])
        .rfind(|s| !s.is_empty() && s.len() >= 5 && s.chars().all(|c| c.is_ascii_alphanumeric()))?;
    let v: serde_json::Value = ureq::get(&format!(
        "https://www.dailymotion.com/player/metadata/video/{vid}"
    ))
    .set("User-Agent", DEFAULT_DESKTOP_UA)
    .timeout(std::time::Duration::from_secs(10))
    .call()
    .ok()?
    .into_json()
    .ok()?;
    let title = v
        .get("title")
        .and_then(|t| t.as_str())
        .unwrap_or("Dailymotion Video")
        .to_string();
    let duration_s = v.get("duration").and_then(|d| d.as_f64());
    let author = v
        .get("owner")
        .and_then(|o| o.get("screenname"))
        .and_then(|s| s.as_str())
        .map(str::to_string);
    let thumb = v
        .get("posters")
        .and_then(|p| {
            p.get("1080")
                .or_else(|| p.get("720"))
                .or_else(|| p.get("480"))
        })
        .and_then(|u| u.as_str())
        .map(str::to_string);
    let quals = v.get("qualities")?.as_object()?;
    let mut v_quals = Vec::new();
    for (k, arr) in quals {
        let Some(items) = arr.as_array() else {
            continue;
        };
        for item in items {
            let Some(u) = item.get("url").and_then(|s| s.as_str()) else {
                continue;
            };
            if let Ok(h) = k.parse::<u32>() {
                v_quals.push(VideoQualityOption {
                    id: format!("dm_{h}"),
                    label: format!("{h}p"),
                    width: None,
                    height: Some(h),
                    fps: None,
                    bitrate_kbps: None,
                    codec: None,
                    ext: "mp4".into(),
                    file_size_bytes: None,
                    stream_url: u.to_string(),
                    audio_stream_url: None,
                    requires_muxing: false,
                    is_ytdlp_format_id: false,
                    http_headers: Vec::new(),
                });
            }
        }
    }
    v_quals.sort_by_key(|q| std::cmp::Reverse(q.height.unwrap_or(0)));
    let primary = v_quals.first()?.stream_url.clone();
    Some(UrlInspectionResult {
        source_url: clean_url.to_string(),
        platform: PlatformKind::Dailymotion,
        title: title.clone(),
        is_playlist: false,
        direct_media_url: Some(primary.clone()),
        entries: vec![DetectedPlaylistEntry {
            title,
            url: primary,
            duration_s,
            quality_label: v_quals.first().map(|q| q.label.clone()),
            selected: true,
            thumbnail_url: thumb.clone(),
            author: author.clone(),
        }],
        note: None,
        author,
        duration_s,
        thumbnail_url: thumb,
        preview_audio_url: None,
        http_headers: Vec::new(),
        extractor_badge: format!("Dailymotion · {} qualities", v_quals.len()),
        video_qualities: v_quals,
        audio_qualities: Vec::new(),
        detected_assets: Vec::new(),
    })
}

pub fn sanitize_filename(raw: &str) -> String {
    let cleaned: String = raw
        .chars()
        .map(|c| match c {
            '<' | '>' | ':' | '"' | '/' | '\\' | '|' | '?' | '*' => '_',
            c if c.is_control() => '_',
            c => c,
        })
        .collect();
    let trimmed = cleaned.trim().trim_matches('.');
    if trimmed.is_empty() {
        return "gx_download".into();
    }
    let truncated: String = trimmed.chars().take(120).collect();
    let upper = truncated.to_ascii_uppercase();
    let is_reserved = matches!(
        upper.as_str(),
        "CON"
            | "PRN"
            | "AUX"
            | "NUL"
            | "COM1"
            | "COM2"
            | "COM3"
            | "COM4"
            | "COM5"
            | "COM6"
            | "COM7"
            | "COM8"
            | "COM9"
            | "LPT1"
            | "LPT2"
            | "LPT3"
            | "LPT4"
            | "LPT5"
            | "LPT6"
            | "LPT7"
            | "LPT8"
            | "LPT9"
    );
    if is_reserved {
        format!("_{truncated}")
    } else {
        truncated
    }
}

pub fn unique_output_path(dir: &Path, stem: &str, ext: &str) -> PathBuf {
    let safe = sanitize_filename(stem);
    let first = dir.join(format!("{safe}.{ext}"));
    if !first.exists() {
        return first;
    }
    for i in 1..=999 {
        let cand = dir.join(format!("{safe} ({i}).{ext}"));
        if !cand.exists() {
            return cand;
        }
    }
    first
}

pub struct DownloadRequest<'a> {
    pub job_id: &'a str,
    pub url: &'a str,
    pub title_hint: &'a str,
    pub mode: DownloadMode,
    pub quality: DownloadQuality,
    pub selected_video: Option<VideoQualityOption>,
    pub audio_preset: AudioQualityPreset,
    pub selected_audio: Option<AudioQualityOption>,
    pub audio_format: AudioOutputFormat,
    pub video_format: VideoOutputFormat,
    pub asset_kind: Option<MediaAssetKind>,
    pub http_headers: &'a [String],
    pub output_dir: &'a Path,
    pub user_agent: &'a str,
    pub tools: Option<&'a Tools>,
    pub cancel: &'a Arc<AtomicBool>,
    pub tx: &'a mpsc::Sender<DownloadEvent>,
}

pub fn execute_download(req: DownloadRequest<'_>) -> Result<PathBuf, String> {
    let DownloadRequest {
        job_id,
        url,
        title_hint,
        mode,
        quality,
        selected_video,
        audio_preset,
        selected_audio,
        audio_format,
        video_format,
        asset_kind,
        http_headers,
        output_dir,
        user_agent,
        tools,
        cancel,
        tx,
    } = req;
    std::fs::create_dir_all(output_dir)
        .map_err(|e| format!("Could not create download folder: {e}"))?;
    let clean_url = normalize_input_url(url).unwrap_or_else(|| url.trim().to_string());
    let platform = classify_url(&clean_url);
    let is_direct_asset = matches!(
        asset_kind,
        Some(MediaAssetKind::Image | MediaAssetKind::File)
    ) || matches!(
        platform,
        PlatformKind::DirectImage | PlatformKind::DirectFile
    );
    let is_audio_mode = !is_direct_asset
        && (mode == DownloadMode::AudioOnly || quality == DownloadQuality::AudioOnly);

    let emit = |progress: f32, speed: &str, status: DownloadStatus, title: Option<String>| {
        let _ = tx.send(DownloadEvent::Progress {
            id: job_id.to_string(),
            progress,
            speed_text: speed.to_string(),
            status,
            title,
        });
    };

    emit(0.02, "Resolving…", DownloadStatus::Resolving, None);
    if cancel.load(Ordering::Relaxed) {
        return Err("Cancelled".into());
    }

    let has_native_selection = is_direct_asset
        || selected_video
            .as_ref()
            .is_some_and(|v| !v.is_ytdlp_format_id)
        || selected_audio
            .as_ref()
            .is_some_and(|a| !a.is_ytdlp_format_id);
    let is_youtube_single = platform == PlatformKind::YouTube
        && !is_probable_playlist_url(&clean_url)
        && extract_youtube_video_id(&clean_url).is_some();

    // Strategy 1: yt-dlp for social/video platforms or playlists (skip when native URLs or direct assets already selected)
    if !has_native_selection && !is_youtube_single {
        if let Some(ytdlp) = find_yt_dlp() {
            if !matches!(
                platform,
                PlatformKind::DirectVideo
                    | PlatformKind::DirectAudio
                    | PlatformKind::DirectImage
                    | PlatformKind::DirectFile
                    | PlatformKind::HlsPlaylist
                    | PlatformKind::DashManifest
            ) {
                let ext = if is_audio_mode {
                    audio_format.ext()
                } else {
                    video_format.ext()
                };
                let out_tpl = output_dir.join("%(title).100B [%(id)s].%(ext)s");
                let mut cmd = no_window_command(&ytdlp);
                if let Some(js_rt) = find_js_runtime_arg() {
                    cmd.args(["--js-runtimes", &js_rt]);
                }
                cmd.args(["--newline", "--no-playlist"]);

                if is_audio_mode {
                    let fmt_expr = selected_audio
                        .as_ref()
                        .filter(|a| a.is_ytdlp_format_id)
                        .map(|a| format!("{}/bestaudio/best", a.id))
                        .unwrap_or_else(|| "bestaudio/best".to_string());
                    let q_arg = audio_preset
                        .bitrate_kbps()
                        .map(|b| format!("{b}K"))
                        .unwrap_or_else(|| "0".to_string());
                    cmd.args([
                        "-f",
                        &fmt_expr,
                        "-x",
                        "--audio-format",
                        audio_format.ext(),
                        "--audio-quality",
                        &q_arg,
                    ]);
                } else {
                    let fmt_expr = if let Some(sv) =
                        selected_video.as_ref().filter(|v| v.is_ytdlp_format_id)
                    {
                        if let Some(sa) = selected_audio.as_ref().filter(|a| a.is_ytdlp_format_id) {
                            format!("{}+{}/{}+bestaudio/best", sv.id, sa.id, sv.id)
                        } else if sv.requires_muxing {
                            format!("{}+bestaudio/{}/best", sv.id, sv.id)
                        } else {
                            sv.id.clone()
                        }
                    } else {
                        quality.ytdlp_format_expr().to_string()
                    };
                    cmd.args(["-f", &fmt_expr, "--merge-output-format", video_format.ext()]);
                }

                cmd.args([
                    "-o",
                    &out_tpl.to_string_lossy(),
                    "--print",
                    "after_move:filepath",
                    &clean_url,
                ]);
                let fallback_tools = if tools.is_none() {
                    crate::media::find_tools_with_discovery(true)
                } else {
                    None
                };
                let eff_tools = tools.or(fallback_tools.as_ref());
                if let Some(t) = eff_tools {
                    if let Some(parent) = t.ffmpeg.parent() {
                        cmd.args(["--ffmpeg-location", &parent.to_string_lossy()]);
                    }
                }
                cmd.stdout(Stdio::piped()).stderr(Stdio::piped());
                let mut child = cmd
                    .spawn()
                    .map_err(|e| format!("Failed launching yt-dlp: {e}"))?;
                let stderr_handle = child.stderr.take().map(|err_pipe| {
                    std::thread::spawn(move || {
                        let mut buf = String::new();
                        let _ = BufReader::new(err_pipe).read_to_string(&mut buf);
                        buf
                    })
                });
                let stdout = child.stdout.take();
                let mut final_path: Option<PathBuf> = None;
                if let Some(out) = stdout {
                    let reader = BufReader::new(out);
                    for line in reader.lines().map_while(Result::ok) {
                        if cancel.load(Ordering::Relaxed) {
                            let _ = child.kill();
                            if let Some(h) = stderr_handle {
                                let _ = h.join();
                            }
                            return Err("Cancelled".into());
                        }
                        let trimmed = line.trim();
                        if let Some(pct) = parse_ytdlp_progress(trimmed) {
                            let spd = parse_ytdlp_speed(trimmed).unwrap_or_default();
                            emit(pct, &spd, DownloadStatus::Downloading, None);
                        } else if trimmed.starts_with("[ExtractAudio]")
                            || trimmed.starts_with("[Merger]")
                            || trimmed.starts_with("[ffmpeg]")
                        {
                            emit(0.96, "Processing…", DownloadStatus::Processing, None);
                        } else if Path::new(trimmed).is_file()
                            || trimmed.ends_with(&format!(".{ext}"))
                            || trimmed.ends_with(".mp4")
                            || trimmed.ends_with(".mkv")
                            || trimmed.ends_with(".webm")
                            || trimmed.ends_with(".m4a")
                            || trimmed.ends_with(".mp3")
                            || trimmed.ends_with(".opus")
                            || trimmed.ends_with(".flac")
                        {
                            final_path = Some(PathBuf::from(trimmed));
                        }
                    }
                }
                let status = child
                    .wait()
                    .map_err(|e| format!("yt-dlp wait failed: {e}"))?;
                let _stderr_text = stderr_handle
                    .and_then(|h| h.join().ok())
                    .unwrap_or_default();
                if status.success() {
                    if let Some(p) = final_path.filter(|p| p.is_file()) {
                        return Ok(p);
                    }
                    if let Some(latest) = newest_file_in_dir(output_dir) {
                        return Ok(latest);
                    }
                }
            }
        }
    }

    // Strategy 2: Resolve stream URLs using selected option or native extractor
    let mut resolved_audio_url: Option<String> = selected_audio
        .as_ref()
        .and_then(|a| a.stream_url.clone())
        .or_else(|| {
            selected_video
                .as_ref()
                .and_then(|v| v.audio_stream_url.clone())
        });
    let mut merged_headers: Vec<String> = http_headers.to_vec();
    if let Some(sv) = &selected_video {
        for h in &sv.http_headers {
            if !merged_headers.contains(h) {
                merged_headers.push(h.clone());
            }
        }
    }
    if let Some(sa) = &selected_audio {
        for h in &sa.http_headers {
            if !merged_headers.contains(h) {
                merged_headers.push(h.clone());
            }
        }
    }

    let resolved_url = if is_direct_asset {
        clean_url.clone()
    } else if is_audio_mode {
        if let Some(au) = &resolved_audio_url {
            au.clone()
        } else if matches!(
            platform,
            PlatformKind::DirectAudio | PlatformKind::DirectVideo | PlatformKind::HlsPlaylist
        ) {
            clean_url.clone()
        } else {
            let inspected = inspect_url(&clean_url, user_agent)?;
            for h in &inspected.http_headers {
                if !merged_headers.contains(h) {
                    merged_headers.push(h.clone());
                }
            }
            inspected
                .audio_qualities
                .first()
                .and_then(|a| a.stream_url.clone())
                .or(inspected.preview_audio_url)
                .or(inspected.direct_media_url)
                .or_else(|| inspected.entries.into_iter().next().map(|e| e.url))
                .ok_or_else(|| format!("No audio stream found on {}", platform.label()))?
        }
    } else if let Some(sv) = &selected_video {
        sv.stream_url.clone()
    } else if matches!(
        platform,
        PlatformKind::DirectVideo | PlatformKind::HlsPlaylist | PlatformKind::DashManifest
    ) {
        clean_url.clone()
    } else {
        let inspected = inspect_url(&clean_url, user_agent)?;
        for h in &inspected.http_headers {
            if !merged_headers.contains(h) {
                merged_headers.push(h.clone());
            }
        }
        let chosen_v = select_video_option(&inspected.video_qualities, quality);
        if resolved_audio_url.is_none() {
            resolved_audio_url = chosen_v
                .as_ref()
                .and_then(|v| v.audio_stream_url.clone())
                .or_else(|| {
                    inspected
                        .video_qualities
                        .first()
                        .and_then(|v| v.audio_stream_url.clone())
                })
                .or(inspected.preview_audio_url);
        }
        chosen_v
            .map(|v| v.stream_url)
            .or(inspected.direct_media_url)
            .or_else(|| inspected.entries.into_iter().next().map(|e| e.url))
            .ok_or_else(|| {
                format!(
                    "No direct video stream found on {}. Install yt-dlp for full platform support.",
                    platform.label()
                )
            })?
    };

    let effective_ua = extract_user_agent_header(&merged_headers).unwrap_or(user_agent);
    let resolved_kind = classify_url(&resolved_url);
    let fallback_tools;
    let eff_tools = if let Some(t) = tools {
        Some(t)
    } else {
        fallback_tools = crate::media::find_tools_with_discovery(true);
        fallback_tools.as_ref()
    };

    // Strategy 3: Audio extraction / transcode or paired video+audio muxing or HLS/DASH copy via FFmpeg
    let needs_ffmpeg = is_audio_mode
        || resolved_audio_url.is_some()
        || matches!(
            resolved_kind,
            PlatformKind::HlsPlaylist | PlatformKind::DashManifest
        );
    let is_manifest_stream = matches!(
        resolved_kind,
        PlatformKind::HlsPlaylist | PlatformKind::DashManifest
    );

    if needs_ffmpeg {
        if let Some(t) = eff_tools {
            if is_audio_mode {
                let out_file = unique_output_path(output_dir, title_hint, audio_format.ext());
                let is_m4a_source = resolved_url.contains("mime=audio%2Fmp4")
                    || resolved_url.contains("mime=audio/mp4")
                    || resolved_url.to_ascii_lowercase().contains(".m4a");
                if !is_manifest_stream {
                    let tmp_src = output_dir.join(format!(".gx_tmp_{job_id}_audio_src.tmp"));
                    let dl_res = download_http_to_file(
                        &resolved_url,
                        &tmp_src,
                        effective_ua,
                        &merged_headers,
                        cancel,
                        0.04,
                        0.85,
                        &emit,
                    );
                    if let Err(e) = dl_res {
                        let _ = std::fs::remove_file(&tmp_src);
                        return Err(e);
                    }
                    if audio_format == AudioOutputFormat::M4a
                        && audio_preset == AudioQualityPreset::Best
                        && is_m4a_source
                    {
                        if let Err(e) = std::fs::rename(&tmp_src, &out_file) {
                            let _ = std::fs::remove_file(&tmp_src);
                            return Err(format!("Failed saving audio file: {e}"));
                        }
                        return Ok(out_file);
                    }
                    emit(0.88, "Converting audio…", DownloadStatus::Processing, None);
                    let mut cmd = no_window_command(&t.ffmpeg);
                    cmd.args(["-y", "-i"]).arg(&tmp_src).args(["-vn", "-sn"]);
                    let kbps = audio_preset.bitrate_kbps().unwrap_or(256);
                    match audio_format {
                        AudioOutputFormat::M4a => {
                            cmd.args(["-c:a", "aac", "-b:a", &format!("{kbps}k")]);
                        }
                        AudioOutputFormat::Mp3 => {
                            cmd.args(["-c:a", "libmp3lame", "-b:a", &format!("{kbps}k")]);
                        }
                        AudioOutputFormat::Opus => {
                            cmd.args(["-c:a", "libopus", "-b:a", &format!("{kbps}k")]);
                        }
                        AudioOutputFormat::Flac => {
                            cmd.args(["-c:a", "flac"]);
                        }
                    }
                    cmd.arg(&out_file);
                    let res = run_ffmpeg_child(cmd, &out_file, cancel);
                    let _ = std::fs::remove_file(&tmp_src);
                    return res;
                }

                emit(0.15, "Extracting audio…", DownloadStatus::Processing, None);
                let mut cmd = no_window_command(&t.ffmpeg);
                cmd.args(["-y", "-user_agent", effective_ua]);
                append_ffmpeg_headers(&mut cmd, &merged_headers);
                cmd.args(["-i", &resolved_url, "-vn", "-sn"]);
                let kbps = audio_preset.bitrate_kbps().unwrap_or(256);
                match audio_format {
                    AudioOutputFormat::M4a => {
                        if audio_preset == AudioQualityPreset::Best && is_m4a_source {
                            cmd.args(["-c:a", "copy"]);
                        } else {
                            cmd.args(["-c:a", "aac", "-b:a", &format!("{kbps}k")]);
                        }
                    }
                    AudioOutputFormat::Mp3 => {
                        cmd.args(["-c:a", "libmp3lame", "-b:a", &format!("{kbps}k")]);
                    }
                    AudioOutputFormat::Opus => {
                        cmd.args(["-c:a", "libopus", "-b:a", &format!("{kbps}k")]);
                    }
                    AudioOutputFormat::Flac => {
                        cmd.args(["-c:a", "flac"]);
                    }
                }
                cmd.arg(&out_file);
                return run_ffmpeg_child(cmd, &out_file, cancel);
            }

            if let Some(audio_u) = &resolved_audio_url {
                let out_file = unique_output_path(output_dir, title_hint, video_format.ext());
                let is_m4a_audio = audio_u.contains("mime=audio%2Fmp4")
                    || audio_u.contains("mime=audio/mp4")
                    || audio_u.to_ascii_lowercase().contains(".m4a");
                if !is_manifest_stream {
                    let tmp_vid = output_dir.join(format!(".gx_tmp_{job_id}_vid.tmp"));
                    let tmp_aud = output_dir.join(format!(".gx_tmp_{job_id}_aud.tmp"));
                    if let Err(e) = download_http_to_file(
                        &resolved_url,
                        &tmp_vid,
                        effective_ua,
                        &merged_headers,
                        cancel,
                        0.04,
                        0.68,
                        &emit,
                    ) {
                        let _ = std::fs::remove_file(&tmp_vid);
                        return Err(e);
                    }
                    if let Err(e) = download_http_to_file(
                        audio_u,
                        &tmp_aud,
                        effective_ua,
                        &merged_headers,
                        cancel,
                        0.68,
                        0.90,
                        &emit,
                    ) {
                        let _ = std::fs::remove_file(&tmp_vid);
                        let _ = std::fs::remove_file(&tmp_aud);
                        return Err(e);
                    }
                    emit(
                        0.92,
                        "Muxing video & audio…",
                        DownloadStatus::Processing,
                        None,
                    );
                    let mut cmd = no_window_command(&t.ffmpeg);
                    cmd.args(["-y", "-i"])
                        .arg(&tmp_vid)
                        .args(["-i"])
                        .arg(&tmp_aud)
                        .args(["-c:v", "copy"]);
                    if audio_preset == AudioQualityPreset::Best
                        && is_m4a_audio
                        && video_format != VideoOutputFormat::Webm
                    {
                        cmd.args(["-c:a", "copy"]);
                    } else if video_format == VideoOutputFormat::Webm {
                        let kbps = audio_preset.bitrate_kbps().unwrap_or(160);
                        cmd.args(["-c:a", "libopus", "-b:a", &format!("{kbps}k")]);
                    } else {
                        let kbps = audio_preset.bitrate_kbps().unwrap_or(192);
                        cmd.args(["-c:a", "aac", "-b:a", &format!("{kbps}k")]);
                    }
                    if video_format == VideoOutputFormat::Mp4 {
                        cmd.args(["-movflags", "+faststart"]);
                    }
                    cmd.arg(&out_file);
                    let res = run_ffmpeg_child(cmd, &out_file, cancel);
                    let _ = std::fs::remove_file(&tmp_vid);
                    let _ = std::fs::remove_file(&tmp_aud);
                    return res;
                }

                emit(
                    0.18,
                    "Muxing video & audio…",
                    DownloadStatus::Downloading,
                    None,
                );
                let mut cmd = no_window_command(&t.ffmpeg);
                cmd.args(["-y", "-user_agent", effective_ua]);
                append_ffmpeg_headers(&mut cmd, &merged_headers);
                cmd.args(["-i", &resolved_url, "-user_agent", effective_ua]);
                append_ffmpeg_headers(&mut cmd, &merged_headers);
                cmd.args(["-i", audio_u, "-c:v", "copy"]);
                if audio_preset == AudioQualityPreset::Best
                    && is_m4a_audio
                    && video_format != VideoOutputFormat::Webm
                {
                    cmd.args(["-c:a", "copy"]);
                } else if video_format == VideoOutputFormat::Webm {
                    let kbps = audio_preset.bitrate_kbps().unwrap_or(160);
                    cmd.args(["-c:a", "libopus", "-b:a", &format!("{kbps}k")]);
                } else {
                    let kbps = audio_preset.bitrate_kbps().unwrap_or(192);
                    cmd.args(["-c:a", "aac", "-b:a", &format!("{kbps}k")]);
                }
                if video_format == VideoOutputFormat::Mp4 {
                    cmd.args(["-movflags", "+faststart"]);
                }
                cmd.arg(&out_file);
                return run_ffmpeg_child(cmd, &out_file, cancel);
            }

            if is_manifest_stream {
                let out_file = unique_output_path(output_dir, title_hint, video_format.ext());
                emit(0.08, "Muxing stream…", DownloadStatus::Downloading, None);
                let mut cmd = no_window_command(&t.ffmpeg);
                cmd.args(["-y", "-user_agent", effective_ua]);
                append_ffmpeg_headers(&mut cmd, &merged_headers);
                cmd.args(["-i", &resolved_url, "-c", "copy", "-bsf:a", "aac_adtstoasc"]);
                if video_format == VideoOutputFormat::Mp4 {
                    cmd.args(["-movflags", "+faststart"]);
                }
                cmd.arg(&out_file);
                return run_ffmpeg_child(cmd, &out_file, cancel);
            }
        } else if is_manifest_stream {
            return Err("FFmpeg is required to download HLS/DASH streams".to_string());
        }
    }

    // Strategy 4: Direct HTTP streaming download (with automatic Content-Type / Content-Disposition extension detection)
    let tmp_part = output_dir.join(format!(".gx_tmp_{job_id}.part"));
    let dl_meta = download_http_to_file_with_meta(
        &resolved_url,
        &tmp_part,
        effective_ua,
        &merged_headers,
        cancel,
        0.02,
        0.99,
        &emit,
    );
    let meta = match dl_meta {
        Ok(m) => m,
        Err(e) => {
            let _ = std::fs::remove_file(&tmp_part);
            return Err(e);
        }
    };
    let disp_stem = meta
        .disposition_filename
        .as_deref()
        .and_then(|n| Path::new(n).file_stem().and_then(|s| s.to_str()))
        .map(str::to_string);
    let effective_stem = if !title_hint.trim().is_empty() {
        title_hint
    } else if let Some(ds) = disp_stem.as_deref() {
        ds
    } else {
        "gx_download"
    };
    let detected_ext = meta
        .disposition_filename
        .as_deref()
        .map(url_ext_lower)
        .filter(|e| !e.is_empty())
        .unwrap_or_else(|| {
            let ct_ext = guess_extension(&resolved_url, &meta.content_type);
            if ct_ext == "mp4" && asset_kind == Some(MediaAssetKind::Image) {
                "jpg".into()
            } else if ct_ext == "mp4" && asset_kind == Some(MediaAssetKind::File) {
                "bin".into()
            } else {
                ct_ext
            }
        });
    let out_file = unique_output_path(output_dir, effective_stem, &detected_ext);
    if let Err(e) = std::fs::rename(&tmp_part, &out_file) {
        if let Err(copy_err) = std::fs::copy(&tmp_part, &out_file) {
            let _ = std::fs::remove_file(&tmp_part);
            return Err(format!("Failed saving downloaded file: {e}; {copy_err}"));
        }
        let _ = std::fs::remove_file(&tmp_part);
    }
    Ok(out_file)
}

struct DownloadedHttpMeta {
    content_type: String,
    disposition_filename: Option<String>,
}

fn parse_content_disposition_filename(header_val: &str) -> Option<String> {
    for part in header_val.split(';') {
        let trimmed = part.trim();
        let low = trimmed.to_ascii_lowercase();
        if low.starts_with("filename*=") {
            let val = trimmed.split_once('=').map(|x| x.1).unwrap_or("").trim();
            let clean = val
                .strip_prefix("UTF-8''")
                .or_else(|| val.strip_prefix("utf-8''"))
                .unwrap_or(val)
                .trim_matches('"');
            if !clean.is_empty() {
                return Some(clean.to_string());
            }
        } else if low.starts_with("filename=") {
            let val = trimmed
                .split_once('=')
                .map(|x| x.1)
                .unwrap_or("")
                .trim()
                .trim_matches('"');
            if !val.is_empty() {
                return Some(val.to_string());
            }
        }
    }
    None
}

fn parse_content_range_total(header_val: &str) -> Option<u64> {
    let trimmed = header_val.trim();
    let (unit_and_span, total_str) = trimmed.split_once('/')?;
    if !unit_and_span
        .trim()
        .to_ascii_lowercase()
        .starts_with("bytes 0-")
    {
        return None;
    }
    total_str.trim().parse::<u64>().ok().filter(|&t| t > 0)
}

#[allow(clippy::too_many_arguments)]
fn download_http_to_file<F>(
    url: &str,
    out_file: &Path,
    effective_ua: &str,
    headers: &[String],
    cancel: &Arc<AtomicBool>,
    progress_min: f32,
    progress_max: f32,
    emit: &F,
) -> Result<(), String>
where
    F: Fn(f32, &str, DownloadStatus, Option<String>),
{
    download_http_to_file_with_meta(
        url,
        out_file,
        effective_ua,
        headers,
        cancel,
        progress_min,
        progress_max,
        emit,
    )
    .map(|_| ())
}

#[allow(clippy::too_many_arguments)]
fn download_http_to_file_with_meta<F>(
    url: &str,
    out_file: &Path,
    effective_ua: &str,
    headers: &[String],
    cancel: &Arc<AtomicBool>,
    progress_min: f32,
    progress_max: f32,
    emit: &F,
) -> Result<DownloadedHttpMeta, String>
where
    F: Fn(f32, &str, DownloadStatus, Option<String>),
{
    const RANGE_CHUNK_BYTES: u64 = 2 * 1024 * 1024;
    let agent = ureq::AgentBuilder::new()
        .timeout_connect(std::time::Duration::from_secs(15))
        .timeout_read(std::time::Duration::from_secs(30))
        .timeout_write(std::time::Duration::from_secs(15))
        .build();

    let build_request = |range_header: Option<&str>| {
        let mut req = agent.get(url).set("User-Agent", effective_ua);
        for h in headers {
            if let Some((k, v)) = h.split_once(':') {
                let kt = k.trim();
                if !kt.eq_ignore_ascii_case("user-agent") && !kt.eq_ignore_ascii_case("range") {
                    req = req.set(kt, v.trim());
                }
            }
        }
        if let Some(r) = range_header {
            req = req.set("Range", r);
        }
        req
    };

    let url_has_range = url.contains("&range=") || url.contains("?range=");
    let first_range = if url_has_range {
        None
    } else {
        Some(format!("bytes=0-{}", RANGE_CHUNK_BYTES - 1))
    };
    let resp = match build_request(first_range.as_deref()).call() {
        Ok(r) => r,
        Err(ureq::Error::Status(code, _))
            if first_range.is_some() && matches!(code, 400 | 416 | 501) =>
        {
            build_request(None)
                .call()
                .map_err(|e| format!("Download request failed: {e}"))?
        }
        Err(e) => return Err(format!("Download request failed: {e}")),
    };

    let resp_content_type = resp.content_type().to_ascii_lowercase();
    let resp_disposition_name = resp
        .header("Content-Disposition")
        .and_then(parse_content_disposition_filename);

    let range_total_bytes = if resp.status() == 206 {
        resp.header("Content-Range")
            .and_then(parse_content_range_total)
    } else {
        None
    };
    let total_bytes: Option<u64> = range_total_bytes.or_else(|| {
        resp.header("Content-Length")
            .and_then(|s| s.parse::<u64>().ok())
            .filter(|&t| t > 0)
    });

    let mut file = std::fs::File::create(out_file)
        .map_err(|e| format!("Could not create output file: {e}"))?;
    let mut buf = [0u8; 64 * 1024];
    let mut downloaded = 0u64;
    let started = std::time::Instant::now();
    let mut last_emit = std::time::Instant::now();

    let mut stream_body_into_file = |mut reader: Box<dyn std::io::Read + Send + Sync>,
                                     downloaded: &mut u64|
     -> Result<u64, String> {
        let mut chunk_read = 0u64;
        loop {
            if cancel.load(Ordering::Relaxed) {
                return Err("Cancelled".into());
            }
            let n = reader
                .read(&mut buf)
                .map_err(|e| format!("Read stream failed: {e}"))?;
            if n == 0 {
                break;
            }
            file.write_all(&buf[..n])
                .map_err(|e| format!("Write file failed: {e}"))?;
            *downloaded += n as u64;
            chunk_read += n as u64;
            if last_emit.elapsed().as_millis() >= 180 {
                let elapsed = started.elapsed().as_secs_f64().max(0.1);
                let bps = *downloaded as f64 / elapsed;
                let spd = if let Some(tot) = total_bytes {
                    format!(
                        "{} / {} · {:.1} MB/s",
                        format_compact_bytes(*downloaded),
                        format_compact_bytes(tot),
                        bps / (1024.0 * 1024.0)
                    )
                } else {
                    format!("{:.1} MB/s", bps / (1024.0 * 1024.0))
                };
                let raw = total_bytes
                    .map(|t| (*downloaded as f64 / t as f64).clamp(0.0, 1.0) as f32)
                    .unwrap_or(0.5);
                let prog = progress_min + raw * (progress_max - progress_min);
                emit(prog, &spd, DownloadStatus::Downloading, None);
                last_emit = std::time::Instant::now();
            }
        }
        Ok(chunk_read)
    };

    if let Err(err) = stream_body_into_file(resp.into_reader(), &mut downloaded) {
        drop(file);
        let _ = std::fs::remove_file(out_file);
        return Err(err);
    }

    if let Some(total) = range_total_bytes {
        while downloaded < total {
            if cancel.load(Ordering::Relaxed) {
                drop(file);
                let _ = std::fs::remove_file(out_file);
                return Err("Cancelled".into());
            }
            let end = (downloaded + RANGE_CHUNK_BYTES - 1).min(total - 1);
            let range_hdr = format!("bytes={downloaded}-{end}");
            let chunk_resp = build_request(Some(&range_hdr)).call().map_err(|e| {
                let _ = std::fs::remove_file(out_file);
                format!("Download chunk request failed: {e}")
            })?;
            if chunk_resp.status() != 206 && chunk_resp.status() != 200 {
                let code = chunk_resp.status();
                drop(file);
                let _ = std::fs::remove_file(out_file);
                return Err(format!("Unexpected HTTP status {code} for {range_hdr}"));
            }
            match stream_body_into_file(chunk_resp.into_reader(), &mut downloaded) {
                Ok(0) => {
                    drop(file);
                    let _ = std::fs::remove_file(out_file);
                    return Err("Unexpected EOF while downloading range chunk".into());
                }
                Ok(_) => {}
                Err(err) => {
                    drop(file);
                    let _ = std::fs::remove_file(out_file);
                    return Err(err);
                }
            }
        }
    }
    Ok(DownloadedHttpMeta {
        content_type: resp_content_type,
        disposition_filename: resp_disposition_name,
    })
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct ResolvedLinkStream {
    pub canonical_url: String,
    pub platform_label: String,
    pub title: String,
    pub duration_ms: i64,
    pub stream_url: String,
    pub audio_url: Option<String>,
    pub http_headers: Vec<String>,
}

pub fn pick_jam_stream_from_inspection(
    info: &UrlInspectionResult,
) -> Result<ResolvedLinkStream, String> {
    let selected = select_video_option(&info.video_qualities, DownloadQuality::P1080)
        .or_else(|| info.video_qualities.first().cloned());
    let stream_url = selected
        .as_ref()
        .map(|v| v.stream_url.clone())
        .or_else(|| info.direct_media_url.clone())
        .filter(|u| looks_like_http_url(u))
        .ok_or_else(|| {
            info.note
                .clone()
                .unwrap_or_else(|| "No playable stream URL found for this link".into())
        })?;
    let audio_url = selected
        .as_ref()
        .and_then(|v| v.audio_stream_url.clone())
        .or_else(|| {
            info.audio_qualities
                .first()
                .and_then(|a| a.stream_url.clone())
        })
        .or_else(|| info.preview_audio_url.clone());
    let headers = selected
        .as_ref()
        .filter(|v| !v.http_headers.is_empty())
        .map(|v| v.http_headers.clone())
        .unwrap_or_else(|| info.http_headers.clone());
    let duration_ms = info
        .duration_s
        .filter(|d| d.is_finite() && *d > 0.0)
        .map(|d| (d * 1000.0).round() as i64)
        .unwrap_or(0);
    let title = if info.title.trim().is_empty() {
        format!("{} Stream", info.platform.label())
    } else {
        info.title.trim().to_string()
    };
    Ok(ResolvedLinkStream {
        canonical_url: info.source_url.clone(),
        platform_label: info.platform.label().to_string(),
        title,
        duration_ms,
        stream_url,
        audio_url,
        http_headers: headers,
    })
}

pub fn resolve_link_for_jam(raw_url: &str, user_agent: &str) -> Result<ResolvedLinkStream, String> {
    let clean = normalize_input_url(raw_url)
        .ok_or_else(|| "Enter a valid http:// or https:// link".to_string())?;
    let platform = classify_url(&clean);
    match inspect_url(&clean, user_agent) {
        Ok(info) => pick_jam_stream_from_inspection(&info),
        Err(err) => {
            if matches!(
                platform,
                PlatformKind::DirectVideo | PlatformKind::HlsPlaylist | PlatformKind::DashManifest
            ) {
                let title = clean
                    .rsplit('/')
                    .next()
                    .and_then(|s| s.split('?').next())
                    .filter(|s| !s.is_empty())
                    .unwrap_or(platform.label())
                    .to_string();
                Ok(ResolvedLinkStream {
                    canonical_url: clean.clone(),
                    platform_label: platform.label().to_string(),
                    title,
                    duration_ms: 0,
                    stream_url: clean,
                    audio_url: None,
                    http_headers: Vec::new(),
                })
            } else {
                Err(err)
            }
        }
    }
}

fn select_video_option(
    options: &[VideoQualityOption],
    target: DownloadQuality,
) -> Option<VideoQualityOption> {
    if options.is_empty() {
        return None;
    }
    if let Some(max_h) = target.max_height() {
        let with_h: Vec<&VideoQualityOption> =
            options.iter().filter(|o| o.height.is_some()).collect();
        if !with_h.is_empty() {
            if let Some(best) = with_h
                .iter()
                .filter(|o| o.height.unwrap_or(0) <= max_h)
                .max_by_key(|o| (o.height.unwrap_or(0), o.bitrate_kbps.unwrap_or(0)))
            {
                return Some((*best).clone());
            }
            if let Some(smallest) = with_h.iter().min_by_key(|o| o.height.unwrap_or(u32::MAX)) {
                return Some((*smallest).clone());
            }
        }
    }
    options.first().cloned()
}

fn extract_user_agent_header(headers: &[String]) -> Option<&str> {
    headers.iter().find_map(|h| {
        let (k, v) = h.split_once(':')?;
        if k.trim().eq_ignore_ascii_case("user-agent") {
            let trimmed = v.trim();
            if !trimmed.is_empty() {
                return Some(trimmed);
            }
        }
        None
    })
}

fn append_ffmpeg_headers(cmd: &mut Command, headers: &[String]) {
    let filtered: Vec<String> = headers
        .iter()
        .filter(|h| !h.to_ascii_lowercase().starts_with("user-agent:"))
        .cloned()
        .collect();
    if !filtered.is_empty() {
        let joined = format!("{}\r\n", filtered.join("\r\n"));
        cmd.args(["-headers", &joined]);
    }
}

fn run_ffmpeg_child(
    mut cmd: Command,
    out_file: &Path,
    cancel: &Arc<AtomicBool>,
) -> Result<PathBuf, String> {
    let mut child = cmd
        .stdout(Stdio::null())
        .stderr(Stdio::piped())
        .spawn()
        .map_err(|e| format!("Failed launching ffmpeg: {e}"))?;
    let stderr_handle = child.stderr.take().map(|err_pipe| {
        std::thread::spawn(move || {
            let mut buf = String::new();
            let _ = BufReader::new(err_pipe).read_to_string(&mut buf);
            buf
        })
    });
    loop {
        if cancel.load(Ordering::Relaxed) {
            let _ = child.kill();
            if let Some(h) = stderr_handle {
                let _ = h.join();
            }
            let _ = std::fs::remove_file(out_file);
            return Err("Cancelled".into());
        }
        match child.try_wait() {
            Ok(Some(st)) => {
                let stderr_text = stderr_handle
                    .and_then(|h| h.join().ok())
                    .unwrap_or_default();
                if st.success() && out_file.is_file() {
                    return Ok(out_file.to_path_buf());
                }
                let detail = stderr_text
                    .lines()
                    .rev()
                    .find(|l| !l.trim().is_empty())
                    .map(str::trim)
                    .unwrap_or("FFmpeg processing failed");
                return Err(detail.to_string());
            }
            Ok(None) => std::thread::sleep(std::time::Duration::from_millis(180)),
            Err(e) => return Err(format!("FFmpeg error: {e}")),
        }
    }
}

fn guess_extension(url: &str, content_type: &str) -> String {
    let ct = content_type.to_ascii_lowercase();
    let ext_from_url = url_ext_lower(url);
    if !ext_from_url.is_empty()
        && ext_from_url != "php"
        && ext_from_url != "html"
        && ext_from_url != "htm"
        && ext_from_url != "asp"
        && ext_from_url != "aspx"
    {
        return ext_from_url;
    }
    // Check query param like ?format=jpg or ?ext=png
    let q_low = url.to_ascii_lowercase();
    for (needle, ext) in [
        ("format=jpg", "jpg"),
        ("format=jpeg", "jpg"),
        ("format=png", "png"),
        ("format=webp", "webp"),
        ("format=gif", "gif"),
        ("format=avif", "avif"),
    ] {
        if q_low.contains(needle) {
            return ext.into();
        }
    }
    if ct.contains("image/jpeg") || ct.contains("image/jpg") {
        "jpg".into()
    } else if ct.contains("image/png") {
        "png".into()
    } else if ct.contains("image/webp") {
        "webp".into()
    } else if ct.contains("image/gif") {
        "gif".into()
    } else if ct.contains("image/avif") {
        "avif".into()
    } else if ct.contains("image/svg") {
        "svg".into()
    } else if ct.contains("image/bmp") {
        "bmp".into()
    } else if ct.contains("image/x-icon") || ct.contains("image/vnd.microsoft.icon") {
        "ico".into()
    } else if ct.contains("application/pdf") {
        "pdf".into()
    } else if ct.contains("application/zip") || ct.contains("x-zip-compressed") {
        "zip".into()
    } else if ct.contains("vnd.android.package-archive") {
        "apk".into()
    } else if ct.contains("application/json") {
        "json".into()
    } else if ct.contains("text/csv") {
        "csv".into()
    } else if ct.contains("text/plain") {
        "txt".into()
    } else if ct.contains("matroska") {
        "mkv".into()
    } else if ct.contains("webm") {
        "webm".into()
    } else if ct.contains("quicktime") {
        "mov".into()
    } else if ct.contains("audio/mpeg") {
        "mp3".into()
    } else if ct.contains("opus") {
        "opus".into()
    } else if ct.contains("flac") {
        "flac".into()
    } else if ct.contains("audio/") {
        "m4a".into()
    } else {
        "mp4".into()
    }
}

fn parse_ytdlp_progress(line: &str) -> Option<f32> {
    if !line.starts_with("[download]") {
        return None;
    }
    let pct_pos = line.find('%')?;
    let before = line[..pct_pos].trim();
    let num_str = before.split_whitespace().last()?;
    num_str
        .parse::<f32>()
        .ok()
        .map(|v| (v / 100.0).clamp(0.0, 1.0))
}

fn parse_ytdlp_speed(line: &str) -> Option<String> {
    let idx = line.find(" at ")?;
    let rest = &line[idx + 4..];
    let end = rest.find(" ETA").unwrap_or(rest.len());
    Some(rest[..end].trim().to_string())
}

fn newest_file_in_dir(dir: &Path) -> Option<PathBuf> {
    std::fs::read_dir(dir)
        .ok()?
        .flatten()
        .filter_map(|e| {
            let p = e.path();
            if p.is_file() {
                let m = e.metadata().ok()?.modified().ok()?;
                Some((m, p))
            } else {
                None
            }
        })
        .max_by_key(|(m, _)| *m)
        .map(|(_, p)| p)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn classifies_platforms_and_playlists() {
        assert_eq!(
            classify_url("https://www.instagram.com/reel/CxYz123/"),
            PlatformKind::Instagram
        );
        assert_eq!(
            classify_url("https://www.pinterest.com/pin/123456789/"),
            PlatformKind::Pinterest
        );
        assert_eq!(
            classify_url("https://pin.it/abc123"),
            PlatformKind::Pinterest
        );
        assert_eq!(
            classify_url("https://www.youtube.com/playlist?list=PL123"),
            PlatformKind::YouTube
        );
        assert_eq!(
            classify_url("https://soundcloud.com/artist/track"),
            PlatformKind::SoundCloud
        );
        assert_eq!(
            classify_url("https://cdn.example.com/song.mp3"),
            PlatformKind::DirectAudio
        );
        assert_eq!(
            extract_first_http_url("Look at this reel https://www.instagram.com/reel/XYZ/!"),
            Some("https://www.instagram.com/reel/XYZ/".to_string())
        );
        assert!(is_probable_playlist_url(
            "https://www.youtube.com/playlist?list=PL123"
        ));
        assert!(is_probable_playlist_url(
            "https://cdn.example.com/live/master.m3u8?token=1"
        ));
        assert!(!is_probable_playlist_url(
            "https://cdn.example.com/clip.mp4"
        ));
    }

    #[test]
    fn parses_m3u_iptv_and_hls_master_playlists() {
        let m3u = "\
#EXTM3U
#EXTINF:125,Channel One HD
https://cdn.example.com/ch1.mp4
#EXTINF:240,Relative Channel
/streams/ch2.m3u8
";
        let items = parse_m3u_or_hls("https://iptv.example.com/list.m3u", m3u);
        assert_eq!(items.len(), 2);
        assert_eq!(items[0].title, "Channel One HD");
        assert_eq!(items[0].duration_s, Some(125.0));
        assert_eq!(items[1].url, "https://iptv.example.com/streams/ch2.m3u8");

        let master = "\
#EXTM3U
#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"aac\",NAME=\"English\",LANGUAGE=\"en\",URI=\"audio/en.m3u8\"
#EXT-X-STREAM-INF:BANDWIDTH=2800000,RESOLUTION=1920x1080,AUDIO=\"aac\",CODECS=\"avc1.640028,mp4a.40.2\"
1080p/index.m3u8
#EXT-X-STREAM-INF:BANDWIDTH=1200000,RESOLUTION=1280x720,AUDIO=\"aac\"
720p/index.m3u8
";
        let variants = parse_m3u_or_hls("https://video.example.com/hls/master.m3u8", master);
        assert_eq!(variants.len(), 2);
        assert_eq!(variants[0].quality_label.as_deref(), Some("1920x1080"));
        assert_eq!(
            variants[0].url,
            "https://video.example.com/hls/1080p/index.m3u8"
        );

        let (vq, aq) =
            parse_hls_master_detailed("https://video.example.com/hls/master.m3u8", master);
        assert_eq!(vq.len(), 2);
        assert_eq!(vq[0].height, Some(1080));
        assert_eq!(
            vq[0].audio_stream_url.as_deref(),
            Some("https://video.example.com/hls/audio/en.m3u8")
        );
        assert_eq!(aq.len(), 1);
        assert_eq!(aq[0].language.as_deref(), Some("en"));
    }

    #[test]
    fn parses_pls_xspf_and_mpd() {
        let pls = "[playlist]\nFile1=https://a.example/1.mp4\nTitle1=First\nFile2=2.mp4\n";
        let p_items = parse_pls_playlist("https://a.example/list.pls", pls);
        assert_eq!(p_items.len(), 2);
        assert_eq!(p_items[0].title, "First");
        assert_eq!(p_items[1].url, "https://a.example/2.mp4");

        let xspf = "<playlist><trackList><track><title>Clip A</title><location>https://x.com/a.mp4</location></track></trackList></playlist>";
        let x_items = parse_xspf_playlist("https://x.com/p.xspf", xspf);
        assert_eq!(x_items.len(), 1);
        assert_eq!(x_items[0].title, "Clip A");

        let mpd = "<MPD><Period><AdaptationSet mimeType=\"video/mp4\"><Representation width=\"1920\" height=\"1080\" codecs=\"avc1.640028\" bandwidth=\"4000000\"><BaseURL>v1080.mp4</BaseURL></Representation></AdaptationSet><AdaptationSet mimeType=\"audio/mp4\" lang=\"en\"><Representation bandwidth=\"128000\" codecs=\"mp4a.40.2\"><BaseURL>a128.mp4</BaseURL></Representation></AdaptationSet></Period></MPD>";
        let m_items = parse_mpd_variants("https://d.example/manifest.mpd", mpd);
        assert_eq!(m_items.len(), 1);
        assert_eq!(m_items[0].quality_label.as_deref(), Some("1920x1080"));
        let (mv, ma) = parse_mpd_detailed("https://d.example/manifest.mpd", mpd);
        assert_eq!(mv.len(), 1);
        assert_eq!(mv[0].stream_url, "https://d.example/v1080.mp4");
        assert_eq!(
            mv[0].audio_stream_url.as_deref(),
            Some("https://d.example/a128.mp4")
        );
        assert_eq!(ma.len(), 1);
        assert_eq!(ma[0].bitrate_kbps, Some(128));
    }

    #[test]
    fn extracts_pinterest_instagram_and_opengraph_video_candidates() {
        let html = r#"
        <html><head>
        <meta property="og:title" content="Cool Reel &amp; Pin"/>
        <meta property="og:video:width" content="1080"/>
        <meta property="og:video" content="https://scontent.cdninstagram.com/v/reel.mp4"/>
        </head><body>
        <script>var data={"video_url":"https:\/\/v.pinimg.com\/videos\/mc\/720p\/ab\/cd.mp4"};</script>
        </body></html>
        "#;
        let (title, cands) = extract_html_video_candidates("https://pinterest.com/pin/1/", html);
        assert_eq!(title.as_deref(), Some("Cool Reel & Pin"));
        assert!(cands
            .iter()
            .any(|u| u.contains("cdninstagram.com/v/reel.mp4")));
        assert!(cands
            .iter()
            .any(|u| u.contains("v.pinimg.com/videos/mc/720p/ab/cd.mp4")));
    }

    #[test]
    fn handles_utf8_boundaries_around_pinterest_urls() {
        let pad = "🎬".repeat(80);
        let html = format!("https://v.pinimg.com/videos/mc/720p/xy.mp4{pad}");
        let (_t, cands) = extract_html_video_candidates("https://pinterest.com/pin/2/", &html);
        assert_eq!(cands, vec!["https://v.pinimg.com/videos/mc/720p/xy.mp4"]);
    }

    #[test]
    fn parses_ytdlp_progress_lines() {
        assert!(
            (parse_ytdlp_progress("[download]  45.2% of 24.5MiB at 3.12MiB/s ETA 00:04").unwrap()
                - 0.452)
                .abs()
                < 0.01
        );
        assert_eq!(
            parse_ytdlp_speed("[download]  45.2% of 24.5MiB at 3.12MiB/s ETA 00:04").as_deref(),
            Some("3.12MiB/s")
        );
    }

    #[test]
    fn extracts_youtu_be_short_link_and_selects_quality() {
        let u = "https://youtu.be/ls-YUEMzOV8";
        assert_eq!(classify_url(u), PlatformKind::YouTube);
        assert_eq!(extract_youtube_video_id(u).as_deref(), Some("ls-YUEMzOV8"));
        assert!(!is_probable_playlist_url(u));

        let opts = vec![
            VideoQualityOption {
                id: "401".into(),
                label: "4K (2160p)".into(),
                width: Some(3840),
                height: Some(2160),
                fps: Some(24),
                bitrate_kbps: Some(8000),
                codec: Some("AV1".into()),
                ext: "mp4".into(),
                file_size_bytes: None,
                stream_url: "https://cdn.example.com/2160.mp4".into(),
                audio_stream_url: Some("https://cdn.example.com/a140.m4a".into()),
                requires_muxing: true,
                is_ytdlp_format_id: false,
                http_headers: Vec::new(),
            },
            VideoQualityOption {
                id: "137".into(),
                label: "1080p".into(),
                width: Some(1920),
                height: Some(1080),
                fps: Some(24),
                bitrate_kbps: Some(2400),
                codec: Some("H.264".into()),
                ext: "mp4".into(),
                file_size_bytes: None,
                stream_url: "https://cdn.example.com/1080.mp4".into(),
                audio_stream_url: Some("https://cdn.example.com/a140.m4a".into()),
                requires_muxing: true,
                is_ytdlp_format_id: false,
                http_headers: Vec::new(),
            },
        ];
        assert_eq!(
            select_video_option(&opts, DownloadQuality::P1080).map(|o| o.id),
            Some("137".to_string())
        );
        assert_eq!(
            select_video_option(&opts, DownloadQuality::Best).map(|o| o.id),
            Some("401".to_string())
        );
    }

    #[test]
    fn picks_1080p_jam_stream_and_preserves_audio_and_headers() {
        let info = UrlInspectionResult {
            source_url: "https://www.youtube.com/watch?v=dQw4w9WgXcQ".into(),
            platform: PlatformKind::YouTube,
            title: "Test YouTube Video".into(),
            is_playlist: false,
            direct_media_url: Some("https://cdn.example.com/fallback.mp4".into()),
            entries: vec![],
            note: None,
            author: Some("Artist".into()),
            duration_s: Some(212.5),
            thumbnail_url: None,
            preview_audio_url: None,
            http_headers: vec!["User-Agent: TestUA".into()],
            video_qualities: vec![
                VideoQualityOption {
                    id: "401".into(),
                    label: "4K (2160p)".into(),
                    width: Some(3840),
                    height: Some(2160),
                    fps: Some(60),
                    bitrate_kbps: Some(9000),
                    codec: Some("AV1".into()),
                    ext: "mp4".into(),
                    file_size_bytes: None,
                    stream_url: "https://cdn.example.com/2160.mp4".into(),
                    audio_stream_url: Some("https://cdn.example.com/a140.m4a".into()),
                    requires_muxing: true,
                    is_ytdlp_format_id: false,
                    http_headers: vec!["User-Agent: InnerTube".into()],
                },
                VideoQualityOption {
                    id: "137".into(),
                    label: "1080p".into(),
                    width: Some(1920),
                    height: Some(1080),
                    fps: Some(30),
                    bitrate_kbps: Some(2400),
                    codec: Some("H.264".into()),
                    ext: "mp4".into(),
                    file_size_bytes: None,
                    stream_url: "https://cdn.example.com/1080.mp4".into(),
                    audio_stream_url: Some("https://cdn.example.com/a140.m4a".into()),
                    requires_muxing: true,
                    is_ytdlp_format_id: false,
                    http_headers: vec!["User-Agent: InnerTube".into()],
                },
            ],
            audio_qualities: vec![],
            extractor_badge: "YouTube Native".into(),
            detected_assets: vec![],
        };
        let resolved = pick_jam_stream_from_inspection(&info).expect("should resolve stream");
        assert_eq!(
            resolved.canonical_url,
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ"
        );
        assert_eq!(resolved.platform_label, "YouTube");
        assert_eq!(resolved.title, "Test YouTube Video");
        assert_eq!(resolved.duration_ms, 212_500);
        assert_eq!(resolved.stream_url, "https://cdn.example.com/1080.mp4");
        assert_eq!(
            resolved.audio_url.as_deref(),
            Some("https://cdn.example.com/a140.m4a")
        );
        assert_eq!(
            resolved.http_headers,
            vec!["User-Agent: InnerTube".to_string()]
        );
    }

    #[test]
    fn resolve_link_for_jam_rejects_invalid_and_handles_direct_url() {
        assert!(resolve_link_for_jam("not a url", "GXPlayer/1.0").is_err());
        let direct = resolve_link_for_jam("https://127.0.0.1:9/offline_clip.mp4", "GXPlayer/1.0")
            .expect("direct video URL should fall back cleanly");
        assert_eq!(direct.platform_label, "Direct Video");
        assert_eq!(direct.stream_url, "https://127.0.0.1:9/offline_clip.mp4");
    }

    #[test]
    #[ignore = "Requires live internet access and FFmpeg"]
    fn live_youtube_ls_yuemzov8_inspect_and_download() {
        let url = "https://youtu.be/ls-YUEMzOV8";
        let res = inspect_url(url, DEFAULT_DESKTOP_UA).expect("inspect_url must succeed");
        println!(
            "Inspected: '{}' | badge={} | video_opts={} | audio_opts={}",
            res.title,
            res.extractor_badge,
            res.video_qualities.len(),
            res.audio_qualities.len()
        );
        assert_eq!(res.platform, PlatformKind::YouTube);
        assert!(
            !res.video_qualities.is_empty(),
            "Expected video qualities for {url}"
        );
        assert!(
            !res.audio_qualities.is_empty(),
            "Expected audio qualities for {url}"
        );

        let tmp = std::env::temp_dir().join(format!("gx_live_yt_test_{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&tmp);
        let (tx, _rx) = mpsc::channel();
        let cancel = Arc::new(AtomicBool::new(false));
        let selected_audio = res.audio_qualities.last().cloned();
        let out_audio = execute_download(DownloadRequest {
            job_id: "live_audio_test",
            url,
            title_hint: &res.title,
            mode: DownloadMode::AudioOnly,
            quality: DownloadQuality::AudioOnly,
            selected_video: None,
            audio_preset: AudioQualityPreset::Best,
            selected_audio,
            audio_format: AudioOutputFormat::M4a,
            video_format: VideoOutputFormat::Mp4,
            asset_kind: None,
            http_headers: &res.http_headers,
            output_dir: &tmp,
            user_agent: DEFAULT_DESKTOP_UA,
            tools: None,
            cancel: &cancel,
            tx: &tx,
        })
        .expect("Audio download from https://youtu.be/ls-YUEMzOV8 must succeed");
        let audio_meta = std::fs::metadata(&out_audio).unwrap();
        println!(
            "Downloaded audio: {} ({} bytes)",
            out_audio.display(),
            audio_meta.len()
        );
        assert!(audio_meta.len() > 100_000);

        let selected_360 = res
            .video_qualities
            .iter()
            .find(|v| v.height == Some(360))
            .cloned()
            .or_else(|| res.video_qualities.last().cloned());
        let out_video = execute_download(DownloadRequest {
            job_id: "live_video_test",
            url,
            title_hint: &res.title,
            mode: DownloadMode::Video,
            quality: DownloadQuality::P360,
            selected_video: selected_360,
            audio_preset: AudioQualityPreset::Best,
            selected_audio: None,
            audio_format: AudioOutputFormat::M4a,
            video_format: VideoOutputFormat::Mp4,
            asset_kind: None,
            http_headers: &res.http_headers,
            output_dir: &tmp,
            user_agent: DEFAULT_DESKTOP_UA,
            tools: None,
            cancel: &cancel,
            tx: &tx,
        })
        .expect("Video mux download from https://youtu.be/ls-YUEMzOV8 must succeed");
        let video_meta = std::fs::metadata(&out_video).unwrap();
        println!(
            "Downloaded video: {} ({} bytes)",
            out_video.display(),
            video_meta.len()
        );
        assert!(video_meta.len() > 500_000);

        let _ = std::fs::remove_dir_all(&tmp);
    }

    #[test]
    fn classifies_images_and_files_and_extracts_all_html_assets() {
        assert_eq!(
            classify_url("https://cdn.example.com/photo.jpg?w=1200"),
            PlatformKind::DirectImage
        );
        assert_eq!(
            classify_url("https://docs.example.com/manual.pdf"),
            PlatformKind::DirectFile
        );
        assert_eq!(
            guess_extension("https://pbs.twimg.com/media/abc?format=png&name=orig", ""),
            "png"
        );
        assert_eq!(
            guess_extension("https://example.com/download?id=99", "application/pdf"),
            "pdf"
        );

        let html = r#"
        <html><head>
          <title>Gallery &amp; Resources</title>
          <meta property="og:image" content="https://cdn.example.com/hero.jpg"/>
        </head><body>
          <img src="/thumb_small.png" srcset="/img-400.webp 400w, https://cdn.example.com/img-1600.webp 1600w" alt="Main Photo"/>
          <img src="data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7" width="1" height="1"/>
          <video poster="/poster.jpg" src="https://cdn.example.com/clip.mp4"></video>
          <audio src="https://cdn.example.com/theme.mp3"></audio>
          <a href="/files/brochure.pdf">Download Brochure</a>
          <a href="/bundles/assets.zip" download>Pack</a>
        </body></html>
        "#;
        let extracted = extract_html_all_assets("https://site.example.com/gallery/post", html);
        assert_eq!(extracted.title.as_deref(), Some("Gallery & Resources"));
        assert!(extracted.assets.iter().any(
            |a| a.kind == MediaAssetKind::Video && a.url == "https://cdn.example.com/clip.mp4"
        ));
        assert!(extracted
            .assets
            .iter()
            .any(|a| a.kind == MediaAssetKind::Image
                && a.url == "https://cdn.example.com/img-1600.webp"));
        assert!(extracted
            .assets
            .iter()
            .any(|a| a.kind == MediaAssetKind::Image
                && a.url == "https://site.example.com/poster.jpg"));
        assert!(!extracted.assets.iter().any(|a| a.url.starts_with("data:")));
        assert!(extracted.assets.iter().any(
            |a| a.kind == MediaAssetKind::Audio && a.url == "https://cdn.example.com/theme.mp3"
        ));
        assert!(extracted
            .assets
            .iter()
            .any(|a| a.kind == MediaAssetKind::File
                && a.url == "https://site.example.com/files/brochure.pdf"));
        assert!(extracted
            .assets
            .iter()
            .any(|a| a.kind == MediaAssetKind::File
                && a.url == "https://site.example.com/bundles/assets.zip"));
    }

    #[test]
    fn loopback_http_inspects_and_downloads_video_image_audio_and_file() {
        use std::io::{Read as _, Write as _};
        use std::net::TcpListener;
        use std::thread;

        let listener = TcpListener::bind("127.0.0.1:0").expect("bind loopback");
        let addr = listener.local_addr().expect("local_addr");
        let base = format!("http://{addr}");

        let img_bytes: Vec<u8> = vec![0x89, b'P', b'N', b'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4];
        let webp_bytes: Vec<u8> = b"RIFF\x10\x00\x00\x00WEBPdata123456".to_vec();
        let pdf_bytes: Vec<u8> = b"%PDF-1.4\n1 0 obj\n<<>>\nendobj\n%%EOF\n".to_vec();
        let mp3_bytes: Vec<u8> = b"ID3\x03\x00\x00\x00\x00\x00\x00FAKE_MP3_PAYLOAD".to_vec();
        let mp4_bytes: Vec<u8> =
            b"\x00\x00\x00\x18ftypmp42\x00\x00\x00\x00mp42isomFAKE_MP4".to_vec();

        let img_c = img_bytes.clone();
        let webp_c = webp_bytes.clone();
        let pdf_c = pdf_bytes.clone();
        let mp3_c = mp3_bytes.clone();
        let mp4_c = mp4_bytes.clone();

        let stop = Arc::new(AtomicBool::new(false));
        let stop_srv = Arc::clone(&stop);
        listener.set_nonblocking(true).ok();

        let base_srv = base.clone();
        let srv = thread::spawn(move || {
            let deadline = std::time::Instant::now() + std::time::Duration::from_secs(10);
            while !stop_srv.load(Ordering::Relaxed) && std::time::Instant::now() < deadline {
                match listener.accept() {
                    Ok((mut stream, _)) => {
                        let mut buf = [0u8; 4096];
                        let n = stream.read(&mut buf).unwrap_or(0);
                        let req_txt = String::from_utf8_lossy(&buf[..n]);
                        let path = req_txt
                            .lines()
                            .next()
                            .and_then(|l| l.split_whitespace().nth(1))
                            .unwrap_or("/");
                        let (status, ctype, extra_hdr, body): (
                            &str,
                            &str,
                            &str,
                            Vec<u8>,
                        ) = match path {
                            "/page" => (
                                "200 OK",
                                "text/html; charset=utf-8",
                                "",
                                format!(
                                    r#"<!doctype html><html><head><title>Browser Pack</title></head><body>
                                    <video src="{base_srv}/media/demo.mp4" poster="{base_srv}/img/hero.png"></video>
                                    <img src="{base_srv}/img/banner" alt="Banner"/>
                                    <audio src="{base_srv}/audio/sfx.mp3"></audio>
                                    <a href="{base_srv}/docs/guide?dl=1" download>Manual</a>
                                    </body></html>"#
                                )
                                .into_bytes(),
                            ),
                            "/img/hero.png" => ("200 OK", "image/png", "", img_c.clone()),
                            "/img/banner" => ("200 OK", "image/webp", "", webp_c.clone()),
                            "/docs/guide?dl=1" => (
                                "200 OK",
                                "application/pdf",
                                "Content-Disposition: attachment; filename=\"UserManual.pdf\"\r\n",
                                pdf_c.clone(),
                            ),
                            "/audio/sfx.mp3" => ("200 OK", "audio/mpeg", "", mp3_c.clone()),
                            "/media/demo.mp4" => ("200 OK", "video/mp4", "", mp4_c.clone()),
                            _ => ("404 Not Found", "text/plain", "", b"not found".to_vec()),
                        };
                        let hdr = format!(
                            "HTTP/1.1 {status}\r\nContent-Type: {ctype}\r\n{extra_hdr}Content-Length: {}\r\nConnection: close\r\n\r\n",
                            body.len()
                        );
                        let _ = stream.write_all(hdr.as_bytes());
                        let _ = stream.write_all(&body);
                    }
                    Err(e) if e.kind() == std::io::ErrorKind::WouldBlock => {
                        thread::sleep(std::time::Duration::from_millis(10));
                    }
                    Err(_) => break,
                }
            }
        });

        // 1. Inspect mixed HTML page
        let inspected = inspect_url(&format!("{base}/page"), DEFAULT_DESKTOP_UA)
            .expect("inspect loopback HTML page");
        assert_eq!(inspected.title, "Browser Pack");
        assert!(inspected
            .detected_assets
            .iter()
            .any(|a| a.kind == MediaAssetKind::Video && a.url.ends_with("/media/demo.mp4")));
        assert!(inspected
            .detected_assets
            .iter()
            .any(|a| a.kind == MediaAssetKind::Image && a.url.ends_with("/img/hero.png")));
        assert!(inspected
            .detected_assets
            .iter()
            .any(|a| a.kind == MediaAssetKind::Audio && a.url.ends_with("/audio/sfx.mp3")));
        assert!(inspected
            .detected_assets
            .iter()
            .any(|a| a.kind == MediaAssetKind::File && a.url.contains("/docs/guide?dl=1")));

        // 2. Download Image (extensionless URL -> Content-Type image/webp -> .webp),
        //    PDF (Content-Disposition filename="UserManual.pdf" -> .pdf),
        //    Direct PNG image, Direct MP3 audio, and Direct MP4 video
        let out_dir = std::env::temp_dir().join(format!(
            "gx_dl_loopback_{}",
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .map(|d| d.as_nanos())
                .unwrap_or(1)
        ));
        let _ = std::fs::create_dir_all(&out_dir);
        let cancel = Arc::new(AtomicBool::new(false));
        let (tx, _rx) = mpsc::channel();

        let cases = [
            (
                "j_img",
                format!("{base}/img/hero.png"),
                "Hero Photo",
                Some(MediaAssetKind::Image),
                "png",
                img_bytes.as_slice(),
            ),
            (
                "j_webp",
                format!("{base}/img/banner"),
                "Banner",
                Some(MediaAssetKind::Image),
                "webp",
                webp_bytes.as_slice(),
            ),
            (
                "j_pdf",
                format!("{base}/docs/guide?dl=1"),
                "download",
                Some(MediaAssetKind::File),
                "pdf",
                pdf_bytes.as_slice(),
            ),
            (
                "j_aud",
                format!("{base}/audio/sfx.mp3"),
                "SFX",
                Some(MediaAssetKind::Audio),
                "mp3",
                mp3_bytes.as_slice(),
            ),
            (
                "j_vid",
                format!("{base}/media/demo.mp4"),
                "Demo Clip",
                Some(MediaAssetKind::Video),
                "mp4",
                mp4_bytes.as_slice(),
            ),
        ];

        for (job_id, url, title_hint, kind, expected_ext, expected_bytes) in cases {
            let path = execute_download(DownloadRequest {
                job_id,
                url: &url,
                title_hint,
                mode: DownloadMode::Video,
                quality: DownloadQuality::Best,
                selected_video: None,
                audio_preset: AudioQualityPreset::Best,
                selected_audio: None,
                audio_format: AudioOutputFormat::Mp3,
                video_format: VideoOutputFormat::Mp4,
                asset_kind: kind,
                http_headers: &[],
                output_dir: &out_dir,
                user_agent: DEFAULT_DESKTOP_UA,
                tools: None,
                cancel: &cancel,
                tx: &tx,
            })
            .unwrap_or_else(|e| panic!("download failed for {url}: {e}"));

            assert_eq!(
                path.extension().and_then(|e| e.to_str()),
                Some(expected_ext),
                "unexpected extension for {url}: {path:?}"
            );
            assert_eq!(
                std::fs::read(&path).expect("read downloaded file"),
                expected_bytes,
                "downloaded payload mismatch for {url}"
            );
        }

        stop.store(true, Ordering::Relaxed);
        let _ = srv.join();
        let _ = std::fs::remove_dir_all(&out_dir);
    }

    #[test]
    #[ignore = "Requires live internet access"]
    fn live_resolve_youtube_link_for_jam() {
        let resolved = resolve_link_for_jam("https://youtu.be/ls-YUEMzOV8", DEFAULT_DESKTOP_UA)
            .expect("resolve_link_for_jam must resolve real YouTube link");
        assert_eq!(resolved.platform_label, "YouTube");
        assert!(
            resolved.stream_url.starts_with("http"),
            "unexpected url {}",
            resolved.stream_url
        );
        assert!(!resolved.title.is_empty());
        println!(
            "Resolved Jam YouTube stream: title={:?}, url_len={}, audio={}",
            resolved.title,
            resolved.stream_url.len(),
            resolved.audio_url.is_some()
        );
    }
}
