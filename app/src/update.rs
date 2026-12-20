//! GitHub OTA update checker & verified `.exe` downloader for GX Player Desktop.

use base64::engine::general_purpose::STANDARD as B64;
use base64::Engine as _;
use gx_crypto::identity::verify_ed25519;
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

/// Embedded Ed25519 verifying key for `version.json.sig` (32-byte public key hex).
pub const MANIFEST_VERIFYING_KEY_HEX: &str =
    "d0d3c354108455039a63c699e029d0ac9ca906f66ff36243d2822c5b4edc1ee0";

const MAX_JSON_BYTES: usize = 4 * 1024 * 1024;
const MAX_SIG_BYTES: usize = 1024;
const TRUSTED_BASE_HOSTS: &[&str] = &[
    "github.com",
    "githubusercontent.com",
    "githubassets.com",
    "cdn.jsdelivr.net",
];
const TRUSTED_CDN_HOSTS: &[&str] = &[
    "s3.amazonaws.com",
    "blob.core.windows.net",
    "fastly.net",
    "cloudfront.net",
];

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

fn open_trusted_get(
    start_url: &str,
    allow_cdn_redirects: bool,
    extra_headers: &[(&str, &str)],
) -> Result<ureq::Response, String> {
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
        let mut req = agent.get(&current).set(
            "User-Agent",
            &format!("GXPlayer-Windows-Updater/{CURRENT_VERSION}"),
        );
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

fn read_bounded_bytes(resp: ureq::Response, max_bytes: usize) -> Result<Vec<u8>, String> {
    let mut reader = resp.into_reader().take((max_bytes + 1) as u64);
    let mut buf = Vec::new();
    reader.read_to_end(&mut buf).map_err(|e| e.to_string())?;
    if buf.len() > max_bytes {
        return Err("Update response exceeded size limit".into());
    }
    Ok(buf)
}

fn decode_hex_bytes(s: &str) -> Result<Vec<u8>, String> {
    let trimmed = s.trim();
    if trimmed.is_empty() || !trimmed.len().is_multiple_of(2) {
        return Err("Invalid hex string length".into());
    }
    let mut out = Vec::with_capacity(trimmed.len() / 2);
    let (chunks, _) = trimmed.as_bytes().as_chunks::<2>();
    for chunk in chunks {
        let hi = (chunk[0] as char)
            .to_digit(16)
            .ok_or_else(|| "Invalid hex character".to_string())?;
        let lo = (chunk[1] as char)
            .to_digit(16)
            .ok_or_else(|| "Invalid hex character".to_string())?;
        out.push(((hi << 4) | lo) as u8);
    }
    Ok(out)
}

fn decode_manifest_signature(sig_bytes: &[u8]) -> Result<[u8; 64], String> {
    if sig_bytes.is_empty() {
        return Err("Missing update manifest signature".into());
    }
    if let Ok(text) = std::str::from_utf8(sig_bytes) {
        let trimmed = text.trim();
        if trimmed.is_empty() {
            return Err("Empty update manifest signature".into());
        }
        if let Ok(decoded) = B64.decode(trimmed) {
            if let Ok(arr) = <[u8; 64]>::try_from(decoded.as_slice()) {
                return Ok(arr);
            }
        }
        if let Ok(decoded) = decode_hex_bytes(trimmed) {
            if let Ok(arr) = <[u8; 64]>::try_from(decoded.as_slice()) {
                return Ok(arr);
            }
        }
    }
    <[u8; 64]>::try_from(sig_bytes)
        .map_err(|_| "Invalid Ed25519 signature encoding in version.json.sig".into())
}

/// Verifies `version.json` bytes against `version.json.sig` using an explicit 32-byte Ed25519 public key.
pub fn verify_manifest_signature_with_pubkey(
    manifest_bytes: &[u8],
    sig_bytes: &[u8],
    pubkey_bytes: &[u8],
) -> Result<(), String> {
    let sig = decode_manifest_signature(sig_bytes)?;
    let valid = verify_ed25519(pubkey_bytes.to_vec(), manifest_bytes.to_vec(), sig.to_vec())
        .map_err(|_| "Invalid Ed25519 verifying key or signature".to_string())?;
    if !valid {
        return Err("Update manifest signature verification failed".into());
    }
    Ok(())
}

/// Verifies `version.json` bytes against `version.json.sig` using the embedded release public key.
pub fn verify_manifest_signature(manifest_bytes: &[u8], sig_bytes: &[u8]) -> Result<(), String> {
    let pubkey = decode_hex_bytes(MANIFEST_VERIFYING_KEY_HEX)?;
    verify_manifest_signature_with_pubkey(manifest_bytes, sig_bytes, &pubkey)
}

/// Verifies the detached Ed25519 manifest signature before parsing `version.json`.
pub fn verify_and_parse_signed_manifest(
    manifest_bytes: &[u8],
    sig_bytes: &[u8],
    current_version: &str,
) -> Result<Option<WindowsUpdateInfo>, String> {
    verify_manifest_signature(manifest_bytes, sig_bytes)?;
    let body = std::str::from_utf8(manifest_bytes)
        .map_err(|e| format!("Invalid UTF-8 in signed version.json: {e}"))?;
    parse_version_json(body, current_version)
}

/// Validates a 64-character hex-encoded SHA-256 digest and returns it lowercased.
pub fn validate_sha256_hex(expected_sha256: &str) -> Result<String, String> {
    let expected = expected_sha256.trim().to_ascii_lowercase();
    if expected.len() != 64 || !expected.bytes().all(|b| b.is_ascii_hexdigit()) {
        return Err("Missing or malformed SHA-256 digest for Windows update".into());
    }
    Ok(expected)
}

/// Verifies a hex-encoded SHA-256 digest against the expected value (case-insensitive).
pub fn verify_sha256_digest(actual_hex: &str, expected_sha256: &str) -> Result<(), String> {
    let expected = validate_sha256_hex(expected_sha256)?;
    if actual_hex.trim().to_ascii_lowercase() != expected {
        return Err("Downloaded update failed SHA-256 integrity verification".into());
    }
    Ok(())
}

/// Computes and verifies the SHA-256 digest of in-memory update bytes.
pub fn verify_exe_sha256_bytes(bytes: &[u8], expected_sha256: &str) -> Result<(), String> {
    let actual = format!("{:x}", Sha256::digest(bytes));
    verify_sha256_digest(&actual, expected_sha256)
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
    let mandatory = v
        .get("mandatory")
        .and_then(|x| x.as_bool())
        .unwrap_or(false);
    let published_at = v
        .get("publishedAt")
        .and_then(|x| x.as_str())
        .unwrap_or("")
        .to_string();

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
    let win_size = v
        .get("windowsExeSize")
        .and_then(|x| x.as_u64())
        .unwrap_or(0);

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

    let fallback_page =
        format!("https://github.com/{GITHUB_OWNER}/{GITHUB_REPO}/releases/tag/v{remote_version}");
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

pub fn parse_version_json(
    body: &str,
    current_version: &str,
) -> Result<Option<WindowsUpdateInfo>, String> {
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

fn fetch_and_verify_mirror(
    manifest_url: &str,
    sig_url: &str,
    current_version: &str,
    headers: &[(&str, &str)],
) -> Result<Option<WindowsUpdateInfo>, String> {
    let manifest_resp = open_trusted_get(manifest_url, false, headers)?;
    if manifest_resp.status() != 200 {
        return Err(format!("Manifest HTTP {}", manifest_resp.status()));
    }
    let manifest_bytes = read_bounded_bytes(manifest_resp, MAX_JSON_BYTES)?;

    let sig_resp = open_trusted_get(sig_url, false, headers)
        .map_err(|e| format!("Failed to fetch version.json.sig ({e})"))?;
    if sig_resp.status() != 200 {
        return Err(format!("Signature HTTP {}", sig_resp.status()));
    }
    let sig_bytes = read_bounded_bytes(sig_resp, MAX_SIG_BYTES)?;

    verify_and_parse_signed_manifest(&manifest_bytes, &sig_bytes, current_version)
}

pub fn check_for_updates(current_version: &str) -> Result<Option<WindowsUpdateInfo>, String> {
    let ts = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map_or(0, |d| d.as_secs());
    let no_cache = [
        ("Cache-Control", "no-cache, no-store, must-revalidate"),
        ("Pragma", "no-cache"),
    ];

    // Check raw.githubusercontent.com first because jsDelivr caches @main aggressively
    // and can temporarily serve stale or mismatched manifest/signature pairs.
    let mirrors = [
        (
            "raw.githubusercontent.com",
            format!(
                "https://raw.githubusercontent.com/{GITHUB_OWNER}/{GITHUB_REPO}/main/version.json?t={ts}"
            ),
            format!(
                "https://raw.githubusercontent.com/{GITHUB_OWNER}/{GITHUB_REPO}/main/version.json.sig?t={ts}"
            ),
        ),
        (
            "cdn.jsdelivr.net",
            format!(
                "https://cdn.jsdelivr.net/gh/{GITHUB_OWNER}/{GITHUB_REPO}@main/version.json?t={ts}"
            ),
            format!(
                "https://cdn.jsdelivr.net/gh/{GITHUB_OWNER}/{GITHUB_REPO}@main/version.json.sig?t={ts}"
            ),
        ),
    ];

    let mut last_err = String::from("Unable to verify signed update manifest");
    for (host, manifest_url, sig_url) in mirrors {
        match fetch_and_verify_mirror(&manifest_url, &sig_url, current_version, &no_cache) {
            Ok(outcome) => return Ok(outcome),
            Err(err) => last_err = format!("{host}: {err}"),
        }
    }
    Err(last_err)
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
    let expected_sha256 = validate_sha256_hex(expected_sha256)?;
    let resp = open_trusted_get(download_url, true, &[("Accept", "*/*")])?;
    if resp.status() != 200 {
        return Err(format!("Download HTTP {}", resp.status()));
    }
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
            let _ = tx.send(UpdateEvent::DownloadProgress(
                (downloaded as f32 / total as f32).clamp(0.0, 1.0),
            ));
        }
    }
    out.flush().map_err(|e| e.to_string())?;
    drop(out);

    if downloaded < 100_000 {
        let _ = std::fs::remove_file(&tmp);
        return Err("Downloaded update file is unexpectedly small".into());
    }

    let actual = format!("{:x}", hasher.finalize());
    if let Err(err) = verify_sha256_digest(&actual, &expected_sha256) {
        let _ = std::fs::remove_file(&tmp);
        return Err(err);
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

fn escape_cmd_value(s: &str) -> String {
    s.replace('%', "%%")
}

/// Builds the Windows self-update batch script that waits for `pid` to exit,
/// stages a copy beside `current_exe`, atomically replaces it with retries,
/// relaunches from `current_exe`'s directory, and logs any failure.
pub fn build_apply_update_script(
    staged_exe: &Path,
    current_exe: &Path,
    pid: u32,
    log_path: &Path,
) -> String {
    let dst_dir = current_exe
        .parent()
        .unwrap_or_else(|| Path::new("."))
        .to_string_lossy();
    let staged_copy = PathBuf::from(format!("{}.ota_new", current_exe.display()));
    let src = escape_cmd_value(&staged_exe.to_string_lossy());
    let dst = escape_cmd_value(&current_exe.to_string_lossy());
    let tmp = escape_cmd_value(&staged_copy.to_string_lossy());
    let dir = escape_cmd_value(&dst_dir);
    let log = escape_cmd_value(&log_path.to_string_lossy());
    format!(
        "@echo off\r\n\
         setlocal\r\n\
         set \"SRC={src}\"\r\n\
         set \"DST={dst}\"\r\n\
         set \"TMP={tmp}\"\r\n\
         set \"DIR={dir}\"\r\n\
         set \"LOG={log}\"\r\n\
         if not exist \"%SRC%\" (\r\n\
           >>\"%LOG%\" echo Staged update missing: %SRC%\r\n\
           exit /b 2\r\n\
         )\r\n\
         set /a WAITS=0\r\n\
         :wait_loop\r\n\
         set \"STILL_RUNNING=\"\r\n\
         for /f \"tokens=2 delims=,\" %%P in ('tasklist /FI \"PID eq {pid}\" /NH /FO CSV 2^>NUL') do (\r\n\
           if \"%%~P\"==\"{pid}\" set \"STILL_RUNNING=1\"\r\n\
         )\r\n\
         if defined STILL_RUNNING (\r\n\
           set /a WAITS+=1\r\n\
           if %WAITS% GEQ 60 (\r\n\
             >>\"%LOG%\" echo Timed out waiting for PID {pid} to exit\r\n\
             exit /b 3\r\n\
           )\r\n\
           ping -n 2 127.0.0.1 >NUL\r\n\
           goto wait_loop\r\n\
         )\r\n\
         set /a TRIES=0\r\n\
         :replace_loop\r\n\
         copy /Y \"%SRC%\" \"%TMP%\" >NUL 2>>\"%LOG%\"\r\n\
         if errorlevel 1 goto retry_replace\r\n\
         move /Y \"%TMP%\" \"%DST%\" >NUL 2>>\"%LOG%\"\r\n\
         if not errorlevel 1 goto replace_ok\r\n\
         :retry_replace\r\n\
         del /Q \"%TMP%\" >NUL 2>&1\r\n\
         set /a TRIES+=1\r\n\
         if %TRIES% GEQ 30 (\r\n\
           >>\"%LOG%\" echo Failed to replace %DST% from %SRC%\r\n\
           exit /b 1\r\n\
         )\r\n\
         ping -n 2 127.0.0.1 >NUL\r\n\
         goto replace_loop\r\n\
         :replace_ok\r\n\
         start \"\" /D \"%DIR%\" \"%DST%\"\r\n\
         del /Q \"%SRC%\" >NUL 2>&1\r\n\
         exit /b 0\r\n"
    )
}

/// Schedules replacing the running `GX-Player.exe` on exit and relaunching the updated binary.
pub fn apply_windows_update_and_relaunch(staged_exe: &Path) -> Result<(), String> {
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        const CREATE_NO_WINDOW: u32 = 0x0800_0000;
        if !staged_exe.is_file() {
            return Err("Staged update executable not found".into());
        }
        let current_exe = std::env::current_exe().map_err(|e| e.to_string())?;
        let pid = std::process::id();
        let dir = updates_dir();
        std::fs::create_dir_all(&dir).map_err(|e| e.to_string())?;
        let script = dir.join("apply_update.cmd");
        let log_path = dir.join("apply_update.log");
        let body = build_apply_update_script(staged_exe, &current_exe, pid, &log_path);
        std::fs::write(&script, body).map_err(|e| e.to_string())?;
        // /d skips AutoRun, /s preserves inner quotes around paths containing spaces.
        let cmd_arg = format!("/d /s /c \"\"{}\"\"", script.to_string_lossy());
        std::process::Command::new("cmd")
            .raw_arg(cmd_arg)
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
        assert!(is_trusted_update_url(
            "https://objects.githubusercontent.com/file",
            false
        ));
        assert!(is_trusted_update_url(
            "https://release-assets.githubusercontent.com/file",
            true
        ));
        assert!(!is_trusted_update_url(
            "https://evil.example.com/file",
            true
        ));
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

    #[test]
    fn checked_in_version_json_and_sig_verify_cleanly() {
        let manifest = include_bytes!("../../version.json");
        let sig = include_bytes!("../../version.json.sig");
        verify_manifest_signature(manifest, sig).expect("checked-in version.json.sig must verify");

        let info = verify_and_parse_signed_manifest(manifest, sig, "0.0.0")
            .expect("verified manifest must parse")
            .expect("checked-in release must be newer than 0.0.0");
        assert!(!info.version_name.is_empty());
        assert!(info.has_direct_exe);
    }

    #[test]
    fn tampered_version_json_is_rejected() {
        let manifest = include_bytes!("../../version.json");
        let parsed = parse_release_info_any(std::str::from_utf8(manifest).unwrap()).unwrap();
        let needle = format!("\"{}\"", parsed.version_name);
        let mut tampered = manifest.to_vec();
        let pos = tampered
            .windows(needle.len())
            .position(|w| w == needle.as_bytes())
            .expect("version literal present");
        let last_digit = pos + needle.len() - 2;
        tampered[last_digit] = if tampered[last_digit] == b'0' {
            b'1'
        } else {
            b'0'
        };
        let sig = include_bytes!("../../version.json.sig");

        assert!(verify_manifest_signature(&tampered, sig).is_err());
        assert!(verify_and_parse_signed_manifest(&tampered, sig, "0.0.0").is_err());
    }

    #[test]
    fn missing_bad_or_wrong_key_signature_is_rejected() {
        let manifest = include_bytes!("../../version.json");
        let sig = include_bytes!("../../version.json.sig");

        assert!(verify_manifest_signature(manifest, b"").is_err());
        assert!(verify_manifest_signature(manifest, b"   \n").is_err());
        assert!(verify_manifest_signature(manifest, b"not-a-signature").is_err());

        let mut bad_sig = sig.to_vec();
        bad_sig[0] = if bad_sig[0] == b'A' { b'B' } else { b'A' };
        assert!(verify_manifest_signature(manifest, &bad_sig).is_err());

        let wrong_pubkey = [0x11u8; 32];
        assert!(verify_manifest_signature_with_pubkey(manifest, sig, &wrong_pubkey).is_err());
    }

    #[test]
    fn exe_sha256_check_accepts_match_and_rejects_mismatch_or_empty() {
        let payload = b"synthetic-gx-player-binary";
        let digest = format!("{:x}", Sha256::digest(payload));
        assert!(verify_exe_sha256_bytes(payload, &digest).is_ok());
        assert!(verify_exe_sha256_bytes(payload, "").is_err());
        assert!(verify_exe_sha256_bytes(b"tampered-binary", &digest).is_err());
    }

    #[test]
    fn download_exe_update_fails_fast_on_missing_sha256() {
        let (tx, _rx) = std::sync::mpsc::channel();
        let url = format!(
            "https://github.com/{GITHUB_OWNER}/{GITHUB_REPO}/releases/download/v1.0.16/GX-Player.exe"
        );
        let err = download_exe_update(&url, "", &tx).unwrap_err();
        assert!(err.contains("SHA-256"), "unexpected error: {err}");
        let err2 = download_exe_update(&url, "not-a-hash", &tx).unwrap_err();
        assert!(err2.contains("SHA-256"), "unexpected error: {err2}");
    }

    #[test]
    fn apply_update_script_avoids_timeout_and_matches_exact_pid() {
        let script = build_apply_update_script(
            Path::new(r"C:\Users\Test User\AppData\Roaming\PlayX\updates\GX-Player.update.exe"),
            Path::new(r"C:\Program Files\GX Player\GX-Player.exe"),
            4242,
            Path::new(r"C:\Users\Test User\AppData\Roaming\PlayX\updates\apply_update.log"),
        );
        assert!(
            !script.contains("timeout /t"),
            "timeout /t fails under CREATE_NO_WINDOW"
        );
        assert!(script.contains("ping -n 2 127.0.0.1 >NUL"));
        assert!(script.contains("tasklist /FI \"PID eq 4242\" /NH /FO CSV"));
        assert!(script.contains("if \"%%~P\"==\"4242\""));
        assert!(script.contains(".ota_new"));
        assert!(script.contains("move /Y"));
        assert!(script.contains("start \"\" /D \"%DIR%\" \"%DST%\""));
        assert!(script.contains("%LOG%"));
    }

    #[cfg(windows)]
    #[test]
    fn apply_update_script_replaces_and_relaunches_in_temp_dir() {
        use std::os::windows::process::CommandExt;
        const CREATE_NO_WINDOW: u32 = 0x0800_0000;
        let unique = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap()
            .as_nanos();
        let root = std::env::temp_dir().join(format!("gx_ota test_{unique}"));
        let stage_dir = root.join("stage dir");
        let app_dir = root.join("app dir");
        std::fs::create_dir_all(&stage_dir).unwrap();
        std::fs::create_dir_all(&app_dir).unwrap();

        let marker = root.join("relaunched.txt");
        let staged = stage_dir.join("dummy.update.cmd");
        let target = app_dir.join("dummy.cmd");
        let log_path = stage_dir.join("apply_update.log");
        let script_path = stage_dir.join("apply_update.cmd");

        std::fs::write(&target, "@echo off\r\necho old\r\n").unwrap();
        std::fs::write(
            &staged,
            format!("@echo off\r\necho updated>\"{}\"\r\n", marker.display()),
        )
        .unwrap();

        // Use a guaranteed non-existent PID (0xFFFF_FFF0) so tasklist wait finishes immediately.
        let body = build_apply_update_script(&staged, &target, 4_294_967_280, &log_path);
        std::fs::write(&script_path, body).unwrap();

        let cmd_arg = format!("/d /s /c \"\"{}\"\"", script_path.to_string_lossy());
        let status = std::process::Command::new("cmd")
            .raw_arg(cmd_arg)
            .creation_flags(CREATE_NO_WINDOW)
            .status()
            .expect("spawn apply_update.cmd");
        assert!(status.success(), "apply_update.cmd exited with {status}");

        let updated = std::fs::read_to_string(&target).unwrap();
        assert!(updated.contains("updated"), "target was not replaced: {updated}");
        assert!(!staged.exists(), "staged update file should be removed");
        assert!(
            !PathBuf::from(format!("{}.ota_new", target.display())).exists(),
            "temp copy should be moved away"
        );

        // Give the detached `start "" /D ...` relaunch a moment to write the marker.
        let mut saw_marker = false;
        for _ in 0..40 {
            if marker.exists() {
                saw_marker = true;
                break;
            }
            std::thread::sleep(Duration::from_millis(100));
        }
        assert!(saw_marker, "updated dummy target was not relaunched");
        let _ = std::fs::remove_dir_all(&root);
    }
}
