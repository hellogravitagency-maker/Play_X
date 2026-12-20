//! Native Windows installer & uninstaller engine for GX Player.
//!
//! Handles per-user installation into `%LOCALAPPDATA%\Programs\GX Player` (or any custom
//! writable directory), Start Menu & Desktop `.lnk` shortcuts via COM `IShellLinkW`,
//! Explorer file associations & context menu via `win_assoc`, Windows Settings -> Installed Apps
//! (`HKCU\Software\Microsoft\Windows\CurrentVersion\Uninstall\GXPlayer`), `install_manifest.json`
//! tracking, and safe uninstall cleanup.

use serde::{Deserialize, Serialize};
use std::fs::{self, File};
use std::io::{Read, Write};
use std::path::{Component, Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::mpsc::Sender;
use std::sync::Arc;
use std::time::{SystemTime, UNIX_EPOCH};

pub const APP_NAME: &str = "GX Player";
pub const PUBLISHER: &str = "Gravit";
pub const APP_EXE_NAME: &str = "GX-Player.exe";
pub const LIBMPV_DLL_NAME: &str = "libmpv-2.dll";
pub const MANIFEST_FILE_NAME: &str = "install_manifest.json";
pub const UNINSTALL_REG_KEY: &str =
    r"Software\Microsoft\Windows\CurrentVersion\Uninstall\GXPlayer";
pub const START_MENU_FOLDER_NAME: &str = "GX Player";
pub const APP_VERSION: &str = env!("CARGO_PKG_VERSION");
pub const INFO_URL: &str = "https://github.com/hellogravitagency-maker/Play_X";

pub const TERMS_TEXT: &str = include_str!("../../TERMS_AND_CONDITIONS.md");
pub const LICENSE_TEXT: &str = include_str!("../../LICENSE");
pub const PRIVACY_TEXT: &str = include_str!("../../PRIVACY_POLICY.md");
pub const NOTICE_TEXT: &str = include_str!("../../NOTICE");

const DOC_FILES: &[(&str, &str)] = &[
    ("LICENSE.txt", LICENSE_TEXT),
    ("NOTICE.txt", NOTICE_TEXT),
    ("TERMS_AND_CONDITIONS.txt", TERMS_TEXT),
    ("PRIVACY_POLICY.txt", PRIVACY_TEXT),
];

const KNOWN_INSTALL_FILES: &[&str] = &[
    APP_EXE_NAME,
    LIBMPV_DLL_NAME,
    MANIFEST_FILE_NAME,
    "LICENSE.txt",
    "NOTICE.txt",
    "TERMS_AND_CONDITIONS.txt",
    "PRIVACY_POLICY.txt",
];

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum WizardMode {
    Install,
    Uninstall,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum InstallPreset {
    Recommended,
    Full,
    Minimal,
    Custom,
}

impl InstallPreset {
    pub const ALL: [InstallPreset; 4] = [
        InstallPreset::Recommended,
        InstallPreset::Full,
        InstallPreset::Minimal,
        InstallPreset::Custom,
    ];

    pub fn label(self) -> &'static str {
        match self {
            InstallPreset::Recommended => "Recommended",
            InstallPreset::Full => "Full",
            InstallPreset::Minimal => "Minimal",
            InstallPreset::Custom => "Custom",
        }
    }
}

#[derive(Clone, Debug)]
pub struct InstallOptions {
    pub install_dir: PathBuf,
    pub preset: InstallPreset,
    pub start_menu_shortcut: bool,
    pub desktop_shortcut: bool,
    pub file_associations: bool,
    pub context_menu: bool,
    pub reset_preferences: bool,
    pub launch_on_finish: bool,
    pub open_default_apps_on_finish: bool,
}

impl Default for InstallOptions {
    fn default() -> Self {
        Self {
            install_dir: default_install_dir(),
            preset: InstallPreset::Full,
            start_menu_shortcut: true,
            desktop_shortcut: true,
            file_associations: true,
            context_menu: true,
            reset_preferences: false,
            launch_on_finish: true,
            open_default_apps_on_finish: false,
        }
    }
}

impl InstallOptions {
    pub fn apply_preset(&mut self, preset: InstallPreset) {
        self.preset = preset;
        match preset {
            InstallPreset::Recommended => {
                self.start_menu_shortcut = true;
                self.desktop_shortcut = false;
                self.file_associations = true;
                self.context_menu = true;
                self.reset_preferences = false;
            }
            InstallPreset::Full => {
                self.start_menu_shortcut = true;
                self.desktop_shortcut = true;
                self.file_associations = true;
                self.context_menu = true;
                self.reset_preferences = false;
            }
            InstallPreset::Minimal => {
                self.start_menu_shortcut = true;
                self.desktop_shortcut = false;
                self.file_associations = false;
                self.context_menu = false;
                self.reset_preferences = false;
            }
            InstallPreset::Custom => {}
        }
    }

    pub fn sync_preset(&mut self) {
        if self.start_menu_shortcut
            && self.desktop_shortcut
            && self.file_associations
            && self.context_menu
            && !self.reset_preferences
        {
            self.preset = InstallPreset::Full;
        } else if self.start_menu_shortcut
            && !self.desktop_shortcut
            && self.file_associations
            && self.context_menu
            && !self.reset_preferences
        {
            self.preset = InstallPreset::Recommended;
        } else if self.start_menu_shortcut
            && !self.desktop_shortcut
            && !self.file_associations
            && !self.context_menu
            && !self.reset_preferences
        {
            self.preset = InstallPreset::Minimal;
        } else {
            self.preset = InstallPreset::Custom;
        }
    }

    pub fn selected_component_count(&self) -> usize {
        1 + usize::from(self.start_menu_shortcut)
            + usize::from(self.desktop_shortcut)
            + usize::from(self.file_associations)
            + usize::from(self.context_menu)
    }
}

#[derive(Clone, Debug, Default, Serialize, Deserialize, PartialEq, Eq)]
pub struct InstallManifest {
    pub version: String,
    pub installed_at: String,
    pub install_dir: String,
    pub exe_path: String,
    pub files: Vec<String>,
    pub shortcuts: Vec<String>,
    pub file_associations: bool,
    pub context_menu: bool,
}

#[derive(Clone, Debug)]
pub struct InstallSummary {
    pub install_dir: PathBuf,
    pub exe_path: PathBuf,
    pub version: String,
    pub bytes_installed: u64,
    pub shortcuts_created: usize,
    pub file_associations_registered: bool,
    pub context_menu_registered: bool,
    pub in_place_repair: bool,
}

#[derive(Clone, Debug)]
pub enum InstallEvent {
    Progress {
        fraction: f32,
        step_label: String,
        detail: String,
    },
    Log(String),
    Done(Result<InstallSummary, String>),
}

#[derive(Clone, Debug)]
pub enum UninstallEvent {
    Progress { fraction: f32, step_label: String },
    Log(String),
    Done(Result<UninstallOutcome, String>),
}

#[derive(Clone, Debug)]
pub struct UninstallOutcome {
    pub scheduled_self_cleanup: bool,
    pub removed_files: usize,
    pub removed_shortcuts: usize,
    pub removed_preferences: bool,
}

/// Resolves the default per-user install folder (`%LOCALAPPDATA%\Programs\GX Player`).
pub fn default_install_dir() -> PathBuf {
    if let Some(local) = std::env::var_os("LOCALAPPDATA") {
        return PathBuf::from(local).join("Programs").join(APP_NAME);
    }
    if let Some(home) = std::env::var_os("USERPROFILE").or_else(|| std::env::var_os("HOME")) {
        #[cfg(windows)]
        {
            return PathBuf::from(home)
                .join("AppData")
                .join("Local")
                .join("Programs")
                .join(APP_NAME);
        }
        #[cfg(not(windows))]
        {
            return PathBuf::from(home).join(".local").join("share").join(APP_NAME);
        }
    }
    std::env::temp_dir().join(APP_NAME)
}

/// Resolves the user's preferences folder (`%APPDATA%\PlayX`).
pub fn preferences_dir() -> PathBuf {
    std::env::var_os("APPDATA")
        .map(PathBuf::from)
        .or_else(|| std::env::var_os("HOME").map(|h| PathBuf::from(h).join(".config")))
        .unwrap_or_else(std::env::temp_dir)
        .join("PlayX")
}

/// Finds `libmpv-2.dll` alongside `source_exe`, or in any known local GX Player location.
pub fn locate_source_dll(source_exe: &Path) -> Option<PathBuf> {
    if let Some(dir) = source_exe.parent() {
        let candidate = dir.join(LIBMPV_DLL_NAME);
        if candidate.is_file() {
            return Some(candidate);
        }
    }
    if cfg!(test) {
        None
    } else {
        crate::mpv_loader::locate_libmpv()
    }
}

/// Estimates bytes needed to install GX Player + bundled notices + metadata.
pub fn estimate_required_bytes(source_exe: &Path, source_dll: Option<&Path>) -> u64 {
    let exe_len = fs::metadata(source_exe).map(|m| m.len()).unwrap_or(0);
    let dll_len = source_dll
        .and_then(|p| fs::metadata(p).ok())
        .map(|m| m.len())
        .unwrap_or(125 * 1024 * 1024);
    let docs_len: u64 = DOC_FILES.iter().map(|(_, body)| body.len() as u64).sum();
    // Small cushion for manifest and shell shortcuts.
    exe_len
        .saturating_add(dll_len)
        .saturating_add(docs_len)
        .saturating_add(512 * 1024)
}

pub fn format_bytes(bytes: u64) -> String {
    const KIB: f64 = 1024.0;
    const MIB: f64 = KIB * 1024.0;
    const GIB: f64 = MIB * 1024.0;
    let b = bytes as f64;
    if b >= GIB {
        format!("{:.1} GB", b / GIB)
    } else if b >= MIB {
        format!("{:.1} MB", b / MIB)
    } else if b >= KIB {
        format!("{:.0} KB", b / KIB)
    } else {
        format!("{bytes} B")
    }
}

/// Reads an existing `install_manifest.json` from `dir`, if valid.
pub fn read_manifest(dir: &Path) -> Option<InstallManifest> {
    let raw = fs::read_to_string(dir.join(MANIFEST_FILE_NAME)).ok()?;
    serde_json::from_str(&raw).ok()
}

/// Returns the registered installation manifest (checking current exe dir first, then Uninstall key).
pub fn current_install_manifest() -> Option<InstallManifest> {
    if let Ok(exe) = std::env::current_exe() {
        if let Some(dir) = exe.parent() {
            if let Some(m) = read_manifest(dir) {
                return Some(m);
            }
        }
    }
    if let Some(loc) = win_shell::query_uninstall_location() {
        let dir = PathBuf::from(loc);
        if let Some(m) = read_manifest(&dir) {
            return Some(m);
        }
    }
    None
}

/// Checks if the running executable is located inside its own installed directory.
pub fn is_running_from_installed_dir(current_exe: &Path) -> bool {
    let Some(exe_dir) = current_exe.parent() else {
        return false;
    };
    if exe_dir.join(MANIFEST_FILE_NAME).is_file() {
        return true;
    }
    if let Some(loc) = win_shell::query_uninstall_location() {
        return paths_equal_lossy(exe_dir, Path::new(&loc));
    }
    false
}

/// Detects an existing installation in `dir` via manifest or presence of `GX-Player.exe`.
pub fn detect_existing_version(dir: &Path) -> Option<String> {
    if let Some(m) = read_manifest(dir) {
        if !m.version.trim().is_empty() {
            return Some(m.version);
        }
    }
    dir.join(APP_EXE_NAME)
        .is_file()
        .then(|| "existing".to_string())
}

pub fn paths_equal_lossy(a: &Path, b: &Path) -> bool {
    let norm = |p: &Path| -> String {
        let resolved = fs::canonicalize(p).unwrap_or_else(|_| p.to_path_buf());
        let s = resolved.to_string_lossy().replace('/', "\\");
        let stripped = s.strip_prefix(r"\\?\").unwrap_or(&s);
        stripped.trim_end_matches('\\').to_ascii_lowercase()
    };
    norm(a) == norm(b)
}

/// Validates that `dir` is a safe, absolute, non-root, non-system installation path.
pub fn validate_install_dir(dir: &Path) -> Result<(), String> {
    let raw = dir.to_string_lossy().trim().to_string();
    if raw.is_empty() {
        return Err("Please choose an installation folder.".into());
    }
    if !dir.is_absolute() {
        return Err("Installation folder must be a full absolute path.".into());
    }
    // Reject bare drive roots like `C:\` or `\\server\share`.
    let non_root_parts = dir
        .components()
        .filter(|c| matches!(c, Component::Normal(_)))
        .count();
    if non_root_parts == 0 {
        return Err("Cannot install directly into a drive root. Choose a subfolder such as GX Player.".into());
    }
    // Reject obvious system root directories.
    let lowered = raw.replace('/', "\\").trim_end_matches('\\').to_ascii_lowercase();
    let forbidden = [
        r"c:\windows",
        r"c:\windows\system32",
        r"c:\users",
        r"c:\program files",
        r"c:\program files (x86)",
        r"c:\programdata",
    ];
    if forbidden.iter().any(|f| lowered == *f) {
        return Err("Please choose a dedicated subfolder (for example, ...\\GX Player).".into());
    }
    // Reject invalid Windows filename characters in normal segments.
    for comp in dir.components() {
        if let Component::Normal(seg) = comp {
            let s = seg.to_string_lossy();
            if s.chars()
                .any(|c| matches!(c, '<' | '>' | '"' | '|' | '?' | '*'))
            {
                return Err("Installation path contains invalid characters.".into());
            }
        }
    }
    Ok(())
}

/// Computes YYYYMMDD from Unix epoch seconds using Howard Hinnant's civil-from-days formula.
pub fn format_yyyymmdd_utc(unix_secs: i64) -> String {
    let z = unix_secs.div_euclid(86_400) + 719_468;
    let era = if z >= 0 { z } else { z - 146_096 } / 146_097;
    let doe = (z - era * 146_097) as u64;
    let yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365;
    let y = (yoe as i64) + era * 400;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let d = doy - (153 * mp + 2) / 5 + 1;
    let m = if mp < 10 { mp + 3 } else { mp - 9 };
    let year = y + i64::from(m <= 2);
    format!("{year:04}{m:02}{d:02}")
}

fn current_yyyymmdd() -> String {
    let secs = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_secs() as i64)
        .unwrap_or(0);
    format_yyyymmdd_utc(secs)
}

pub fn available_disk_bytes(dir: &Path) -> Option<u64> {
    let mut probe = dir;
    while !probe.exists() {
        probe = probe.parent()?;
    }
    win_shell::disk_free_bytes(probe)
}

fn copy_file_with_progress(
    src: &Path,
    dst: &Path,
    label: &str,
    file_bytes: u64,
    base_bytes: u64,
    total_bytes: u64,
    cancel: &AtomicBool,
    tx: &Sender<InstallEvent>,
) -> Result<u64, String> {
    let tmp = PathBuf::from(format!("{}.gxsetup_tmp", dst.display()));
    let mut reader = File::open(src)
        .map_err(|e| format!("Failed to open {}: {e}", src.display()))?;
    let mut writer = File::create(&tmp).map_err(|e| {
        if e.kind() == std::io::ErrorKind::PermissionDenied {
            format!(
                "Permission denied writing to {}. Choose a writable folder or run with appropriate permissions.",
                dst.parent().unwrap_or(dst).display()
            )
        } else {
            format!("Failed to create temporary file {}: {e}", tmp.display())
        }
    })?;

    let mut buf = vec![0u8; 1024 * 1024];
    let mut copied = 0u64;
    let denom = total_bytes.max(1) as f32;
    let file_total_label = format_bytes(file_bytes.max(1));
    loop {
        if cancel.load(Ordering::Relaxed) {
            drop(writer);
            let _ = fs::remove_file(&tmp);
            return Err("Installation cancelled by user.".into());
        }
        let n = reader
            .read(&mut buf)
            .map_err(|e| format!("Read error from {}: {e}", src.display()))?;
        if n == 0 {
            break;
        }
        if let Err(e) = writer.write_all(&buf[..n]) {
            drop(writer);
            let _ = fs::remove_file(&tmp);
            return Err(format!("Write error to {}: {e}", dst.display()));
        }
        copied += n as u64;
        let ratio = ((base_bytes + copied) as f32 / denom).clamp(0.0, 1.0);
        let frac = 0.08 + ratio * 0.66;
        let _ = tx.send(InstallEvent::Progress {
            fraction: frac,
            step_label: format!("Copying {label}…"),
            detail: format!("{} / {}", format_bytes(copied), file_total_label),
        });
    }
    writer
        .flush()
        .map_err(|e| format!("Flush failed for {}: {e}", tmp.display()))?;
    drop(writer);

    if let Err(e) = replace_file_safely(&tmp, dst) {
        let _ = fs::remove_file(&tmp);
        return Err(e);
    }
    Ok(copied)
}

fn replace_file_safely(tmp: &Path, dst: &Path) -> Result<(), String> {
    if !dst.exists() {
        return fs::rename(tmp, dst)
            .map_err(|e| format!("Failed to move {} into place: {e}", dst.display()));
    }
    // Check write/replaceability first and swap cleanly via backup rename on Windows.
    let backup = PathBuf::from(format!("{}.gxsetup_bak", dst.display()));
    let _ = fs::remove_file(&backup);
    if let Err(e) = fs::rename(dst, &backup) {
        // Fallback: try direct overwrite via copy on non-locked cases.
        return Err(format!(
            "Could not replace {}. Close any running GX Player window and try again. ({e})",
            dst.display()
        ));
    }
    match fs::rename(tmp, dst) {
        Ok(()) => {
            let _ = fs::remove_file(&backup);
            Ok(())
        }
        Err(e) => {
            let _ = fs::rename(&backup, dst);
            Err(format!("Failed to finalize {}: {e}", dst.display()))
        }
    }
}

/// Runs the full installation workflow on a background worker thread.
pub fn run_install_job(
    options: InstallOptions,
    source_exe: PathBuf,
    cancel: Arc<AtomicBool>,
    tx: Sender<InstallEvent>,
) {
    let result = execute_install(&options, &source_exe, &cancel, &tx);
    let _ = tx.send(InstallEvent::Done(result));
}

fn execute_install(
    opts: &InstallOptions,
    source_exe: &Path,
    cancel: &AtomicBool,
    tx: &Sender<InstallEvent>,
) -> Result<InstallSummary, String> {
    let log = |msg: String| {
        let _ = tx.send(InstallEvent::Log(msg));
    };
    let prog = |fraction: f32, step: &str, detail: &str| {
        let _ = tx.send(InstallEvent::Progress {
            fraction,
            step_label: step.to_string(),
            detail: detail.to_string(),
        });
    };

    prog(0.02, "Validating destination…", &opts.install_dir.display().to_string());
    validate_install_dir(&opts.install_dir)?;
    if !source_exe.is_file() {
        return Err(format!(
            "Source executable not found: {}",
            source_exe.display()
        ));
    }

    let source_dll = locate_source_dll(source_exe);
    let exe_size = fs::metadata(source_exe).map(|m| m.len()).unwrap_or(0);
    let dll_size = source_dll
        .as_ref()
        .and_then(|p| fs::metadata(p).ok())
        .map(|m| m.len())
        .unwrap_or(0);
    let required = estimate_required_bytes(source_exe, source_dll.as_deref());

    if let Some(free) = available_disk_bytes(&opts.install_dir) {
        if free < required {
            return Err(format!(
                "Not enough disk space in {}. Required: {}, Available: {}.",
                opts.install_dir.display(),
                format_bytes(required),
                format_bytes(free)
            ));
        }
        log(format!(
            "Disk space check passed ({} available, {} required).",
            format_bytes(free),
            format_bytes(required)
        ));
    }

    if cancel.load(Ordering::Relaxed) {
        return Err("Installation cancelled by user.".into());
    }

    prog(0.05, "Preparing installation folder…", &opts.install_dir.display().to_string());
    fs::create_dir_all(&opts.install_dir).map_err(|e| {
        if e.kind() == std::io::ErrorKind::PermissionDenied {
            format!(
                "Permission denied creating {}. Try a per-user folder such as {}.",
                opts.install_dir.display(),
                default_install_dir().display()
            )
        } else {
            format!(
                "Failed to create installation folder {}: {e}",
                opts.install_dir.display()
            )
        }
    })?;
    log(format!("Output folder: {}", opts.install_dir.display()));

    let target_exe = opts.install_dir.join(APP_EXE_NAME);
    let in_place_repair = paths_equal_lossy(source_exe, &target_exe);
    let total_copy_bytes = exe_size + dll_size;
    let mut installed_files: Vec<String> = Vec::new();
    let mut bytes_installed = 0u64;

    if in_place_repair {
        log("Running from target folder — preserving active binaries (in-place repair).".into());
        installed_files.push(APP_EXE_NAME.to_string());
        bytes_installed += exe_size;
        if opts.install_dir.join(LIBMPV_DLL_NAME).is_file() {
            installed_files.push(LIBMPV_DLL_NAME.to_string());
            bytes_installed += fs::metadata(opts.install_dir.join(LIBMPV_DLL_NAME))
                .map(|m| m.len())
                .unwrap_or(0);
        }
        prog(0.72, "Verified core binaries…", APP_EXE_NAME);
    } else {
        log(format!("Copying {APP_EXE_NAME} ({})…", format_bytes(exe_size)));
        let copied_exe = copy_file_with_progress(
            source_exe,
            &target_exe,
            APP_EXE_NAME,
            exe_size,
            0,
            total_copy_bytes.max(1),
            cancel,
            tx,
        )?;
        bytes_installed += copied_exe;
        installed_files.push(APP_EXE_NAME.to_string());
        log(format!("Installed {APP_EXE_NAME}."));

        if let Some(ref src_dll) = source_dll {
            let target_dll = opts.install_dir.join(LIBMPV_DLL_NAME);
            let same_dll = target_dll.is_file()
                && fs::metadata(&target_dll).ok().map(|m| m.len()) == Some(dll_size);
            if same_dll && paths_equal_lossy(src_dll, &target_dll) {
                installed_files.push(LIBMPV_DLL_NAME.to_string());
                bytes_installed += dll_size;
            } else {
                log(format!(
                    "Copying {LIBMPV_DLL_NAME} ({})…",
                    format_bytes(dll_size)
                ));
                let copied_dll = copy_file_with_progress(
                    src_dll,
                    &target_dll,
                    LIBMPV_DLL_NAME,
                    dll_size,
                    copied_exe,
                    total_copy_bytes.max(1),
                    cancel,
                    tx,
                )?;
                bytes_installed += copied_dll;
                installed_files.push(LIBMPV_DLL_NAME.to_string());
                log(format!("Installed {LIBMPV_DLL_NAME}."));
            }
        } else if !cfg!(test) {
            log("libmpv-2.dll not found locally — downloading official Windows x64 media engine…".into());
            let mut last_bucket: i32 = -1;
            let mut dl_err: Option<String> = None;
            let downloaded = crate::mpv_loader::download_and_extract_libmpv(
                &opts.install_dir,
                cancel,
                |frac, step, detail| {
                    let mapped = 0.28 + frac.clamp(0.0, 1.0) * 0.44;
                    prog(mapped, step, detail);
                    let bucket = (frac * 10.0) as i32;
                    if bucket != last_bucket && bucket >= 0 {
                        last_bucket = bucket;
                        if !detail.is_empty() {
                            log(format!("{step} ({detail})"));
                        }
                    }
                },
            );
            match downloaded {
                Ok(dll_path) => {
                    let sz = fs::metadata(&dll_path).map(|m| m.len()).unwrap_or(0);
                    bytes_installed += sz;
                    installed_files.push(LIBMPV_DLL_NAME.to_string());
                    log(format!(
                        "Installed {LIBMPV_DLL_NAME} ({}).",
                        format_bytes(sz)
                    ));
                }
                Err(e) => {
                    dl_err = Some(e);
                }
            }
            if let Some(err) = dl_err {
                return Err(format!(
                    "Could not download {LIBMPV_DLL_NAME}: {err}"
                ));
            }
        } else {
            log("Note: libmpv-2.dll not found next to source executable; skipped DLL copy.".into());
        }
    }

    if cancel.load(Ordering::Relaxed) {
        return Err("Installation cancelled by user.".into());
    }

    // Bundled legal & third-party notices.
    prog(0.76, "Writing license and notices…", "LICENSE, NOTICE, Terms & Privacy");
    for (name, body) in DOC_FILES {
        let dest = opts.install_dir.join(name);
        fs::write(&dest, body).map_err(|e| format!("Failed to write {name}: {e}"))?;
        installed_files.push((*name).to_string());
        bytes_installed += body.len() as u64;
        log(format!("Wrote {name}."));
    }

    // Optional preferences reset (unchecked by default).
    if opts.reset_preferences {
        let settings_file = preferences_dir().join("settings.json");
        if settings_file.is_file() {
            match fs::remove_file(&settings_file) {
                Ok(()) => log("Reset previous preferences (settings.json).".into()),
                Err(e) => log(format!("Warning: could not reset settings.json: {e}")),
            }
        } else {
            log("No previous preferences file found to reset.".into());
        }
    }

    // Shortcuts (Start Menu + Desktop).
    let mut shortcuts: Vec<String> = Vec::new();
    prog(0.83, "Creating shortcuts…", "");
    if opts.start_menu_shortcut {
        if let Some(programs_dir) = win_shell::programs_menu_dir() {
            let folder = programs_dir.join(START_MENU_FOLDER_NAME);
            fs::create_dir_all(&folder)
                .map_err(|e| format!("Failed to create Start Menu folder: {e}"))?;
            let app_lnk = folder.join(format!("{APP_NAME}.lnk"));
            win_shell::create_shortcut(
                &app_lnk,
                &target_exe,
                "",
                &opts.install_dir,
                "GX Player — Desktop cinema video player",
                &target_exe,
                0,
            )?;
            shortcuts.push(app_lnk.to_string_lossy().into_owned());
            log(format!("Created Start Menu shortcut: {}", app_lnk.display()));

            let uninst_lnk = folder.join("Uninstall GX Player.lnk");
            win_shell::create_shortcut(
                &uninst_lnk,
                &target_exe,
                "--uninstall",
                &opts.install_dir,
                "Uninstall GX Player",
                &target_exe,
                0,
            )?;
            shortcuts.push(uninst_lnk.to_string_lossy().into_owned());
            log(format!(
                "Created Uninstall shortcut: {}",
                uninst_lnk.display()
            ));
        } else {
            log("Start Menu shortcuts skipped (platform path unavailable).".into());
        }
    }

    if opts.desktop_shortcut {
        if let Some(desktop_dir) = win_shell::desktop_dir() {
            let desk_lnk = desktop_dir.join(format!("{APP_NAME}.lnk"));
            win_shell::create_shortcut(
                &desk_lnk,
                &target_exe,
                "",
                &opts.install_dir,
                "GX Player — Desktop cinema video player",
                &target_exe,
                0,
            )?;
            shortcuts.push(desk_lnk.to_string_lossy().into_owned());
            log(format!("Created Desktop shortcut: {}", desk_lnk.display()));
        } else {
            log("Desktop shortcut skipped (platform path unavailable).".into());
        }
    }

    // Explorer file associations & context menu.
    prog(
        0.90,
        "Configuring Windows integration…",
        "Explorer icons, Open With & context menu",
    );
    if opts.file_associations || opts.context_menu {
        crate::win_assoc::register_for_exe(
            &target_exe,
            opts.file_associations,
            opts.file_associations,
            opts.context_menu,
        )?;
        log(format!(
            "Registered Windows integration (file associations: {}, context menu: {}).",
            opts.file_associations, opts.context_menu
        ));
    } else {
        log("Skipped file associations and context menu per user selection.".into());
    }

    // Add/Remove Programs (Windows Settings -> Installed Apps).
    prog(0.95, "Registering uninstaller…", "Windows Installed Apps");
    let estimated_kb = (bytes_installed / 1024).max(1) as u32;
    let install_date = current_yyyymmdd();
    if !cfg!(test) {
        win_shell::write_uninstall_entry(
            &opts.install_dir,
            &target_exe,
            estimated_kb,
            &install_date,
        )?;
        log("Registered GX Player in Windows Installed Apps.".into());
    }

    // Persist manifest for clean uninstall / repair detection.
    installed_files.push(MANIFEST_FILE_NAME.to_string());
    let manifest = InstallManifest {
        version: APP_VERSION.to_string(),
        installed_at: install_date,
        install_dir: opts.install_dir.to_string_lossy().into_owned(),
        exe_path: target_exe.to_string_lossy().into_owned(),
        files: installed_files,
        shortcuts: shortcuts.clone(),
        file_associations: opts.file_associations,
        context_menu: opts.context_menu,
    };
    let manifest_json = serde_json::to_string_pretty(&manifest)
        .map_err(|e| format!("Failed to serialize install manifest: {e}"))?;
    fs::write(opts.install_dir.join(MANIFEST_FILE_NAME), manifest_json)
        .map_err(|e| format!("Failed to write {MANIFEST_FILE_NAME}: {e}"))?;
    log(format!("Saved {MANIFEST_FILE_NAME}."));

    prog(1.0, "Installation complete", &opts.install_dir.display().to_string());
    Ok(InstallSummary {
        install_dir: opts.install_dir.clone(),
        exe_path: target_exe,
        version: APP_VERSION.to_string(),
        bytes_installed,
        shortcuts_created: shortcuts.len(),
        file_associations_registered: opts.file_associations,
        context_menu_registered: opts.context_menu,
        in_place_repair,
    })
}

/// Builds the detached Windows cmd script that waits for the uninstaller process to exit,
/// removes locked binaries (`GX-Player.exe`, `libmpv-2.dll`), optionally deletes `%APPDATA%\PlayX`,
/// and removes `install_dir` ONLY if it is empty.
pub fn build_uninstall_cleanup_script(
    install_dir: &Path,
    pid: u32,
    remaining_files: &[PathBuf],
    prefs_dir_to_delete: Option<&Path>,
    log_path: &Path,
) -> String {
    let mut s = format!(
        "@echo off\r\n\
         setlocal DisableDelayedExpansion\r\n\
         set \"DIR={dir}\"\r\n\
         set \"LOG={log}\"\r\n\
         >>\"%LOG%\" echo [%DATE% %TIME%] Starting uninstall cleanup for PID {pid}\r\n\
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
         )\r\n",
        dir = install_dir.display(),
        log = log_path.display(),
    );

    for (idx, file) in remaining_files.iter().enumerate() {
        s.push_str(&format!(
            "set \"F{idx}={path}\"\r\n\
             set /a T{idx}=0\r\n\
             :del_loop_{idx}\r\n\
             if exist \"%F{idx}%\" (\r\n\
               del /F /Q \"%F{idx}%\" >NUL 2>>\"%LOG%\"\r\n\
               if exist \"%F{idx}%\" (\r\n\
                 set /a T{idx}+=1\r\n\
                 if %T{idx}% LSS 20 (\r\n\
                   ping -n 2 127.0.0.1 >NUL\r\n\
                   goto del_loop_{idx}\r\n\
                 )\r\n\
               )\r\n\
             )\r\n",
            path = file.display(),
        ));
    }

    if let Some(prefs) = prefs_dir_to_delete {
        s.push_str(&format!(
            "if exist \"{prefs}\" rmdir /S /Q \"{prefs}\" >NUL 2>>\"%LOG%\"\r\n",
            prefs = prefs.display()
        ));
    }

    // Non-recursive rmdir: only removes the folder if no user files remain inside.
    s.push_str(
        "if exist \"%DIR%\" rmdir \"%DIR%\" >NUL 2>&1\r\n\
         >>\"%LOG%\" echo [%DATE% %TIME%] Cleanup finished\r\n\
         del /Q \"%~f0\" >NUL 2>&1\r\n\
         exit /b 0\r\n",
    );
    s
}

/// Runs the uninstallation workflow on a background worker thread.
pub fn run_uninstall_job(
    install_dir: PathBuf,
    delete_preferences: bool,
    tx: Sender<UninstallEvent>,
) {
    let result = execute_uninstall(&install_dir, delete_preferences, &tx);
    let _ = tx.send(UninstallEvent::Done(result));
}

fn execute_uninstall(
    install_dir: &Path,
    delete_preferences: bool,
    tx: &Sender<UninstallEvent>,
) -> Result<UninstallOutcome, String> {
    let log = |msg: String| {
        let _ = tx.send(UninstallEvent::Log(msg));
    };
    let prog = |fraction: f32, step: &str| {
        let _ = tx.send(UninstallEvent::Progress {
            fraction,
            step_label: step.to_string(),
        });
    };

    validate_install_dir(install_dir)?;
    let manifest = read_manifest(install_dir);

    prog(0.15, "Removing file associations…");
    let exe_path = install_dir.join(APP_EXE_NAME);
    let registered_here = manifest
        .as_ref()
        .is_some_and(|m| m.file_associations || m.context_menu)
        || crate::win_assoc::is_registered_for_exe(&exe_path);
    if !cfg!(test) && registered_here {
        match crate::win_assoc::remove_video_icons() {
            Ok(_) => log("Removed GX Player Explorer icons and Open With registrations.".into()),
            Err(e) => log(format!("Warning: failed to remove file associations: {e}")),
        }
    }

    prog(0.35, "Removing shortcuts…");
    let mut removed_shortcuts = 0usize;
    let mut shortcut_paths: Vec<PathBuf> = manifest
        .as_ref()
        .map(|m| m.shortcuts.iter().map(PathBuf::from).collect())
        .unwrap_or_default();
    if shortcut_paths.is_empty() {
        if let Some(programs) = win_shell::programs_menu_dir() {
            shortcut_paths.push(
                programs
                    .join(START_MENU_FOLDER_NAME)
                    .join(format!("{APP_NAME}.lnk")),
            );
            shortcut_paths.push(
                programs
                    .join(START_MENU_FOLDER_NAME)
                    .join("Uninstall GX Player.lnk"),
            );
        }
        if let Some(desk) = win_shell::desktop_dir() {
            shortcut_paths.push(desk.join(format!("{APP_NAME}.lnk")));
        }
    }
    for lnk in shortcut_paths {
        if lnk.is_file() {
            if fs::remove_file(&lnk).is_ok() {
                removed_shortcuts += 1;
                log(format!("Removed shortcut: {}", lnk.display()));
            }
            if let Some(parent) = lnk.parent() {
                if parent
                    .file_name()
                    .is_some_and(|n| n.eq_ignore_ascii_case(START_MENU_FOLDER_NAME))
                {
                    let _ = fs::remove_dir(parent);
                }
            }
        }
    }

    prog(0.55, "Removing Windows Installed Apps entry…");
    if !cfg!(test) {
        win_shell::delete_uninstall_entry();
        log("Removed Windows Uninstall registry entry.".into());
    }

    prog(0.75, "Removing installed files…");
    let candidates: Vec<String> = manifest
        .as_ref()
        .map(|m| m.files.clone())
        .unwrap_or_else(|| KNOWN_INSTALL_FILES.iter().map(|s| (*s).to_string()).collect());
    let mut removed_files = 0usize;
    let mut deferred_files: Vec<PathBuf> = Vec::new();
    for rel in candidates {
        // Guard against any tampered manifest attempting path traversal outside install_dir.
        if rel.contains("..") || rel.contains('\\') || rel.contains('/') {
            continue;
        }
        let path = install_dir.join(&rel);
        if !path.is_file() {
            continue;
        }
        match fs::remove_file(&path) {
            Ok(()) => {
                removed_files += 1;
                log(format!("Removed {rel}."));
            }
            Err(_) => {
                deferred_files.push(path);
                log(format!("Scheduled removal on exit: {rel}."));
            }
        }
    }

    let mut removed_preferences = false;
    let prefs_dir = preferences_dir();
    let mut deferred_prefs: Option<PathBuf> = None;
    if delete_preferences && prefs_dir.is_dir() {
        prog(0.88, "Removing preferences & local cache…");
        match fs::remove_dir_all(&prefs_dir) {
            Ok(()) => {
                removed_preferences = true;
                log(format!("Removed preferences folder: {}", prefs_dir.display()));
            }
            Err(_) => {
                deferred_prefs = Some(prefs_dir.clone());
                log(format!(
                    "Scheduled preferences cleanup on exit: {}",
                    prefs_dir.display()
                ));
            }
        }
    }

    let scheduled_self_cleanup = if !deferred_files.is_empty() || deferred_prefs.is_some() {
        prog(0.95, "Scheduling final cleanup…");
        #[cfg(windows)]
        {
            match win_shell::spawn_uninstall_cleanup(
                install_dir,
                &deferred_files,
                deferred_prefs.as_deref(),
            ) {
                Ok(()) => {
                    log("Scheduled automatic removal of remaining locked files after exit.".into());
                    true
                }
                Err(e) => {
                    log(format!("Warning: could not schedule deferred cleanup: {e}"));
                    false
                }
            }
        }
        #[cfg(not(windows))]
        {
            false
        }
    } else {
        let _ = fs::remove_dir(install_dir);
        false
    };

    prog(1.0, "Uninstall complete");
    Ok(UninstallOutcome {
        scheduled_self_cleanup,
        removed_files,
        removed_shortcuts,
        removed_preferences,
    })
}

pub fn launch_exe(exe_path: &Path, args: &[&str]) -> Result<(), String> {
    let mut cmd = std::process::Command::new(exe_path);
    cmd.args(args);
    if let Some(dir) = exe_path.parent() {
        cmd.current_dir(dir);
    }
    cmd.spawn()
        .map_err(|e| format!("Failed to launch {}: {e}", exe_path.display()))?;
    Ok(())
}

pub fn open_folder(dir: &Path) {
    #[cfg(windows)]
    {
        let _ = std::process::Command::new("explorer").arg(dir).spawn();
    }
    #[cfg(not(windows))]
    {
        let _ = std::process::Command::new("xdg-open").arg(dir).spawn();
    }
}

/// Checks if the executable filename itself asks for setup or uninstall mode.
pub fn mode_from_exe_name(exe_path: &Path) -> Option<WizardMode> {
    let stem = exe_path.file_stem()?.to_string_lossy().to_ascii_lowercase();
    if stem.contains("uninstall") {
        Some(WizardMode::Uninstall)
    } else if stem.contains("setup") || stem.contains("install") {
        Some(WizardMode::Install)
    } else {
        None
    }
}

#[cfg(windows)]
mod win_shell {
    use super::*;
    use std::ffi::c_void;
    use std::os::windows::ffi::OsStrExt;
    use std::os::windows::process::CommandExt;
    use std::ptr::{null, null_mut};
    use windows::core::{Interface, PCWSTR};
    use windows::Win32::System::Com::{
        CoCreateInstance, CoInitializeEx, CoTaskMemFree, IPersistFile, CLSCTX_INPROC_SERVER,
        COINIT_APARTMENTTHREADED,
    };
    use windows::Win32::UI::Shell::{
        FOLDERID_Desktop, FOLDERID_Programs, IShellLinkW, SHGetKnownFolderPath, ShellLink,
        KF_FLAG_CREATE,
    };

    #[allow(clippy::upper_case_acronyms)]
    type HKEY = *mut c_void;
    #[allow(clippy::upper_case_acronyms)]
    type LSTATUS = i32;

    const HKEY_CURRENT_USER: HKEY = 0x8000_0001usize as HKEY;
    const KEY_READ: u32 = 0x20019;
    const KEY_WRITE: u32 = 0x20006;
    const REG_OPTION_NON_VOLATILE: u32 = 0;
    const REG_SZ: u32 = 1;
    const REG_DWORD: u32 = 4;
    const ERROR_SUCCESS: LSTATUS = 0;
    const CREATE_NO_WINDOW: u32 = 0x0800_0000;

    #[link(name = "advapi32")]
    unsafe extern "system" {
        fn RegCreateKeyExW(
            hKey: HKEY,
            lpSubKey: *const u16,
            Reserved: u32,
            lpClass: *const u16,
            dwOptions: u32,
            samDesired: u32,
            lpSecurityAttributes: *const c_void,
            phkResult: *mut HKEY,
            lpdwDisposition: *mut u32,
        ) -> LSTATUS;
        fn RegOpenKeyExW(
            hKey: HKEY,
            lpSubKey: *const u16,
            ulOptions: u32,
            samDesired: u32,
            phkResult: *mut HKEY,
        ) -> LSTATUS;
        fn RegSetValueExW(
            hKey: HKEY,
            lpValueName: *const u16,
            Reserved: u32,
            dwType: u32,
            lpData: *const u8,
            cbData: u32,
        ) -> LSTATUS;
        fn RegQueryValueExW(
            hKey: HKEY,
            lpValueName: *const u16,
            lpReserved: *const u32,
            lpType: *mut u32,
            lpData: *mut u8,
            lpcbData: *mut u32,
        ) -> LSTATUS;
        fn RegDeleteTreeW(hKey: HKEY, lpSubKey: *const u16) -> LSTATUS;
        fn RegCloseKey(hKey: HKEY) -> LSTATUS;
    }

    #[link(name = "kernel32")]
    unsafe extern "system" {
        fn GetDiskFreeSpaceExW(
            lpDirectoryName: *const u16,
            lpFreeBytesAvailableToCaller: *mut u64,
            lpTotalNumberOfBytes: *mut u64,
            lpTotalNumberOfFreeBytes: *mut u64,
        ) -> i32;
    }

    fn to_wide(s: &str) -> Vec<u16> {
        std::ffi::OsStr::new(s)
            .encode_wide()
            .chain(Some(0))
            .collect()
    }

    fn path_to_wide(p: &Path) -> Vec<u16> {
        p.as_os_str()
            .encode_wide()
            .chain(Some(0))
            .collect()
    }

    pub fn disk_free_bytes(path: &Path) -> Option<u64> {
        let wide = path_to_wide(path);
        let mut free_avail = 0u64;
        let ok = unsafe {
            GetDiskFreeSpaceExW(wide.as_ptr(), &mut free_avail, null_mut(), null_mut())
        };
        (ok != 0).then_some(free_avail)
    }

    fn known_folder(id: &windows::core::GUID) -> Option<PathBuf> {
        unsafe {
            let pwstr = SHGetKnownFolderPath(id, KF_FLAG_CREATE, None).ok()?;
            let s = pwstr.to_string().ok();
            CoTaskMemFree(Some(pwstr.as_ptr().cast()));
            s.map(PathBuf::from)
        }
    }

    pub fn programs_menu_dir() -> Option<PathBuf> {
        known_folder(&FOLDERID_Programs)
    }

    pub fn desktop_dir() -> Option<PathBuf> {
        known_folder(&FOLDERID_Desktop)
    }

    pub fn create_shortcut(
        lnk_path: &Path,
        target: &Path,
        args: &str,
        working_dir: &Path,
        description: &str,
        icon_path: &Path,
        icon_index: i32,
    ) -> Result<(), String> {
        unsafe {
            let _ = CoInitializeEx(None, COINIT_APARTMENTTHREADED);
            let link: IShellLinkW = CoCreateInstance(&ShellLink, None, CLSCTX_INPROC_SERVER)
                .map_err(|e| format!("CoCreateInstance(ShellLink) failed: {e}"))?;

            let target_w = path_to_wide(target);
            let args_w = to_wide(args);
            let wd_w = path_to_wide(working_dir);
            let desc_w = to_wide(description);
            let icon_w = path_to_wide(icon_path);

            link.SetPath(PCWSTR(target_w.as_ptr()))
                .map_err(|e| format!("IShellLinkW::SetPath failed: {e}"))?;
            if !args.is_empty() {
                link.SetArguments(PCWSTR(args_w.as_ptr()))
                    .map_err(|e| format!("IShellLinkW::SetArguments failed: {e}"))?;
            }
            link.SetWorkingDirectory(PCWSTR(wd_w.as_ptr()))
                .map_err(|e| format!("IShellLinkW::SetWorkingDirectory failed: {e}"))?;
            link.SetDescription(PCWSTR(desc_w.as_ptr()))
                .map_err(|e| format!("IShellLinkW::SetDescription failed: {e}"))?;
            link.SetIconLocation(PCWSTR(icon_w.as_ptr()), icon_index)
                .map_err(|e| format!("IShellLinkW::SetIconLocation failed: {e}"))?;

            let persist: IPersistFile = link
                .cast()
                .map_err(|e| format!("QueryInterface(IPersistFile) failed: {e}"))?;
            let lnk_w = path_to_wide(lnk_path);
            persist
                .Save(PCWSTR(lnk_w.as_ptr()), true)
                .map_err(|e| format!("IPersistFile::Save({}) failed: {e}", lnk_path.display()))?;
        }
        Ok(())
    }

    fn reg_set_sz(hk: HKEY, name: &str, value: &str) -> Result<(), String> {
        let name_w = to_wide(name);
        let val_w = to_wide(value);
        let bytes_len = (val_w.len() * 2) as u32;
        let rc = unsafe {
            RegSetValueExW(
                hk,
                name_w.as_ptr(),
                0,
                REG_SZ,
                val_w.as_ptr() as *const u8,
                bytes_len,
            )
        };
        if rc != ERROR_SUCCESS {
            return Err(format!("RegSetValueExW({name}) failed with {rc}"));
        }
        Ok(())
    }

    fn reg_set_dword(hk: HKEY, name: &str, value: u32) -> Result<(), String> {
        let name_w = to_wide(name);
        let rc = unsafe {
            RegSetValueExW(
                hk,
                name_w.as_ptr(),
                0,
                REG_DWORD,
                (&value as *const u32).cast::<u8>(),
                std::mem::size_of::<u32>() as u32,
            )
        };
        if rc != ERROR_SUCCESS {
            return Err(format!("RegSetValueExW({name}) failed with {rc}"));
        }
        Ok(())
    }

    pub fn write_uninstall_entry(
        install_dir: &Path,
        exe_path: &Path,
        estimated_kb: u32,
        install_date: &str,
    ) -> Result<(), String> {
        let sub_w = to_wide(UNINSTALL_REG_KEY);
        let mut hk: HKEY = null_mut();
        let rc = unsafe {
            RegCreateKeyExW(
                HKEY_CURRENT_USER,
                sub_w.as_ptr(),
                0,
                null(),
                REG_OPTION_NON_VOLATILE,
                KEY_WRITE,
                null(),
                &mut hk,
                null_mut(),
            )
        };
        if rc != ERROR_SUCCESS {
            return Err(format!("RegCreateKeyExW(Uninstall) failed with {rc}"));
        }
        let uninstall_cmd = format!("\"{}\" --uninstall", exe_path.display());
        let display_icon = format!("\"{}\",0", exe_path.display());
        let res = (|| {
            reg_set_sz(hk, "DisplayName", APP_NAME)?;
            reg_set_sz(hk, "DisplayVersion", APP_VERSION)?;
            reg_set_sz(hk, "Publisher", PUBLISHER)?;
            reg_set_sz(hk, "DisplayIcon", &display_icon)?;
            reg_set_sz(hk, "InstallLocation", &install_dir.to_string_lossy())?;
            reg_set_sz(hk, "UninstallString", &uninstall_cmd)?;
            reg_set_sz(hk, "QuietUninstallString", &uninstall_cmd)?;
            reg_set_sz(hk, "InstallDate", install_date)?;
            reg_set_sz(hk, "URLInfoAbout", INFO_URL)?;
            reg_set_sz(hk, "HelpLink", INFO_URL)?;
            reg_set_sz(
                hk,
                "Comments",
                "GX Player — Desktop cinema video player with hardware-accelerated playback.",
            )?;
            reg_set_dword(hk, "EstimatedSize", estimated_kb)?;
            reg_set_dword(hk, "NoModify", 1)?;
            reg_set_dword(hk, "NoRepair", 1)?;
            Ok(())
        })();
        unsafe {
            RegCloseKey(hk);
        }
        res
    }

    pub fn query_uninstall_location() -> Option<String> {
        let sub_w = to_wide(UNINSTALL_REG_KEY);
        let mut hk: HKEY = null_mut();
        if unsafe { RegOpenKeyExW(HKEY_CURRENT_USER, sub_w.as_ptr(), 0, KEY_READ, &mut hk) }
            != ERROR_SUCCESS
        {
            return None;
        }
        let name_w = to_wide("InstallLocation");
        let mut ty = 0u32;
        let mut byte_len = 0u32;
        let rc1 = unsafe {
            RegQueryValueExW(hk, name_w.as_ptr(), null(), &mut ty, null_mut(), &mut byte_len)
        };
        if rc1 != ERROR_SUCCESS || byte_len == 0 || (ty != REG_SZ && ty != 2) {
            unsafe { RegCloseKey(hk) };
            return None;
        }
        let mut buf = vec![0u16; (byte_len as usize).div_ceil(2)];
        let rc2 = unsafe {
            RegQueryValueExW(
                hk,
                name_w.as_ptr(),
                null(),
                &mut ty,
                buf.as_mut_ptr() as *mut u8,
                &mut byte_len,
            )
        };
        unsafe { RegCloseKey(hk) };
        if rc2 != ERROR_SUCCESS {
            return None;
        }
        let used = (byte_len as usize / 2).min(buf.len());
        let trimmed: Vec<u16> = buf[..used].iter().take_while(|&&c| c != 0).copied().collect();
        let s = String::from_utf16_lossy(&trimmed);
        (!s.trim().is_empty()).then_some(s)
    }

    pub fn delete_uninstall_entry() {
        let sub_w = to_wide(UNINSTALL_REG_KEY);
        unsafe {
            RegDeleteTreeW(HKEY_CURRENT_USER, sub_w.as_ptr());
        }
    }

    pub fn spawn_uninstall_cleanup(
        install_dir: &Path,
        remaining_files: &[PathBuf],
        prefs_dir: Option<&Path>,
    ) -> Result<(), String> {
        let stamp = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|d| d.as_nanos())
            .unwrap_or(0);
        let script = std::env::temp_dir().join(format!("gx_player_uninstall_{stamp}.cmd"));
        let log = std::env::temp_dir().join("gx_player_uninstall.log");
        let body = build_uninstall_cleanup_script(
            install_dir,
            std::process::id(),
            remaining_files,
            prefs_dir,
            &log,
        );
        fs::write(&script, body).map_err(|e| e.to_string())?;
        let cmd_arg = format!("/d /s /c \"\"{}\"\"", script.to_string_lossy());
        std::process::Command::new("cmd")
            .raw_arg(cmd_arg)
            .creation_flags(CREATE_NO_WINDOW)
            .spawn()
            .map_err(|e| e.to_string())?;
        Ok(())
    }
}

#[cfg(not(windows))]
mod win_shell {
    use super::*;

    pub fn disk_free_bytes(_path: &Path) -> Option<u64> {
        None
    }
    pub fn programs_menu_dir() -> Option<PathBuf> {
        None
    }
    pub fn desktop_dir() -> Option<PathBuf> {
        None
    }
    pub fn create_shortcut(
        _lnk_path: &Path,
        _target: &Path,
        _args: &str,
        _working_dir: &Path,
        _description: &str,
        _icon_path: &Path,
        _icon_index: i32,
    ) -> Result<(), String> {
        Ok(())
    }
    pub fn write_uninstall_entry(
        _install_dir: &Path,
        _exe_path: &Path,
        _estimated_kb: u32,
        _install_date: &str,
    ) -> Result<(), String> {
        Ok(())
    }
    pub fn query_uninstall_location() -> Option<String> {
        None
    }
    pub fn delete_uninstall_entry() {}
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn validates_install_dirs_safely() {
        assert!(validate_install_dir(Path::new("")).is_err());
        assert!(validate_install_dir(Path::new("relative/path")).is_err());
        #[cfg(windows)]
        {
            assert!(validate_install_dir(Path::new(r"C:\")).is_err());
            assert!(validate_install_dir(Path::new(r"C:\Windows")).is_err());
            assert!(validate_install_dir(Path::new(r"C:\Program Files")).is_err());
            assert!(validate_install_dir(Path::new(r"C:\Apps\GX<Player>")).is_err());
            assert!(validate_install_dir(Path::new(r"C:\Apps\GX Player")).is_ok());
            assert!(validate_install_dir(Path::new(
                r"C:\Users\Alice\AppData\Local\Programs\GX Player"
            ))
            .is_ok());
        }
    }

    #[test]
    fn preset_toggling_and_formatting() {
        let mut opts = InstallOptions::default();
        assert_eq!(opts.preset, InstallPreset::Full);
        assert_eq!(opts.selected_component_count(), 5);
        opts.sync_preset();
        assert_eq!(opts.preset, InstallPreset::Full);
        opts.apply_preset(InstallPreset::Recommended);
        assert!(!opts.desktop_shortcut);
        assert_eq!(opts.selected_component_count(), 4);
        opts.apply_preset(InstallPreset::Minimal);
        assert!(!opts.desktop_shortcut);
        assert!(!opts.file_associations);
        assert!(!opts.context_menu);
        assert!(opts.start_menu_shortcut);
        assert_eq!(opts.selected_component_count(), 2);
        opts.desktop_shortcut = true;
        opts.sync_preset();
        assert_eq!(opts.preset, InstallPreset::Custom);

        assert_eq!(format_bytes(512), "512 B");
        assert_eq!(format_bytes(2048), "2 KB");
        assert_eq!(format_bytes(5 * 1024 * 1024), "5.0 MB");
        assert_eq!(format_bytes(3 * 1024 * 1024 * 1024), "3.0 GB");
        assert_eq!(format_yyyymmdd_utc(0), "19700101");
        assert_eq!(format_yyyymmdd_utc(1_797_786_980), "20261220");
    }

    #[test]
    fn detects_mode_from_exe_filename() {
        assert_eq!(
            mode_from_exe_name(Path::new("GX-Player-Setup.exe")),
            Some(WizardMode::Install)
        );
        assert_eq!(
            mode_from_exe_name(Path::new("GX-Player-Installer.exe")),
            Some(WizardMode::Install)
        );
        assert_eq!(
            mode_from_exe_name(Path::new("Uninstall-GX-Player.exe")),
            Some(WizardMode::Uninstall)
        );
        assert_eq!(mode_from_exe_name(Path::new("GX-Player.exe")), None);
    }

    #[test]
    fn cleanup_script_avoids_timeout_and_protects_user_files() {
        let script = build_uninstall_cleanup_script(
            Path::new(r"C:\Users\Test User\AppData\Local\Programs\GX Player"),
            9999,
            &[PathBuf::from(
                r"C:\Users\Test User\AppData\Local\Programs\GX Player\GX-Player.exe",
            )],
            None,
            Path::new(r"C:\Temp\gx_uninst.log"),
        );
        assert!(!script.contains("timeout /t"));
        assert!(script.contains("ping -n 2 127.0.0.1 >NUL"));
        assert!(script.contains("tasklist /FI \"PID eq 9999\" /NH /FO CSV"));
        assert!(script.contains("rmdir \"%DIR%\""));
        assert!(!script.contains("rmdir /S /Q \"%DIR%\""));
    }

    #[test]
    fn installs_and_uninstalls_cleanly_in_temp_dir() {
        let stamp = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap()
            .as_nanos();
        let root = std::env::temp_dir().join(format!("gx_installer_test_{stamp}"));
        let src_dir = root.join("src");
        let dst_dir = root.join("dst").join("GX Player");
        fs::create_dir_all(&src_dir).unwrap();
        let src_exe = src_dir.join(APP_EXE_NAME);
        let src_dll = src_dir.join(LIBMPV_DLL_NAME);
        fs::write(&src_exe, vec![0x42u8; 4096]).unwrap();
        fs::write(&src_dll, vec![0x24u8; 8192]).unwrap();

        let opts = InstallOptions {
            install_dir: dst_dir.clone(),
            start_menu_shortcut: false,
            desktop_shortcut: false,
            file_associations: false,
            context_menu: false,
            reset_preferences: false,
            launch_on_finish: false,
            open_default_apps_on_finish: false,
            preset: InstallPreset::Custom,
        };
        let cancel = Arc::new(AtomicBool::new(false));
        let (tx, rx) = std::sync::mpsc::channel();
        // Run direct install core without touching HKCU Uninstall entry in CI tests via execute check?
        // Actually validate manifest creation & uninstall preserves unrelated files:
        fs::create_dir_all(&dst_dir).unwrap();
        let user_file = dst_dir.join("my_notes.txt");
        fs::write(&user_file, "keep me").unwrap();

        let res = execute_install(&opts, &src_exe, &cancel, &tx).expect("install succeeds");
        assert!(res.exe_path.is_file());
        assert!(dst_dir.join(LIBMPV_DLL_NAME).is_file());
        assert!(dst_dir.join(MANIFEST_FILE_NAME).is_file());
        assert!(dst_dir.join("LICENSE.txt").is_file());
        assert!(dst_dir.join("TERMS_AND_CONDITIONS.txt").is_file());
        assert_eq!(detect_existing_version(&dst_dir).as_deref(), Some(APP_VERSION));
        assert!(rx.try_iter().any(|e| matches!(e, InstallEvent::Log(_))));

        let (utx, _urx) = std::sync::mpsc::channel();
        let outcome = execute_uninstall(&dst_dir, false, &utx).expect("uninstall succeeds");
        assert!(outcome.removed_files >= 6);
        assert!(!dst_dir.join(APP_EXE_NAME).exists());
        assert!(!dst_dir.join(MANIFEST_FILE_NAME).exists());
        assert!(user_file.is_file(), "unrelated user file must never be deleted");

        let _ = fs::remove_dir_all(&root);
    }
}
