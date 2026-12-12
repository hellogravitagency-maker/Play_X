//! Playlist link detection + Universal link-based video downloader
//! (Instagram, Pinterest, YouTube, TikTok, X/Twitter, HLS/DASH, M3U/PLS/XSPF, and direct/web links).

use crate::media::Tools;
use serde::{Deserialize, Serialize};
use std::io::{BufRead, BufReader, Read, Write};
use std::path::{Path, PathBuf};
use std::process::{Command, Stdio};
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::{mpsc, Arc};

static DL_ID_SEQ: AtomicU64 = AtomicU64::new(1);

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
    HlsPlaylist,
    DashManifest,
    PlaylistFile,
    DirectVideo,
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
            PlatformKind::HlsPlaylist => "HLS Stream",
            PlatformKind::DashManifest => "DASH Stream",
            PlatformKind::PlaylistFile => "Playlist",
            PlatformKind::DirectVideo => "Direct Video",
            PlatformKind::WebPage => "Web Link",
        }
    }
}

#[derive(Clone, Copy, PartialEq, Eq, Debug, Serialize, Deserialize)]
pub enum DownloadQuality {
    Best,
    P1080,
    P720,
    P480,
    AudioOnly,
}

impl DownloadQuality {
    pub const ALL: [DownloadQuality; 5] = [
        DownloadQuality::Best,
        DownloadQuality::P1080,
        DownloadQuality::P720,
        DownloadQuality::P480,
        DownloadQuality::AudioOnly,
    ];

    pub fn label(self) -> &'static str {
        match self {
            DownloadQuality::Best => "Best",
            DownloadQuality::P1080 => "1080p",
            DownloadQuality::P720 => "720p",
            DownloadQuality::P480 => "480p",
            DownloadQuality::AudioOnly => "Audio",
        }
    }

    pub fn ytdlp_format_expr(self) -> &'static str {
        match self {
            DownloadQuality::Best => "bestvideo+bestaudio/best",
            DownloadQuality::P1080 => "bestvideo[height<=1080]+bestaudio/best[height<=1080]/best",
            DownloadQuality::P720 => "bestvideo[height<=720]+bestaudio/best[height<=720]/best",
            DownloadQuality::P480 => "bestvideo[height<=480]+bestaudio/best[height<=480]/best",
            DownloadQuality::AudioOnly => "bestaudio/best",
        }
    }
}

#[derive(Clone, Debug, PartialEq)]
pub struct DetectedPlaylistEntry {
    pub title: String,
    pub url: String,
    pub duration_s: Option<f64>,
    pub quality_label: Option<String>,
    pub selected: bool,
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
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub enum DownloadStatus {
    Queued,
    Resolving,
    Downloading,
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
    {
        return PlatformKind::DirectVideo;
    }
    if low.contains("instagram.com")
        || low.contains("instagr.am")
        || low.contains("cdninstagram.com")
    {
        return PlatformKind::Instagram;
    }
    if low.contains("pinterest.") || low.contains("pin.it") || low.contains("pinimg.com") {
        return PlatformKind::Pinterest;
    }
    if low.contains("youtube.com") || low.contains("youtu.be") {
        return PlatformKind::YouTube;
    }
    if low.contains("tiktok.com") {
        return PlatformKind::TikTok;
    }
    if low.contains("twitter.com") || low.contains("x.com") || low.contains("t.co/") {
        return PlatformKind::XTwitter;
    }
    if low.contains("facebook.com") || low.contains("fb.watch") || low.contains("fb.com") {
        return PlatformKind::Facebook;
    }
    if low.contains("reddit.com") || low.contains("redd.it") {
        return PlatformKind::Reddit;
    }
    if low.contains("vimeo.com") {
        return PlatformKind::Vimeo;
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
        // Skip raw TS segment entries if it's clearly just a single media chunk list when no #EXT-X-STREAM-INF/multiple titles exist,
        // UNLESS caller inspects a pure HLS playlist; keep up to 200 items for M3U/IPTV/Master playlists.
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
        });
        if entries.len() >= 250 {
            break;
        }
    }
    entries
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
            });
        }
        pos = start + tag_end + 1;
    }
    entries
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
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("\\u0026", "&")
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

    // Pinterest video URLs (`v.pinimg.com/videos/...mp4` or `.m3u8`) and Instagram `video_url` JSON keys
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

    // <video src="..."> and <source src="...">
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

pub fn inspect_url(url: &str, user_agent: &str) -> Result<UrlInspectionResult, String> {
    let clean_url = url.trim().to_string();
    if !looks_like_http_url(&clean_url) {
        return Err("Enter a valid http:// or https:// link".into());
    }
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
        let is_playlist =
            entries.len() > 1 || (entries.len() == 1 && !body.contains("#EXT-X-TARGETDURATION"));
        let title = final_url
            .rsplit('/')
            .next()
            .and_then(|s| s.split('?').next())
            .filter(|s| !s.is_empty())
            .unwrap_or("Playlist")
            .to_string();
        return Ok(UrlInspectionResult {
            source_url: clean_url.clone(),
            platform,
            title,
            is_playlist,
            direct_media_url: Some(final_url),
            entries,
            note: None,
        });
    }

    // 2. Direct video file
    if platform == PlatformKind::DirectVideo {
        let title = clean_url
            .rsplit('/')
            .next()
            .and_then(|s| s.split('?').next())
            .filter(|s| !s.is_empty())
            .unwrap_or("Video")
            .to_string();
        return Ok(UrlInspectionResult {
            source_url: clean_url.clone(),
            platform,
            title: title.clone(),
            is_playlist: false,
            direct_media_url: Some(clean_url.clone()),
            entries: vec![DetectedPlaylistEntry {
                title,
                url: clean_url,
                duration_s: None,
                quality_label: None,
                selected: true,
            }],
            note: None,
        });
    }

    // 3. If yt-dlp is installed, use --flat-playlist -J to inspect single videos or playlists from Instagram/Pinterest/YouTube/TikTok/etc.
    if let Some(ytdlp) = find_yt_dlp() {
        if let Ok(out) = no_window_command(&ytdlp)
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
                                });
                            }
                        }
                        if !entries.is_empty() {
                            return Ok(UrlInspectionResult {
                                source_url: clean_url,
                                platform,
                                title,
                                is_playlist: entries.len() > 1,
                                direct_media_url: None,
                                entries,
                                note: Some("Resolved via yt-dlp".into()),
                            });
                        }
                    }
                    let direct = v
                        .get("url")
                        .and_then(|u| u.as_str())
                        .map(str::to_string)
                        .filter(|u| looks_like_http_url(u));
                    return Ok(UrlInspectionResult {
                        source_url: clean_url.clone(),
                        platform,
                        title: title.clone(),
                        is_playlist: false,
                        direct_media_url: direct.clone(),
                        entries: vec![DetectedPlaylistEntry {
                            title,
                            url: direct.unwrap_or(clean_url),
                            duration_s: v.get("duration").and_then(|d| d.as_f64()),
                            quality_label: v
                                .get("height")
                                .and_then(|h| h.as_u64())
                                .map(|h| format!("{h}p")),
                            selected: true,
                        }],
                        note: Some("Resolved via yt-dlp".into()),
                    });
                }
            }
        }
    }

    // 4. Native Rust HTML / OpenGraph / Pinterest / Instagram / Generic page extractor fallback
    let resp = ureq::get(&clean_url)
        .set("User-Agent", user_agent)
        .timeout(std::time::Duration::from_secs(15))
        .call()
        .map_err(|e| format!("Request failed: {e}"))?;
    let final_url = resp.get_url().to_string();
    let content_type = resp.content_type().to_ascii_lowercase();
    if content_type.starts_with("video/") || content_type.contains("mpegurl") {
        let title = final_url
            .rsplit('/')
            .next()
            .and_then(|s| s.split('?').next())
            .filter(|s| !s.is_empty())
            .unwrap_or("Video Stream")
            .to_string();
        return Ok(UrlInspectionResult {
            source_url: clean_url,
            platform,
            title: title.clone(),
            is_playlist: false,
            direct_media_url: Some(final_url.clone()),
            entries: vec![DetectedPlaylistEntry {
                title,
                url: final_url,
                duration_s: None,
                quality_label: None,
                selected: true,
            }],
            note: None,
        });
    }
    let body = resp
        .into_string()
        .map_err(|e| format!("Failed reading page: {e}"))?;
    let (opt_title, candidates) = extract_html_video_candidates(&final_url, &body);
    let title = opt_title.unwrap_or_else(|| format!("{} Video", platform.label()));
    let entries: Vec<DetectedPlaylistEntry> = candidates
        .iter()
        .enumerate()
        .map(|(i, c)| DetectedPlaylistEntry {
            title: if candidates.len() == 1 {
                title.clone()
            } else {
                format!("{title} (#{})", i + 1)
            },
            url: c.clone(),
            duration_s: None,
            quality_label: None,
            selected: true,
        })
        .collect();
    Ok(UrlInspectionResult {
        source_url: clean_url,
        platform,
        title,
        is_playlist: entries.len() > 1,
        direct_media_url: candidates.into_iter().next(),
        entries,
        note: if find_yt_dlp().is_none() {
            Some("Native extractor used (install yt-dlp for full multi-platform support)".into())
        } else {
            None
        },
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
    pub quality: DownloadQuality,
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
        quality,
        output_dir,
        user_agent,
        tools,
        cancel,
        tx,
    } = req;
    std::fs::create_dir_all(output_dir)
        .map_err(|e| format!("Could not create download folder: {e}"))?;
    let platform = classify_url(url);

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

    // Strategy 1: yt-dlp for social/video platforms or playlists
    if let Some(ytdlp) = find_yt_dlp() {
        if !matches!(
            platform,
            PlatformKind::DirectVideo | PlatformKind::HlsPlaylist | PlatformKind::DashManifest
        ) {
            let ext = if quality == DownloadQuality::AudioOnly {
                "m4a"
            } else {
                "mp4"
            };
            let out_tpl = output_dir.join("%(title).100B [%(id)s].%(ext)s");
            let mut cmd = no_window_command(&ytdlp);
            cmd.args([
                "--newline",
                "--no-playlist",
                "-f",
                quality.ytdlp_format_expr(),
                "--merge-output-format",
                if quality == DownloadQuality::AudioOnly {
                    "m4a"
                } else {
                    "mp4"
                },
                "-o",
                &out_tpl.to_string_lossy(),
                "--print",
                "after_move:filepath",
                url,
            ]);
            if let Some(t) = tools {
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
                    } else if Path::new(trimmed).is_file()
                        || trimmed.ends_with(&format!(".{ext}"))
                        || trimmed.ends_with(".mp4")
                        || trimmed.ends_with(".mkv")
                        || trimmed.ends_with(".webm")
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
            // Fall through to native fallback if yt-dlp failed on a direct/native link
        }
    }

    // Strategy 2: Resolve HTML/social link with native extractor if needed
    let resolved_url = if matches!(
        platform,
        PlatformKind::DirectVideo | PlatformKind::HlsPlaylist | PlatformKind::DashManifest
    ) {
        url.to_string()
    } else {
        let inspected = inspect_url(url, user_agent)?;
        inspected
            .direct_media_url
            .or_else(|| inspected.entries.into_iter().next().map(|e| e.url))
            .ok_or_else(|| {
                format!(
                    "No direct video stream found on {}. Install yt-dlp for full platform support.",
                    platform.label()
                )
            })?
    };

    let resolved_kind = classify_url(&resolved_url);

    // Strategy 3: HLS / DASH stream copy via FFmpeg
    if matches!(
        resolved_kind,
        PlatformKind::HlsPlaylist | PlatformKind::DashManifest
    ) {
        let fallback_tools;
        let t = if let Some(t) = tools {
            t
        } else {
            fallback_tools = crate::media::find_tools_with_discovery(true);
            fallback_tools
                .as_ref()
                .ok_or_else(|| "FFmpeg is required to download HLS/DASH streams".to_string())?
        };
        let out_file = unique_output_path(output_dir, title_hint, "mp4");
        emit(0.05, "Muxing stream…", DownloadStatus::Downloading, None);
        let mut cmd = no_window_command(&t.ffmpeg);
        cmd.args([
            "-y",
            "-user_agent",
            user_agent,
            "-i",
            &resolved_url,
            "-c",
            "copy",
            "-bsf:a",
            "aac_adtstoasc",
            "-movflags",
            "+faststart",
            &out_file.to_string_lossy(),
        ]);
        let mut child = cmd
            .stdout(Stdio::null())
            .stderr(Stdio::null())
            .spawn()
            .map_err(|e| format!("Failed launching ffmpeg: {e}"))?;
        loop {
            if cancel.load(Ordering::Relaxed) {
                let _ = child.kill();
                let _ = std::fs::remove_file(&out_file);
                return Err("Cancelled".into());
            }
            match child.try_wait() {
                Ok(Some(st)) => {
                    if st.success() && out_file.is_file() {
                        return Ok(out_file);
                    }
                    return Err("FFmpeg stream download failed".into());
                }
                Ok(None) => std::thread::sleep(std::time::Duration::from_millis(200)),
                Err(e) => return Err(format!("FFmpeg error: {e}")),
            }
        }
    }

    // Strategy 4: Direct HTTP streaming download
    let resp = ureq::get(&resolved_url)
        .set("User-Agent", user_agent)
        .timeout(std::time::Duration::from_secs(30))
        .call()
        .map_err(|e| format!("Download request failed: {e}"))?;
    let total_bytes: Option<u64> = resp
        .header("Content-Length")
        .and_then(|s| s.parse::<u64>().ok());
    let ext = guess_extension(&resolved_url, resp.content_type());
    let out_file = unique_output_path(output_dir, title_hint, ext);
    let mut reader = resp.into_reader();
    let mut file = std::fs::File::create(&out_file)
        .map_err(|e| format!("Could not create output file: {e}"))?;
    let mut buf = [0u8; 64 * 1024];
    let mut downloaded = 0u64;
    let started = std::time::Instant::now();
    let mut last_emit = std::time::Instant::now();

    loop {
        if cancel.load(Ordering::Relaxed) {
            drop(file);
            let _ = std::fs::remove_file(&out_file);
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
        downloaded += n as u64;
        if last_emit.elapsed().as_millis() >= 180 {
            let elapsed = started.elapsed().as_secs_f64().max(0.1);
            let bps = downloaded as f64 / elapsed;
            let spd = format!("{:.1} MB/s", bps / (1024.0 * 1024.0));
            let prog = total_bytes
                .filter(|&t| t > 0)
                .map(|t| (downloaded as f64 / t as f64).clamp(0.02, 0.99) as f32)
                .unwrap_or(0.5);
            emit(prog, &spd, DownloadStatus::Downloading, None);
            last_emit = std::time::Instant::now();
        }
    }
    Ok(out_file)
}

fn guess_extension(url: &str, content_type: &str) -> &'static str {
    let low = url
        .split(['?', '#'])
        .next()
        .unwrap_or(url)
        .to_ascii_lowercase();
    if low.ends_with(".mkv") {
        "mkv"
    } else if low.ends_with(".webm") || content_type.contains("webm") {
        "webm"
    } else if low.ends_with(".mov") {
        "mov"
    } else if low.ends_with(".m4a") || content_type.contains("audio/") {
        "m4a"
    } else {
        "mp4"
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
#EXT-X-STREAM-INF:BANDWIDTH=2800000,RESOLUTION=1920x1080
1080p/index.m3u8
#EXT-X-STREAM-INF:BANDWIDTH=1200000,RESOLUTION=1280x720
720p/index.m3u8
";
        let variants = parse_m3u_or_hls("https://video.example.com/hls/master.m3u8", master);
        assert_eq!(variants.len(), 2);
        assert_eq!(variants[0].quality_label.as_deref(), Some("1920x1080"));
        assert_eq!(
            variants[0].url,
            "https://video.example.com/hls/1080p/index.m3u8"
        );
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

        let mpd = "<MPD><Period><AdaptationSet><Representation width=\"1920\" height=\"1080\" mimeType=\"video/mp4\" bandwidth=\"4000000\"/></AdaptationSet></Period></MPD>";
        let m_items = parse_mpd_variants("https://d.example/manifest.mpd", mpd);
        assert_eq!(m_items.len(), 1);
        assert_eq!(m_items[0].quality_label.as_deref(), Some("1920x1080"));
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
}
