//! GitHub OTA update checker & verified `.exe` downloader for GX Player Desktop.

use serde_json::Value;
use sha2::{Digest, Sha256};
use std::fs::File;
use std::io::{Read, Write};
use std::path::{Path, PathBuf};
use std::sync::mpsc::Sender;
use std::time::{Duration, SystemTime, UNIX_EPOCH};

pub const GITHUB_OWNER: &str = "hellogravitagency-maker";
pub const GITHUB_REPO: &str = "Play_X";
pub const CURRENT_VERSION: &str = env!("CARGO_PKG_VERSION");

const MAX_JSON_BYTES: usize = 4 * 1024 * 1024;
const TRUSTED_BASE_HOSTS: &[&str] = &["github.com", "githubusercontent.com", "githubassets.com", "cdn.jsdelivr.net"];
const TRUSTED_CDN_HOSTS: &[&str] = &["s3.amazonaws.com", "blob.core.windows.net", "fastly.net", "cloudfront.net"];

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct WindowsUpdateInfo {
    pub version_name: String,
    pub version_code: u64,
    pub release_title: String,
    pub release_notes: String,
    pub download_url: String,
    pub has_direct_exe: bool,
    pub exe_size: u64,
    pub sha256: String,
    pub mandatory: bool,
    pub published_at: String,
}

#[derive(Clone, Debug)]
pub enum UpdateEvent {
    CheckDone(Result<Option<WindowsUpdateInfo>, String>),
    DownloadProgress(f32),
    DownloadDone(Result<PathBuf, String>),
}

fn host_matches(host: &str, suffix: &str) -> bool {
    let h = host.to_ascii_lowercase();
    let s = suffix.to_ascii_lowercase();
    h == s || h.ends_with(&format!(".{s}"))
}

fn extract_https_host(url: &str) -> Option<&str> {
    let rest = url.trim().strip_prefix("https://")?;
    let authority = rest.split(['/', '?', '#']).next()?;
    if authority.is_empty() || authority.contains('@') {
        return None;
    }
    let host = authority.split(':').next().unwrap_or(authority);
    (!host.is_empty()).then_some(host)
}

pub fn is_trusted_update_url(url: &str, allow_cdn_redirects: bool) -> bool {
    let Some(host) = extract_https_host(url) else {
        return false;
    };
    if TRUSTED_BASE_HOSTS.iter().any(|s| host_matches(host, s)) {
        return true;
    }
    allow_cdn_redirects && TRUSTED_CDN_HOSTS.iter().any(|s| host_matches(host, s))
}

pub fn is_own_release_asset(url: &str) -> bool {
    let trimmed = url.trim();
    let prefix = format!("https://github.com/{GITHUB_OWNER}/{GITHUB_REPO}/releases/download/");
    trimmed.len() >= prefix.len()
        && trimmed[..prefix.len()].eq_ignore_ascii_case(&prefix)
        && !trimmed.contains("/../")
        && is_trusted_update_url(trimmed, false)
}

pub fn is_own_release_page(url: &str) -> bool {
    let trimmed = url.trim();
    let prefix = format!("https://github.com/{GITHUB_OWNER}/{GITHUB_REPO}/releases");
    trimmed.len() >= prefix.len()
        && trimmed[..prefix.len()].eq_ignore_ascii_case(&prefix)
        && !trimmed.contains("/../")
        && is_trusted_update_url(trimmed, false)
}

pub fn is_newer_version(remote: &str, current: &str) -> bool {
    let parse_parts = |s: &str| -> (Vec<u64>, bool) {
        let trimmed = s.trim().trim_start_matches(['v', 'V']);
        let (core, is_pre) = match trimmed.split_once('-') {
            Some((c, _)) => (c, true),
            None => (trimmed, false),
        };
        let nums = core
            .split('.')
            .map(|p| p.trim().parse::<u64>().unwrap_or(0))
            .collect::<Vec<_>>();
        (nums, is_pre)
    };
    let (r, r_pre) = parse_parts(remote);
    let (c, c_pre) = parse_parts(current);
    let len = r.len().max(c.len());
    for i in 0..len {
        let rv = *r.get(i).unwrap_or(&0);
        let cv = *c.get(i).unwrap_or(&0);
        if rv != cv {
            return rv > cv;
        }
    }
    // Equal numeric components: stable release beats pre-release.
    !r_pre && c_pre
}

fn open_trusted_get(start_url: &str, allow_cdn_redirects: bool, extra_headers: &[(&str, &str)]) -> Result<ureq::Response, String> {
    let agent = ureq::AgentBuilder::new()
        .redirects(0)
        .timeout_connect(Duration::from_secs(8))
        .timeout_read(Duration::from_secs(30))
        .build();
    let mut current = start_url.to_string();
    for _ in 0..6 {
        if !is_trusted_update_url(&current, allow_cdn_redirects) {
            return Err("Blocked untrusted update host or non-HTTPS URL".into());
        }
        let mut req = agent
            .get(&current)
            .set("User-Agent", &format!("GXPlayer-Windows-Updater/{CURRENT_VERSION}"));
        for (k, v) in extra_headers {
            req = req.set(k, v);
        }
        match req.call() {
            Ok(resp) => {
                let status = resp.status();
                if matches!(status, 301 | 302 | 303 | 307 | 308) {
                    let Some(loc) = resp.header("Location") else {
                        return Err("Redirect missing Location header".into());
                    };
                    if !is_trusted_update_url(loc, allow_cdn_redirects) {
                        return Err("Blocked redirect to untrusted update host".into());
                    }
                    current = loc.to_string();
                    continue;
                }
                return Ok(resp);
            }
            Err(ureq::Error::Status(code, resp)) => {
                if matches!(code, 301 | 302 | 303 | 307 | 308) {
                    if let Some(loc) = resp.header("Location") {
                        if !is_trusted_update_url(loc, allow_cdn_redirects) {
                            return Err("Blocked redirect to untrusted update host".into());
                        }
                        current = loc.to_string();
                        continue;
                    }
                }
                return Err(format!("HTTP {code}"));
            }
            Err(e) => return Err(e.to_string()),
        }
    }
    Err("Too many redirects".into())
}

fn read_bounded_string(resp: ureq::Response, max_bytes: usize) -> Result<String, String> {
    let mut reader = resp.into_reader().take((max_bytes + 1) as u64);
    let mut buf = Vec::new();
    reader.read_to_end(&mut buf).map_err(|e| e.to_string())?;
    if buf.len() > max_bytes {
        return Err("Update response exceeded size limit".into());
    }
    String::from_utf8(buf).map_err(|e| e.to_string())
}

pub fn parse_release_info_any(body: &str) -> Result<WindowsUpdateInfo, String> {
    let v: Value = serde_json::from_str(body).map_err(|e| e.to_string())?;
    let remote_version = v
        .get("versionName")
        .and_then(|x| x.as_str())
        .unwrap_or("")
        .trim()
        .trim_start_matches(['v', 'V'])
        .to_string();
    if remote_version.is_empty() {
        return Err("Missing versionName in version.json".into());
    }

    let version_code = v.get("versionCode").and_then(|x| x.as_u64()).unwrap_or(0);
    let release_title = v
        .get("releaseTitle")
        .and_then(|x| x.as_str())
        .filter(|s| !s.trim().is_empty())
        .map(str::to_string)
        .unwrap_or_else(|| format!("GX Player v{remote_version}"));
    let release_notes = v
        .get("releaseNotes")
        .and_then(|x| x.as_str())
        .unwrap_or("Bug fixes and improvements.")
        .to_string();
    let mandatory = v.get("mandatory").and_then(|x| x.as_bool()).unwrap_or(false);
    let published_at = v.get("publishedAt").and_then(|x| x.as_str()).unwrap_or("").to_string();

    let win_url = v
        .get("windowsDownloadUrl")
        .and_then(|x| x.as_str())
        .map(str::trim)
        .unwrap_or("");
    let win_sha = v
        .get("windowsSha256")
        .and_then(|x| x.as_str())
        .unwrap_or("")
        .trim()
        .to_ascii_lowercase();
    let win_size = v.get("windowsExeSize").and_then(|x| x.as_u64()).unwrap_or(0);

    if !win_url.is_empty() && is_own_release_asset(win_url) {
        return Ok(WindowsUpdateInfo {
            version_name: remote_version,
            version_code,
            release_title,
            release_notes,
            download_url: win_url.to_string(),
            has_direct_exe: true,
            exe_size: win_size,
            sha256: win_sha,
            mandatory,
            published_at,
        });
    }

    let fallback_page = format!("https://github.com/{GITHUB_OWNER}/{GITHUB_REPO}/releases/tag/v{remote_version}");
    Ok(WindowsUpdateInfo {
        version_name: remote_version,
        version_code,
        release_title,
        release_notes,
        download_url: fallback_page,
        has_direct_exe: false,
        exe_size: 0,
        sha256: String::new(),
        mandatory,
        published_at,
    })
}

pub fn parse_version_json(body: &str, current_version: &str) -> Result<Option<WindowsUpdateInfo>, String> {
    let info = parse_release_info_any(body)?;
    if !is_newer_version(&info.version_name, current_version) {
        return Ok(None);
    }
    Ok(Some(info))
}

/// Returns release notes and metadata for the currently installed build (bundled `version.json` fallback).
pub fn bundled_current_release() -> WindowsUpdateInfo {
    const BUNDLED_VERSION_JSON: &str = include_str!("../../version.json");
    if let Ok(mut info) = parse_release_info_any(BUNDLED_VERSION_JSON) {
        if info.version_name == CURRENT_VERSION {
            return info;
        }
        info.version_name = CURRENT_VERSION.to_string();
        info.release_title = format!("GX Player v{CURRENT_VERSION}");
        return info;
    }
    WindowsUpdateInfo {
        version_name: CURRENT_VERSION.to_string(),
        version_code: 0,
        release_title: format!("GX Player v{CURRENT_VERSION}"),
        release_notes: "• Antigravity Aurora design & dual-theme frosted glass workspace\n• Current Show live playback card & Current Update release notes\n• GX Jam E2EE watch together & verified GitHub OTA updates".into(),
        download_url: format!("https://github.com/{GITHUB_OWNER}/{GITHUB_REPO}/releases/tag/v{CURRENT_VERSION}"),
        has_direct_exe: false,
        exe_size: 0,
        sha256: String::new(),
        mandatory: false,
        published_at: String::new(),
    }
}

pub fn check_for_updates(current_version: &str) -> Result<Option<WindowsUpdateInfo>, String> {
    let ts = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map_or(0, |d| d.as_secs());
    let no_cache = [("Cache-Control", "no-cache, no-store, must-revalidate"), ("Pragma", "no-cache")];

    let cdn_url = format!("https://cdn.jsdelivr.net/gh/{GITHUB_OWNER}/{GITHUB_REPO}@main/version.json?t={ts}");
    if let Ok(resp) = open_trusted_get(&cdn_url, false, &no_cache) {
        if resp.status() == 200 {
            if let Ok(text) = read_bounded_string(resp, MAX_JSON_BYTES) {
                if let Ok(outcome) = parse_version_json(&text, current_version) {
                    return Ok(outcome);
                }
            }
        }
    }

    let raw_url = format!("https://raw.githubusercontent.com/{GITHUB_OWNER}/{GITHUB_REPO}/main/version.json?t={ts}");
    if let Ok(resp) = open_trusted_get(&raw_url, false, &no_cache) {
        if resp.status() == 200 {
            if let Ok(text) = read_bounded_string(resp, MAX_JSON_BYTES) {
                if let Ok(outcome) = parse_version_json(&text, current_version) {
                    return Ok(outcome);
                }
            }
        }
    }

    let api_url = format!("https://api.github.com/repos/{GITHUB_OWNER}/{GITHUB_REPO}/releases/latest");
    let resp = match open_trusted_get(&api_url, false, &[("Accept", "application/vnd.github.v3+json")]) {
        Ok(r) => r,
        Err(e) if e.contains("HTTP 404") => return Ok(None),
        Err(e) => return Err(e),
    };
    let text = read_bounded_string(resp, MAX_JSON_BYTES)?;
    let json: Value = serde_json::from_str(&text).map_err(|e| e.to_string())?;
    let tag = json
        .get("tag_name")
        .and_then(|x| x.as_str())
        .unwrap_or("")
        .trim()
        .trim_start_matches(['v', 'V'])
        .to_string();
    if tag.is_empty() || !is_newer_version(&tag, current_version) {
        return Ok(None);
    }

    let title = json
        .get("name")
        .and_then(|x| x.as_str())
        .filter(|s| !s.trim().is_empty())
        .unwrap_or(&tag)
        .to_string();
    let notes = json
        .get("body")
        .and_then(|x| x.as_str())
        .unwrap_or("No changelog provided.")
        .to_string();
    let published_at = json.get("published_at").and_then(|x| x.as_str()).unwrap_or("").to_string();

    let mut exe_url = String::new();
    let mut exe_size = 0u64;
    if let Some(assets) = json.get("assets").and_then(|x| x.as_array()) {
        for asset in assets {
            let name = asset.get("name").and_then(|x| x.as_str()).unwrap_or("");
            if name.to_ascii_lowercase().ends_with(".exe") {
                let candidate = asset.get("browser_download_url").and_then(|x| x.as_str()).unwrap_or("");
                if is_own_release_asset(candidate) {
                    exe_url = candidate.to_string();
                    exe_size = asset.get("size").and_then(|x| x.as_u64()).unwrap_or(0);
                    break;
                }
            }
        }
    }

    if !exe_url.is_empty() {
        return Ok(Some(WindowsUpdateInfo {
            version_name: tag,
            version_code: 0,
            release_title: title,
            release_notes: notes,
            download_url: exe_url,
            has_direct_exe: true,
            exe_size,
            sha256: String::new(),
            mandatory: false,
            published_at,
        }));
    }

    let html_url = json
        .get("html_url")
        .and_then(|x| x.as_str())
        .filter(|u| is_own_release_page(u))
        .map(str::to_string)
        .unwrap_or_else(|| format!("https://github.com/{GITHUB_OWNER}/{GITHUB_REPO}/releases"));
    Ok(Some(WindowsUpdateInfo {
        version_name: tag,
        version_code: 0,
        release_title: title,
        release_notes: notes,
        download_url: html_url,
        has_direct_exe: false,
        exe_size: 0,
        sha256: String::new(),
        mandatory: false,
        published_at,
    }))
}

pub fn updates_dir() -> PathBuf {
    let base = std::env::var_os("APPDATA")
        .map(PathBuf::from)
        .or_else(|| std::env::var_os("HOME").map(|h| PathBuf::from(h).join(".config")))
        .unwrap_or_else(std::env::temp_dir);
    base.join("PlayX").join("updates")
}

pub fn download_exe_update(
    download_url: &str,
    expected_sha256: &str,
    tx: &Sender<UpdateEvent>,
) -> Result<PathBuf, String> {
    if !is_own_release_asset(download_url) {
        return Err("Blocked untrusted OTA download URL".into());
    }
    let resp = open_trusted_get(download_url, true, &[("Accept", "*/*")])?;
    let total = resp
        .header("Content-Length")
        .and_then(|v| v.parse::<u64>().ok())
        .unwrap_or(0);
    let dir = updates_dir();
    std::fs::create_dir_all(&dir).map_err(|e| e.to_string())?;
    let tmp = dir.join("GX-Player.update.tmp");
    let dest = dir.join("GX-Player.update.exe");
    let _ = std::fs::remove_file(&tmp);

    let mut out = File::create(&tmp).map_err(|e| e.to_string())?;
    let mut reader = resp.into_reader();
    let mut buf = [0u8; 32 * 1024];
    let mut downloaded = 0u64;
    let mut hasher = Sha256::new();
    loop {
        let n = reader.read(&mut buf).map_err(|e| e.to_string())?;
        if n == 0 {
            break;
        }
        out.write_all(&buf[..n]).map_err(|e| e.to_string())?;
        hasher.update(&buf[..n]);
        downloaded += n as u64;
        if total > 0 {
            let _ = tx.send(UpdateEvent::DownloadProgress((downloaded as f32 / total as f32).clamp(0.0, 1.0)));
        }
    }
    out.flush().map_err(|e| e.to_string())?;
    drop(out);

    if downloaded < 100_000 {
        let _ = std::fs::remove_file(&tmp);
        return Err("Downloaded update file is unexpectedly small".into());
    }

    let expected = expected_sha256.trim().to_ascii_lowercase();
    if !expected.is_empty() {
        let actual = format!("{:x}", hasher.finalize());
        if actual != expected {
            let _ = std::fs::remove_file(&tmp);
            return Err("Downloaded update failed SHA-256 integrity verification".into());
        }
    }

    if dest.exists() {
        let _ = std::fs::remove_file(&dest);
    }
    std::fs::rename(&tmp, &dest).map_err(|e| e.to_string())?;
    let _ = tx.send(UpdateEvent::DownloadProgress(1.0));
    Ok(dest)
}

pub fn open_release_in_browser(url: &str) -> Result<(), String> {
    if !is_own_release_page(url) && !is_own_release_asset(url) {
        return Err("Blocked untrusted URL".into());
    }
    #[cfg(windows)]
    {
        std::process::Command::new("cmd")
            .args(["/c", "start", "", url])
            .spawn()
            .map_err(|e| e.to_string())?;
    }
    #[cfg(not(windows))]
    {
        let _ = url;
    }
    Ok(())
}

/// Schedules replacing the running `GX-Player.exe` on exit and relaunching the updated binary.
pub fn apply_windows_update_and_relaunch(staged_exe: &Path) -> Result<(), String> {
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        const CREATE_NO_WINDOW: u32 = 0x0800_0000;
        let current_exe = std::env::current_exe().map_err(|e| e.to_string())?;
        let pid = std::process::id();
        let script = updates_dir().join("apply_update.cmd");
        let body = format!(
            "@echo off\r\n\
             setlocal\r\n\
             :wait_loop\r\n\
             tasklist /FI \"PID eq {pid}\" 2>NUL | find /I \"{pid}\" >NUL\r\n\
             if not errorlevel 1 (\r\n\
               timeout /t 1 /nobreak >NUL\r\n\
               goto wait_loop\r\n\
             )\r\n\
             copy /Y \"{src}\" \"{dst}\" >NUL\r\n\
             if errorlevel 1 exit /b 1\r\n\
             start \"\" \"{dst}\"\r\n\
             del /Q \"{src}\" >NUL 2>&1\r\n",
            src = staged_exe.display(),
            dst = current_exe.display(),
        );
        std::fs::write(&script, body).map_err(|e| e.to_string())?;
        std::process::Command::new("cmd")
            .args(["/c", &script.to_string_lossy()])
            .creation_flags(CREATE_NO_WINDOW)
            .spawn()
            .map_err(|e| e.to_string())?;
        Ok(())
    }
    #[cfg(not(windows))]
    {
        let _ = staged_exe;
        Err("Self-update apply is only supported on Windows".into())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn semver_comparison() {
        assert!(is_newer_version("1.0.5", "1.0.4"));
        assert!(is_newer_version("v1.1.0", "1.0.9"));
        assert!(is_newer_version("1.0.4", "1.0.4-rc1"));
        assert!(!is_newer_version("1.0.4", "1.0.4"));
        assert!(!is_newer_version("1.0.3", "1.0.4"));
    }

    #[test]
    fn security_url_checks() {
        assert!(is_own_release_asset(
            "https://github.com/hellogravitagency-maker/Play_X/releases/download/v1.0.5/GX-Player.exe"
        ));
        assert!(!is_own_release_asset(
            "https://github.com/other/repo/releases/download/v1.0.5/GX-Player.exe"
        ));
        assert!(!is_own_release_asset(
            "http://github.com/hellogravitagency-maker/Play_X/releases/download/v1.0.5/GX-Player.exe"
        ));
        assert!(!is_own_release_asset(
            "https://github.com/hellogravitagency-maker/Play_X/releases/download/../gx-player.exe"
        ));
        assert!(is_trusted_update_url("https://objects.githubusercontent.com/file", false));
        assert!(is_trusted_update_url("https://release-assets.githubusercontent.com/file", true));
        assert!(!is_trusted_update_url("https://evil.example.com/file", true));
    }

    #[test]
    fn parse_version_json_handles_android_and_windows_fields() {
        let android_only = r#"{
            "versionCode": 6,
            "versionName": "1.0.5",
            "releaseTitle": "GX Player v1.0.5",
            "releaseNotes": "OTA update",
            "downloadUrl": "https://github.com/hellogravitagency-maker/Play_X/releases/download/v1.0.5/GX-Player.apk"
        }"#;
        let info = parse_version_json(android_only, "1.0.4").unwrap().unwrap();
        assert_eq!(info.version_name, "1.0.5");
        assert!(!info.has_direct_exe);
        assert!(is_own_release_page(&info.download_url));

        let with_win = r#"{
            "versionCode": 6,
            "versionName": "1.0.5",
            "releaseTitle": "GX Player v1.0.5",
            "releaseNotes": "Desktop + Android",
            "windowsDownloadUrl": "https://github.com/hellogravitagency-maker/Play_X/releases/download/v1.0.5/GX-Player.exe",
            "windowsExeSize": 23400000,
            "windowsSha256": "abc123"
        }"#;
        let info2 = parse_version_json(with_win, "1.0.4").unwrap().unwrap();
        assert!(info2.has_direct_exe);
        assert_eq!(info2.exe_size, 23400000);
        assert_eq!(info2.sha256, "abc123");
    }

    #[test]
    fn bundled_current_release_matches_current_version() {
        let cur = bundled_current_release();
        assert_eq!(cur.version_name, CURRENT_VERSION);
        assert!(!cur.release_notes.trim().is_empty());
    }
}
