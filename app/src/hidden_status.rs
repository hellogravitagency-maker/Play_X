//! Hidden media discovery (.nomedia, dot-folders, Windows hidden files)
//! and Status Saver (WhatsApp Desktop cache, .Statuses directories, custom status folders).

use crate::media;
use std::collections::HashSet;
use std::path::{Path, PathBuf};
use std::time::UNIX_EPOCH;

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct HiddenMediaItem {
    pub path: PathBuf,
    pub name: String,
    pub folder: PathBuf,
    pub reason: String,
    pub size_bytes: u64,
    pub modified_ms: u64,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct StatusItem {
    pub path: PathBuf,
    pub name: String,
    pub source_label: String,
    pub is_video: bool,
    pub size_bytes: u64,
    pub modified_ms: u64,
    pub already_saved: bool,
}

#[derive(Clone, Debug, Default)]
pub struct HiddenStatusScanResult {
    pub hidden_items: Vec<HiddenMediaItem>,
    pub status_items: Vec<StatusItem>,
    pub status_dirs: Vec<(String, PathBuf)>,
}

const IMAGE_EXTS: &[&str] = &["jpg", "jpeg", "png", "webp", "gif"];

fn is_video_file(p: &Path) -> bool {
    p.extension().and_then(|e| e.to_str()).is_some_and(|ext| {
        media::VIDEO_EXTS
            .iter()
            .any(|v| v.eq_ignore_ascii_case(ext))
    })
}

fn is_image_file(p: &Path) -> bool {
    p.extension()
        .and_then(|e| e.to_str())
        .is_some_and(|ext| IMAGE_EXTS.iter().any(|v| v.eq_ignore_ascii_case(ext)))
}

fn modified_ms(meta: &std::fs::Metadata) -> u64 {
    meta.modified()
        .ok()
        .and_then(|t| t.duration_since(UNIX_EPOCH).ok())
        .map(|d| d.as_millis() as u64)
        .unwrap_or(0)
}

#[cfg(windows)]
fn is_os_hidden(meta: &std::fs::Metadata) -> bool {
    use std::os::windows::fs::MetadataExt;
    const FILE_ATTRIBUTE_HIDDEN: u32 = 0x2;
    (meta.file_attributes() & FILE_ATTRIBUTE_HIDDEN) != 0
}

#[cfg(not(windows))]
fn is_os_hidden(_meta: &std::fs::Metadata) -> bool {
    false
}

pub fn default_saved_status_dir() -> PathBuf {
    let base = std::env::var_os("USERPROFILE")
        .or_else(|| std::env::var_os("HOME"))
        .map(PathBuf::from)
        .unwrap_or_else(std::env::temp_dir);
    if base.join("Videos").is_dir() {
        base.join("Videos").join("GX Statuses")
    } else {
        base.join("Downloads").join("GX Statuses")
    }
}

pub fn discover_status_dirs(custom_dirs: &[PathBuf]) -> Vec<(String, PathBuf)> {
    let mut found: Vec<(String, PathBuf)> = Vec::new();
    let mut seen: HashSet<PathBuf> = HashSet::new();

    for c in custom_dirs {
        if c.is_dir() && seen.insert(c.clone()) {
            let lbl = c
                .file_name()
                .and_then(|n| n.to_str())
                .unwrap_or("Status Folder")
                .to_string();
            found.push((lbl, c.clone()));
        }
    }

    if let Some(local_app) = std::env::var_os("LOCALAPPDATA").map(PathBuf::from) {
        let pkgs = local_app.join("Packages");
        if let Ok(rd) = std::fs::read_dir(&pkgs) {
            for ent in rd.flatten() {
                let name = ent.file_name().to_string_lossy().to_ascii_lowercase();
                if name.contains("whatsapp") {
                    for rel in [
                        "LocalState\\shared\\transfers",
                        "LocalCache\\Roaming\\WhatsApp\\Media\\.Statuses",
                        "LocalState\\Media\\.Statuses",
                    ] {
                        let cand = ent
                            .path()
                            .join(rel.replace('\\', std::path::MAIN_SEPARATOR_STR));
                        if cand.is_dir() && seen.insert(cand.clone()) {
                            found.push(("WhatsApp Desktop".into(), cand));
                        }
                    }
                }
            }
        }
    }

    if let Some(home) = std::env::var_os("USERPROFILE")
        .or_else(|| std::env::var_os("HOME"))
        .map(PathBuf::from)
    {
        for sub in [
            "WhatsApp/Media/.Statuses",
            "Pictures/.Statuses",
            "Videos/.Statuses",
            "Downloads/.Statuses",
            "Downloads/Statuses",
        ] {
            let cand = home.join(sub);
            if cand.is_dir() && seen.insert(cand.clone()) {
                found.push(("Local Statuses".into(), cand));
            }
        }
    }

    found
}

pub fn scan_status_items(
    custom_dirs: &[PathBuf],
    saved_dir: &Path,
) -> (Vec<(String, PathBuf)>, Vec<StatusItem>) {
    let dirs = discover_status_dirs(custom_dirs);
    let mut items = Vec::new();
    let mut seen_paths = HashSet::new();

    for (label, dir) in &dirs {
        let Ok(rd) = std::fs::read_dir(dir) else {
            continue;
        };
        for ent in rd.flatten() {
            let p = ent.path();
            if !p.is_file() || !seen_paths.insert(p.clone()) {
                continue;
            }
            let is_vid = is_video_file(&p);
            let is_img = !is_vid && is_image_file(&p);
            if !is_vid && !is_img {
                continue;
            }
            let Ok(meta) = ent.metadata() else {
                continue;
            };
            let name = p
                .file_name()
                .and_then(|n| n.to_str())
                .unwrap_or("status")
                .to_string();
            let already_saved = saved_dir.join(&name).exists();
            items.push(StatusItem {
                path: p,
                name,
                source_label: label.clone(),
                is_video: is_vid,
                size_bytes: meta.len(),
                modified_ms: modified_ms(&meta),
                already_saved,
            });
        }
    }
    items.sort_by_key(|a| std::cmp::Reverse(a.modified_ms));
    (dirs, items)
}

pub fn scan_hidden_media(roots: &[PathBuf], max_depth: usize) -> Vec<HiddenMediaItem> {
    let mut out = Vec::new();
    let mut seen_dirs = HashSet::new();
    for root in roots {
        if root.is_dir() {
            walk_hidden(root, 0, max_depth, false, None, &mut seen_dirs, &mut out);
        }
        if out.len() >= 500 {
            break;
        }
    }
    out.sort_by_key(|a| std::cmp::Reverse(a.modified_ms));
    out
}

fn walk_hidden(
    dir: &Path,
    depth: usize,
    max_depth: usize,
    parent_hidden: bool,
    parent_reason: Option<&str>,
    seen_dirs: &mut HashSet<PathBuf>,
    out: &mut Vec<HiddenMediaItem>,
) {
    if depth > max_depth || out.len() >= 500 {
        return;
    }
    if let Ok(canon) = std::fs::canonicalize(dir) {
        if !seen_dirs.insert(canon) {
            return;
        }
    }
    let dir_name = dir.file_name().and_then(|n| n.to_str()).unwrap_or("");
    let low_name = dir_name.to_ascii_lowercase();
    if matches!(
        low_name.as_str(),
        "windows"
            | "program files"
            | "program files (x86)"
            | "$recycle.bin"
            | "system volume information"
            | "node_modules"
            | "target"
            | ".git"
    ) {
        return;
    }

    let has_nomedia = dir.join(".nomedia").exists();
    let is_dot_dir = dir_name.starts_with('.') && dir_name != "." && dir_name != "..";
    let dir_os_hidden = std::fs::metadata(dir).is_ok_and(|m| is_os_hidden(&m));

    let current_reason = if has_nomedia {
        Some(".nomedia folder")
    } else if low_name == ".statuses" {
        Some(".Statuses folder")
    } else if is_dot_dir {
        Some("Dot-folder")
    } else if dir_os_hidden {
        Some("Hidden folder")
    } else {
        parent_reason
    };
    let in_hidden_ctx = parent_hidden || current_reason.is_some();

    let Ok(rd) = std::fs::read_dir(dir) else {
        return;
    };
    for ent in rd.flatten() {
        if out.len() >= 500 {
            break;
        }
        let p = ent.path();
        let Ok(ft) = ent.file_type() else {
            continue;
        };
        if ft.is_symlink() {
            continue;
        }
        if ft.is_dir() {
            walk_hidden(
                &p,
                depth + 1,
                max_depth,
                in_hidden_ctx,
                current_reason,
                seen_dirs,
                out,
            );
        } else if ft.is_file() && is_video_file(&p) {
            let Ok(meta) = ent.metadata() else {
                continue;
            };
            let file_name = p
                .file_name()
                .and_then(|n| n.to_str())
                .unwrap_or("")
                .to_string();
            let file_hidden = is_os_hidden(&meta) || file_name.starts_with('.');
            if in_hidden_ctx || file_hidden {
                let reason = current_reason.unwrap_or("Hidden file").to_string();
                out.push(HiddenMediaItem {
                    path: p.clone(),
                    name: p
                        .file_stem()
                        .and_then(|s| s.to_str())
                        .unwrap_or(&file_name)
                        .to_string(),
                    folder: dir.to_path_buf(),
                    reason,
                    size_bytes: meta.len(),
                    modified_ms: modified_ms(&meta),
                });
            }
        }
    }
}

pub fn save_status_item(item: &StatusItem, saved_dir: &Path) -> Result<PathBuf, String> {
    if !item.path.is_file() {
        return Err("Status file no longer exists".into());
    }
    std::fs::create_dir_all(saved_dir)
        .map_err(|e| format!("Failed creating status folder: {e}"))?;
    let mut dst = saved_dir.join(&item.name);
    if dst.exists() {
        let stem = item
            .path
            .file_stem()
            .and_then(|s| s.to_str())
            .unwrap_or("status");
        let ext = item
            .path
            .extension()
            .and_then(|e| e.to_str())
            .unwrap_or("mp4");
        for i in 1..=999 {
            let cand = saved_dir.join(format!("{stem} ({i}).{ext}"));
            if !cand.exists() {
                dst = cand;
                break;
            }
        }
    }
    std::fs::copy(&item.path, &dst).map_err(|e| format!("Failed saving status: {e}"))?;
    Ok(dst)
}

pub fn unhide_item(item: &HiddenMediaItem) -> Result<String, String> {
    let mut actions = Vec::new();
    let nomedia = item.folder.join(".nomedia");
    if nomedia.exists() {
        std::fs::remove_file(&nomedia).map_err(|e| format!("Could not remove .nomedia: {e}"))?;
        actions.push("removed .nomedia marker");
    }
    #[cfg(windows)]
    {
        if clear_windows_hidden_attr(&item.folder) {
            actions.push("cleared folder hidden flag");
        }
        if clear_windows_hidden_attr(&item.path) {
            actions.push("cleared file hidden flag");
        }
    }
    if actions.is_empty() {
        let dir_is_dot = item
            .folder
            .file_name()
            .and_then(|n| n.to_str())
            .is_some_and(|n| n.starts_with('.'));
        if dir_is_dot {
            return Err(
                "Folder starts with '.' — rename folder to make it visible in standard views"
                    .into(),
            );
        }
        return Ok("No hidden marker remained".into());
    }
    Ok(format!("Unhidden ({})", actions.join(", ")))
}

#[cfg(windows)]
fn clear_windows_hidden_attr(path: &Path) -> bool {
    use std::os::windows::ffi::OsStrExt;
    extern "system" {
        fn GetFileAttributesW(lpFileName: *const u16) -> u32;
        fn SetFileAttributesW(lpFileName: *const u16, dwFileAttributes: u32) -> i32;
    }
    const INVALID_FILE_ATTRIBUTES: u32 = u32::MAX;
    const FILE_ATTRIBUTE_HIDDEN: u32 = 0x2;
    let wide: Vec<u16> = path.as_os_str().encode_wide().chain(Some(0)).collect();
    unsafe {
        let attrs = GetFileAttributesW(wide.as_ptr());
        if attrs != INVALID_FILE_ATTRIBUTES && (attrs & FILE_ATTRIBUTE_HIDDEN) != 0 {
            return SetFileAttributesW(wide.as_ptr(), attrs & !FILE_ATTRIBUTE_HIDDEN) != 0;
        }
    }
    false
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn discovers_hidden_nomedia_dot_folders_and_saves_statuses() {
        let root = std::env::temp_dir().join(format!(
            "gx_hidden_status_test_{}_{}",
            std::process::id(),
            crate::recycle_bin::now_millis()
        ));
        let _ = std::fs::remove_dir_all(&root);

        let nomedia_dir = root.join("PrivateClips");
        let dot_dir = root.join(".Secret");
        let status_dir = root.join(".Statuses");
        let saved_dir = root.join("SavedStatuses");
        std::fs::create_dir_all(&nomedia_dir).unwrap();
        std::fs::create_dir_all(&dot_dir).unwrap();
        std::fs::create_dir_all(&status_dir).unwrap();

        std::fs::write(nomedia_dir.join(".nomedia"), b"").unwrap();
        std::fs::write(nomedia_dir.join("hidden1.mp4"), b"v1").unwrap();
        std::fs::write(dot_dir.join("hidden2.mkv"), b"v2").unwrap();
        std::fs::write(status_dir.join("wa_status.mp4"), b"status-vid").unwrap();
        std::fs::write(status_dir.join("wa_pic.jpg"), b"status-img").unwrap();

        let hidden = scan_hidden_media(std::slice::from_ref(&root), 4);
        assert_eq!(hidden.len(), 3);
        assert!(hidden
            .iter()
            .any(|h| h.name == "hidden1" && h.reason == ".nomedia folder"));
        assert!(hidden
            .iter()
            .any(|h| h.name == "hidden2" && h.reason == "Dot-folder"));

        let (_dirs, statuses) = scan_status_items(std::slice::from_ref(&status_dir), &saved_dir);
        assert_eq!(statuses.len(), 2);
        let vid_status = statuses.iter().find(|s| s.is_video).unwrap();
        let saved = save_status_item(vid_status, &saved_dir).unwrap();
        assert!(saved.is_file());
        assert_eq!(std::fs::read(&saved).unwrap(), b"status-vid");

        let nomedia_item = hidden.iter().find(|h| h.name == "hidden1").unwrap();
        unhide_item(nomedia_item).unwrap();
        assert!(!nomedia_dir.join(".nomedia").exists());

        let _ = std::fs::remove_dir_all(&root);
    }
}
