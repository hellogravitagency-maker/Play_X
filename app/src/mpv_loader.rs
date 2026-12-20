//! Runtime delay-loader and official downloader for `libmpv-2.dll` on Windows.
//!
//! Together with the `mpv_delay` static shim generated in `app/build.rs`, this module
//! keeps `libmpv-2.dll` completely out of `GX-Player.exe`'s PE import table so standalone
//! copies (e.g. received via Telegram, browser, or email without the DLL beside them) start
//! cleanly with zero Windows "libmpv-2.dll was not found" system error dialogs.

use std::fs::{self, File};
use std::io::{Read, Write};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicUsize, Ordering};
use std::sync::Mutex;
use std::time::{Duration, SystemTime, UNIX_EPOCH};

pub const LIBMPV_DLL_NAME: &str = "libmpv-2.dll";
const MPV_RELEASES_API: &str =
    "https://api.github.com/repos/shinchiro/mpv-winbuild-cmake/releases/latest";
const MIN_VALID_DLL_BYTES: u64 = 1024 * 1024;
const MAX_ARCHIVE_BYTES: u64 = 350 * 1024 * 1024;

static LOADED_HANDLE: AtomicUsize = AtomicUsize::new(0);
static LOAD_LOCK: Mutex<()> = Mutex::new(());

const ALLOWED_DOWNLOAD_HOSTS: &[&str] = &[
    "api.github.com",
    "github.com",
    "githubusercontent.com",
    "githubassets.com",
];

fn host_allowed(url: &str) -> bool {
    let Some(rest) = url.trim().strip_prefix("https://") else {
        return false;
    };
    let Some(authority) = rest.split(['/', '?', '#']).next() else {
        return false;
    };
    if authority.is_empty() || authority.contains('@') {
        return false;
    }
    let host = authority
        .split(':')
        .next()
        .unwrap_or(authority)
        .to_ascii_lowercase();
    ALLOWED_DOWNLOAD_HOSTS
        .iter()
        .any(|suffix| host == *suffix || host.ends_with(&format!(".{suffix}")))
}

/// Shared fallback folder where a standalone `GX-Player.exe` can cache `libmpv-2.dll`.
pub fn runtime_dir() -> PathBuf {
    if let Some(local) = std::env::var_os("LOCALAPPDATA") {
        return PathBuf::from(local).join("PlayX").join("runtime");
    }
    if let Some(home) = std::env::var_os("USERPROFILE").or_else(|| std::env::var_os("HOME")) {
        #[cfg(windows)]
        {
            return PathBuf::from(home)
                .join("AppData")
                .join("Local")
                .join("PlayX")
                .join("runtime");
        }
        #[cfg(not(windows))]
        {
            return PathBuf::from(home).join(".local").join("share").join("playx");
        }
    }
    std::env::temp_dir().join("gx_player_runtime")
}

/// Checks if `path` looks like a real Windows PE DLL (`MZ` header and plausible size).
pub fn is_valid_pe_dll(path: &Path) -> bool {
    let Ok(meta) = fs::metadata(path) else {
        return false;
    };
    if !meta.is_file() || meta.len() < MIN_VALID_DLL_BYTES {
        return false;
    }
    let Ok(mut f) = File::open(path) else {
        return false;
    };
    let mut magic = [0u8; 2];
    f.read_exact(&mut magic).is_ok() && magic == *b"MZ"
}

/// Searches standard local locations for `libmpv-2.dll`.
pub fn locate_libmpv() -> Option<PathBuf> {
    let mut candidates: Vec<PathBuf> = Vec::new();
    if let Ok(exe) = std::env::current_exe() {
        if let Some(dir) = exe.parent() {
            candidates.push(dir.join(LIBMPV_DLL_NAME));
        }
    }
    if let Some(manifest) = crate::installer::current_install_manifest() {
        candidates.push(PathBuf::from(manifest.install_dir).join(LIBMPV_DLL_NAME));
    }
    candidates.push(crate::installer::default_install_dir().join(LIBMPV_DLL_NAME));
    candidates.push(runtime_dir().join(LIBMPV_DLL_NAME));

    candidates
        .into_iter()
        .find(|p| p.is_file() && (!cfg!(windows) || is_valid_pe_dll(p)))
}

/// Returns true if `libmpv-2.dll` is already loaded or exists in any local search path.
pub fn is_available() -> bool {
    if cfg!(not(windows)) {
        return true;
    }
    LOADED_HANDLE.load(Ordering::Acquire) != 0 || locate_libmpv().is_some()
}

/// Ensures `libmpv-2.dll` is loaded on Windows (no-op on non-Windows platforms).
pub fn ensure_loaded() -> Result<PathBuf, String> {
    #[cfg(windows)]
    {
        if LOADED_HANDLE.load(Ordering::Acquire) != 0 {
            return locate_libmpv().ok_or_else(|| "libmpv-2.dll loaded".to_string());
        }
        let path = locate_libmpv().ok_or_else(|| {
            "libmpv-2.dll was not found beside GX-Player.exe or in the GX Player install folder."
                .to_string()
        })?;
        load_from_path(&path)?;
        Ok(path)
    }
    #[cfg(not(windows))]
    {
        Ok(PathBuf::from(LIBMPV_DLL_NAME))
    }
}

/// Loads `libmpv-2.dll` explicitly from `path` using `LOAD_WITH_ALTERED_SEARCH_PATH`.
pub fn load_from_path(path: &Path) -> Result<(), String> {
    #[cfg(windows)]
    {
        use std::os::windows::ffi::OsStrExt;
        use std::ptr::null_mut;

        const LOAD_WITH_ALTERED_SEARCH_PATH: u32 = 0x0000_0008;

        #[link(name = "kernel32")]
        unsafe extern "system" {
            fn LoadLibraryExW(
                lpLibFileName: *const u16,
                hFile: *mut std::ffi::c_void,
                dwFlags: u32,
            ) -> usize;
        }

        let _guard = LOAD_LOCK.lock().map_err(|_| "Loader lock poisoned".to_string())?;
        if LOADED_HANDLE.load(Ordering::Acquire) != 0 {
            return Ok(());
        }
        if !is_valid_pe_dll(path) {
            return Err(format!("{} is not a valid libmpv-2.dll binary.", path.display()));
        }
        let wide: Vec<u16> = path
            .as_os_str()
            .encode_wide()
            .chain(Some(0))
            .collect();
        let hmod = unsafe { LoadLibraryExW(wide.as_ptr(), null_mut(), LOAD_WITH_ALTERED_SEARCH_PATH) };
        if hmod == 0 {
            let err = std::io::Error::last_os_error();
            return Err(format!("Failed to load {}: {err}", path.display()));
        }
        LOADED_HANDLE.store(hmod, Ordering::Release);
        Ok(())
    }
    #[cfg(not(windows))]
    {
        let _ = path;
        Ok(())
    }
}

#[cfg(windows)]
#[no_mangle]
pub unsafe extern "C" fn gx_mpv_resolve(name: *const std::ffi::c_char) -> *const std::ffi::c_void {
    #[link(name = "kernel32")]
    unsafe extern "system" {
        fn GetProcAddress(hModule: isize, lpProcName: *const u8) -> *const std::ffi::c_void;
    }

    if name.is_null() {
        return std::ptr::null();
    }
    let mut hmod = LOADED_HANDLE.load(Ordering::Acquire);
    if hmod == 0 {
        if ensure_loaded().is_err() {
            return std::ptr::null();
        }
        hmod = LOADED_HANDLE.load(Ordering::Acquire);
    }
    if hmod == 0 {
        return std::ptr::null();
    }
    unsafe { GetProcAddress(hmod as isize, name.cast::<u8>()) }
}

/// Picks the best `mpv-dev-x86_64-*.7z` release asset URL from GitHub release JSON.
pub fn select_mpv_asset_url(release_json: &str) -> Result<(String, String, u64), String> {
    let val: serde_json::Value =
        serde_json::from_str(release_json).map_err(|e| format!("Invalid GitHub JSON: {e}"))?;
    let assets = val
        .get("assets")
        .and_then(|v| v.as_array())
        .ok_or_else(|| "Release JSON missing assets list".to_string())?;

    let mut fallback: Option<(String, String, u64)> = None;
    for asset in assets {
        let Some(name) = asset.get("name").and_then(|v| v.as_str()) else {
            continue;
        };
        let Some(url) = asset.get("browser_download_url").and_then(|v| v.as_str()) else {
            continue;
        };
        let size = asset.get("size").and_then(|v| v.as_u64()).unwrap_or(0);
        if !host_allowed(url) || !name.to_ascii_lowercase().ends_with(".7z") {
            continue;
        }
        let lower = name.to_ascii_lowercase();
        if lower.starts_with("mpv-dev-x86_64-") && !lower.contains("v3") {
            return Ok((name.to_string(), url.to_string(), size));
        }
        if fallback.is_none() && lower.starts_with("mpv-dev-x86_64-") {
            fallback = Some((name.to_string(), url.to_string(), size));
        }
    }
    fallback.ok_or_else(|| "Could not find Windows x64 libmpv archive in latest release".into())
}

fn open_allowed_get(url: &str) -> Result<ureq::Response, String> {
    let agent = ureq::AgentBuilder::new()
        .redirects(0)
        .timeout_connect(Duration::from_secs(12))
        .timeout_read(Duration::from_secs(45))
        .build();
    let mut current = url.to_string();
    for _ in 0..6 {
        if !host_allowed(&current) {
            return Err("Blocked untrusted download host or non-HTTPS URL".into());
        }
        let req = agent
            .get(&current)
            .set("User-Agent", &format!("GX-Player/{}", env!("CARGO_PKG_VERSION")));
        match req.call() {
            Ok(resp) => {
                let code = resp.status();
                if matches!(code, 301 | 302 | 303 | 307 | 308) {
                    let Some(loc) = resp.header("Location") else {
                        return Err("Redirect missing Location header".into());
                    };
                    if !host_allowed(loc) {
                        return Err("Blocked redirect to untrusted host".into());
                    }
                    current = loc.to_string();
                    continue;
                }
                return Ok(resp);
            }
            Err(ureq::Error::Status(code, resp)) => {
                if matches!(code, 301 | 302 | 303 | 307 | 308) {
                    if let Some(loc) = resp.header("Location") {
                        if !host_allowed(loc) {
                            return Err("Blocked redirect to untrusted host".into());
                        }
                        current = loc.to_string();
                        continue;
                    }
                }
                return Err(format!("Download server returned HTTP {code}"));
            }
            Err(e) => return Err(format!("Network error: {e}")),
        }
    }
    Err("Too many redirects while downloading libmpv-2.dll".into())
}

fn find_file_recursive(root: &Path, target_name: &str) -> Option<PathBuf> {
    let entries = fs::read_dir(root).ok()?;
    for entry in entries.flatten() {
        let p = entry.path();
        if p.is_file()
            && p.file_name()
                .is_some_and(|n| n.eq_ignore_ascii_case(target_name))
        {
            return Some(p);
        }
        if p.is_dir() {
            if let Some(found) = find_file_recursive(&p, target_name) {
                return Some(found);
            }
        }
    }
    None
}

/// Downloads the official Windows x64 `libmpv-2.dll` archive, extracts it with built-in
/// Windows `tar.exe`, validates the PE DLL, and installs it into `dest_dir\libmpv-2.dll`.
pub fn download_and_extract_libmpv(
    dest_dir: &Path,
    cancel: &AtomicBool,
    mut on_progress: impl FnMut(f32, &str, &str),
) -> Result<PathBuf, String> {
    on_progress(0.02, "Checking latest libmpv release…", "GitHub Releases");
    let api_resp = open_allowed_get(MPV_RELEASES_API)?;
    let json_body = api_resp
        .into_string()
        .map_err(|e| format!("Failed to read release metadata: {e}"))?;
    let (asset_name, asset_url, reported_size) = select_mpv_asset_url(&json_body)?;

    if cancel.load(Ordering::Relaxed) {
        return Err("Download cancelled by user.".into());
    }

    let stamp = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_nanos())
        .unwrap_or(0);
    let temp_root = std::env::temp_dir().join(format!("gx_mpv_dl_{stamp}"));
    let extract_dir = temp_root.join("extract");
    fs::create_dir_all(&extract_dir)
        .map_err(|e| format!("Failed to create temporary directory: {e}"))?;
    let archive_path = temp_root.join(&asset_name);

    let result = (|| -> Result<PathBuf, String> {
        let resp = open_allowed_get(&asset_url)?;
        let total = resp
            .header("Content-Length")
            .and_then(|s| s.parse::<u64>().ok())
            .filter(|&n| n > 0)
            .unwrap_or(reported_size);
        if total > MAX_ARCHIVE_BYTES {
            return Err("Downloaded libmpv archive exceeded safety size limit.".into());
        }

        let mut reader = resp.into_reader();
        let mut out = File::create(&archive_path)
            .map_err(|e| format!("Failed to create temporary archive: {e}"))?;
        let mut buf = vec![0u8; 256 * 1024];
        let mut downloaded = 0u64;
        loop {
            if cancel.load(Ordering::Relaxed) {
                return Err("Download cancelled by user.".into());
            }
            let n = reader
                .read(&mut buf)
                .map_err(|e| format!("Download interrupted: {e}"))?;
            if n == 0 {
                break;
            }
            downloaded += n as u64;
            if downloaded > MAX_ARCHIVE_BYTES {
                return Err("Downloaded libmpv archive exceeded safety size limit.".into());
            }
            out.write_all(&buf[..n])
                .map_err(|e| format!("Failed writing archive: {e}"))?;
            let ratio = if total > 0 {
                (downloaded as f32 / total as f32).clamp(0.0, 1.0)
            } else {
                0.5
            };
            let detail = if total > 0 {
                format!(
                    "{:.1} MB / {:.1} MB",
                    downloaded as f64 / (1024.0 * 1024.0),
                    total as f64 / (1024.0 * 1024.0)
                )
            } else {
                format!("{:.1} MB downloaded", downloaded as f64 / (1024.0 * 1024.0))
            };
            on_progress(0.04 + ratio * 0.72, "Downloading libmpv media engine…", &detail);
        }
        out.flush().map_err(|e| e.to_string())?;
        drop(out);

        if cancel.load(Ordering::Relaxed) {
            return Err("Download cancelled by user.".into());
        }

        on_progress(0.80, "Extracting libmpv-2.dll…", &asset_name);
        let mut tar_cmd = std::process::Command::new("tar");
        tar_cmd
            .arg("-xf")
            .arg(&archive_path)
            .arg("-C")
            .arg(&extract_dir);
        #[cfg(windows)]
        {
            use std::os::windows::process::CommandExt;
            const CREATE_NO_WINDOW: u32 = 0x0800_0000;
            tar_cmd.creation_flags(CREATE_NO_WINDOW);
        }
        let status = tar_cmd
            .status()
            .map_err(|e| format!("Could not run tar.exe to extract {asset_name}: {e}"))?;
        if !status.success() {
            return Err(format!(
                "Failed to extract {asset_name} (tar exited with {status}). You can place libmpv-2.dll beside GX-Player.exe manually."
            ));
        }

        let extracted_dll = find_file_recursive(&extract_dir, LIBMPV_DLL_NAME)
            .ok_or_else(|| format!("{LIBMPV_DLL_NAME} was not found inside {asset_name}"))?;
        if !is_valid_pe_dll(&extracted_dll) {
            return Err(format!("Extracted {LIBMPV_DLL_NAME} failed validation."));
        }

        fs::create_dir_all(dest_dir)
            .map_err(|e| format!("Failed to create {}: {e}", dest_dir.display()))?;
        let dest_dll = dest_dir.join(LIBMPV_DLL_NAME);
        let tmp_dst = dest_dir.join(format!("{LIBMPV_DLL_NAME}.gxsetup_tmp"));
        fs::copy(&extracted_dll, &tmp_dst)
            .map_err(|e| format!("Failed to copy {LIBMPV_DLL_NAME}: {e}"))?;
        if dest_dll.exists() {
            let bak = dest_dir.join(format!("{LIBMPV_DLL_NAME}.gxsetup_bak"));
            let _ = fs::remove_file(&bak);
            let _ = fs::rename(&dest_dll, &bak);
            match fs::rename(&tmp_dst, &dest_dll) {
                Ok(()) => {
                    let _ = fs::remove_file(&bak);
                }
                Err(e) => {
                    let _ = fs::rename(&bak, &dest_dll);
                    let _ = fs::remove_file(&tmp_dst);
                    return Err(format!("Failed to install {LIBMPV_DLL_NAME}: {e}"));
                }
            }
        } else {
            fs::rename(&tmp_dst, &dest_dll)
                .map_err(|e| format!("Failed to place {LIBMPV_DLL_NAME}: {e}"))?;
        }
        on_progress(1.0, "Media engine ready", &dest_dll.display().to_string());
        Ok(dest_dll)
    })();

    let _ = fs::remove_dir_all(&temp_root);
    result
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn enforces_https_github_host_allowlist() {
        assert!(host_allowed(
            "https://api.github.com/repos/shinchiro/mpv-winbuild-cmake/releases/latest"
        ));
        assert!(host_allowed(
            "https://github.com/shinchiro/mpv-winbuild-cmake/releases/download/v1/mpv.7z"
        ));
        assert!(host_allowed("https://objects.githubusercontent.com/abc"));
        assert!(!host_allowed("http://github.com/a/b"));
        assert!(!host_allowed("https://evil.example.com/libmpv.7z"));
        assert!(!host_allowed("https://user@github.com/a/b"));
    }

    #[test]
    fn picks_standard_x86_64_mpv_dev_archive() {
        let sample = r#"{
            "assets": [
                {"name": "mpv-dev-x86_64-v3-20261201.7z", "size": 50000000, "browser_download_url": "https://github.com/shinchiro/mpv-winbuild-cmake/releases/download/20261201/mpv-dev-x86_64-v3-20261201.7z"},
                {"name": "mpv-dev-x86_64-20261201.7z", "size": 48000000, "browser_download_url": "https://github.com/shinchiro/mpv-winbuild-cmake/releases/download/20261201/mpv-dev-x86_64-20261201.7z"},
                {"name": "evil.7z", "size": 100, "browser_download_url": "https://evil.example.com/evil.7z"}
            ]
        }"#;
        let (name, url, sz) = select_mpv_asset_url(sample).expect("selects baseline x64 asset");
        assert_eq!(name, "mpv-dev-x86_64-20261201.7z");
        assert!(url.contains("mpv-dev-x86_64-20261201.7z"));
        assert_eq!(sz, 48_000_000);
    }

    #[test]
    fn validates_pe_magic_header() {
        let stamp = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap()
            .as_nanos();
        let dir = std::env::temp_dir().join(format!("gx_pe_check_{stamp}"));
        fs::create_dir_all(&dir).unwrap();
        let bad_small = dir.join("small.dll");
        fs::write(&bad_small, b"MZshort").unwrap();
        assert!(!is_valid_pe_dll(&bad_small));

        let bad_magic = dir.join("html.dll");
        fs::write(&bad_magic, vec![b'<'; (MIN_VALID_DLL_BYTES + 16) as usize]).unwrap();
        assert!(!is_valid_pe_dll(&bad_magic));

        let good = dir.join("ok.dll");
        let mut bytes = vec![0u8; (MIN_VALID_DLL_BYTES + 16) as usize];
        bytes[0] = b'M';
        bytes[1] = b'Z';
        fs::write(&good, bytes).unwrap();
        assert!(is_valid_pe_dll(&good));

        let _ = fs::remove_dir_all(&dir);
    }
}
