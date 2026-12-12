//! In-app Recycle Bin for safe soft-deletion, one-click Restore, and auto-purge.

use serde::{Deserialize, Serialize};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};

static ID_SEQ: AtomicU64 = AtomicU64::new(1);

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq)]
pub struct RecycleBinEntry {
    pub id: String,
    pub title: String,
    pub file_name: String,
    pub original_path: String,
    pub original_parent: String,
    pub size_bytes: u64,
    pub duration_s: f64,
    pub width: u32,
    pub height: u32,
    pub deleted_at_ms: u64,
    #[serde(default)]
    pub batch_label: Option<String>,
}

pub fn default_bin_dir() -> PathBuf {
    let base = std::env::var_os("LOCALAPPDATA")
        .or_else(|| std::env::var_os("APPDATA"))
        .map(PathBuf::from)
        .unwrap_or_else(std::env::temp_dir);
    base.join("PlayX").join("RecycleBin")
}

fn ensure_bin_dir(bin_dir: &Path) -> Result<(), String> {
    std::fs::create_dir_all(bin_dir).map_err(|e| format!("RecycleBin dir create failed: {e}"))?;
    let nomedia = bin_dir.join(".nomedia");
    if !nomedia.exists() {
        let _ = std::fs::write(&nomedia, b"");
    }
    Ok(())
}

fn index_path(bin_dir: &Path) -> PathBuf {
    bin_dir.join("index.json")
}

pub fn stored_media_path(bin_dir: &Path, entry: &RecycleBinEntry) -> PathBuf {
    let p = Path::new(&entry.file_name);
    let safe_name = if entry.file_name.len() > 80 {
        let ext = p.extension().and_then(|e| e.to_str()).unwrap_or("");
        let stem: String = p
            .file_stem()
            .and_then(|s| s.to_str())
            .unwrap_or("video")
            .chars()
            .take(60)
            .collect();
        if ext.is_empty() {
            stem
        } else {
            format!("{stem}.{ext}")
        }
    } else {
        entry.file_name.clone()
    };
    bin_dir.join(format!("{}_{}", entry.id, safe_name))
}

pub fn now_millis() -> u64 {
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_millis() as u64)
        .unwrap_or(0)
}

pub fn load_index(bin_dir: &Path) -> Vec<RecycleBinEntry> {
    let Ok(bytes) = std::fs::read(index_path(bin_dir)) else {
        return Vec::new();
    };
    serde_json::from_slice(&bytes).unwrap_or_default()
}

pub fn save_index(bin_dir: &Path, entries: &[RecycleBinEntry]) -> Result<(), String> {
    ensure_bin_dir(bin_dir)?;
    let json = serde_json::to_vec_pretty(entries).map_err(|e| e.to_string())?;
    std::fs::write(index_path(bin_dir), json)
        .map_err(|e| format!("Save RecycleBin index failed: {e}"))
}

fn move_across_paths(src: &Path, dst: &Path) -> Result<(), String> {
    if let Some(parent) = dst.parent() {
        std::fs::create_dir_all(parent)
            .map_err(|e| format!("Failed creating destination folder: {e}"))?;
    }
    match std::fs::rename(src, dst) {
        Ok(()) => Ok(()),
        Err(_) => {
            std::fs::copy(src, dst).map_err(|e| format!("Copy failed: {e}"))?;
            std::fs::remove_file(src).map_err(|e| {
                let _ = std::fs::remove_file(dst);
                format!("Remove original failed: {e}")
            })
        }
    }
}

pub fn move_file_to_bin(
    bin_dir: &Path,
    source_path: &Path,
    title: &str,
    duration_s: f64,
    dims: (u32, u32),
    batch_label: Option<&str>,
    now_ms: u64,
) -> Result<RecycleBinEntry, String> {
    if !source_path.is_file() {
        return Err("Source file does not exist".into());
    }
    ensure_bin_dir(bin_dir)?;
    let file_name = source_path
        .file_name()
        .and_then(|n| n.to_str())
        .ok_or_else(|| "Invalid file name".to_string())?
        .to_string();
    let original_parent = source_path
        .parent()
        .map(|p| p.to_string_lossy().to_string())
        .unwrap_or_default();
    let size_bytes = std::fs::metadata(source_path).map(|m| m.len()).unwrap_or(0);
    let seq = ID_SEQ.fetch_add(1, Ordering::Relaxed);
    let id = format!("rb_{now_ms}_{seq}");

    let entry = RecycleBinEntry {
        id,
        title: if title.trim().is_empty() {
            source_path
                .file_stem()
                .and_then(|s| s.to_str())
                .unwrap_or(&file_name)
                .to_string()
        } else {
            title.to_string()
        },
        file_name,
        original_path: source_path.to_string_lossy().to_string(),
        original_parent,
        size_bytes,
        duration_s,
        width: dims.0,
        height: dims.1,
        deleted_at_ms: now_ms,
        batch_label: batch_label.map(str::to_string),
    };

    let dst = stored_media_path(bin_dir, &entry);
    move_across_paths(source_path, &dst)?;

    let mut entries = load_index(bin_dir);
    entries.insert(0, entry.clone());
    save_index(bin_dir, &entries)?;
    Ok(entry)
}

fn collision_safe_restore_path(original_path: &Path) -> PathBuf {
    if !original_path.exists() {
        return original_path.to_path_buf();
    }
    let parent = original_path.parent().unwrap_or_else(|| Path::new("."));
    let stem = original_path
        .file_stem()
        .and_then(|s| s.to_str())
        .unwrap_or("video");
    let ext = original_path
        .extension()
        .and_then(|e| e.to_str())
        .unwrap_or("");
    for i in 1..=999 {
        let candidate_name = if ext.is_empty() {
            format!("{stem} (restored {i})")
        } else {
            format!("{stem} (restored {i}).{ext}")
        };
        let cand = parent.join(candidate_name);
        if !cand.exists() {
            return cand;
        }
    }
    original_path.to_path_buf()
}

pub fn restore_entry(bin_dir: &Path, id: &str) -> Result<PathBuf, String> {
    let mut entries = load_index(bin_dir);
    let Some(pos) = entries.iter().position(|e| e.id == id) else {
        return Err("Item not found in Recycle Bin".into());
    };
    let entry = entries.remove(pos);
    let src = stored_media_path(bin_dir, &entry);
    if !src.is_file() {
        save_index(bin_dir, &entries)?;
        return Err("Trashed media file is missing on disk".into());
    }
    let target = collision_safe_restore_path(Path::new(&entry.original_path));
    move_across_paths(&src, &target)?;
    save_index(bin_dir, &entries)?;
    Ok(target)
}

pub fn delete_forever(bin_dir: &Path, id: &str) -> Result<(), String> {
    let mut entries = load_index(bin_dir);
    let Some(pos) = entries.iter().position(|e| e.id == id) else {
        return Ok(());
    };
    let entry = entries.remove(pos);
    let stored = stored_media_path(bin_dir, &entry);
    if stored.exists() {
        let _ = std::fs::remove_file(&stored);
    }
    save_index(bin_dir, &entries)
}

pub fn empty_bin(bin_dir: &Path) -> Result<usize, String> {
    let entries = load_index(bin_dir);
    let count = entries.len();
    for entry in &entries {
        let stored = stored_media_path(bin_dir, entry);
        if stored.exists() {
            let _ = std::fs::remove_file(&stored);
        }
    }
    save_index(bin_dir, &[])?;
    Ok(count)
}

pub fn purge_expired(bin_dir: &Path, retention_days: u32, now_ms: u64) -> usize {
    if retention_days == 0 {
        return 0;
    }
    let max_age_ms = u64::from(retention_days).saturating_mul(86_400_000);
    let entries = load_index(bin_dir);
    if entries.is_empty() {
        return 0;
    }
    let mut kept = Vec::with_capacity(entries.len());
    let mut purged = 0usize;
    for entry in entries {
        let age = now_ms.saturating_sub(entry.deleted_at_ms);
        if age >= max_age_ms {
            let stored = stored_media_path(bin_dir, &entry);
            if stored.exists() {
                let _ = std::fs::remove_file(&stored);
            }
            purged += 1;
        } else {
            kept.push(entry);
        }
    }
    if purged > 0 {
        let _ = save_index(bin_dir, &kept);
    }
    purged
}

pub fn total_bin_size(entries: &[RecycleBinEntry]) -> u64 {
    entries.iter().map(|e| e.size_bytes).sum()
}

pub fn format_deleted_age(deleted_at_ms: u64, now_ms: u64) -> String {
    let secs = now_ms.saturating_sub(deleted_at_ms) / 1000;
    if secs < 60 {
        "Just now".into()
    } else if secs < 3600 {
        format!("{}m ago", secs / 60)
    } else if secs < 86_400 {
        format!("{}h ago", secs / 3600)
    } else {
        format!("{}d ago", secs / 86_400)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn temp_dir(name: &str) -> PathBuf {
        let p = std::env::temp_dir().join(format!(
            "gx_recycle_test_{name}_{}_{}",
            std::process::id(),
            now_millis()
        ));
        let _ = std::fs::remove_dir_all(&p);
        std::fs::create_dir_all(&p).unwrap();
        p
    }

    #[test]
    fn move_restore_collision_and_delete() {
        let root = temp_dir("lifecycle");
        let bin = root.join("bin");
        let media_dir = root.join("Movies");
        std::fs::create_dir_all(&media_dir).unwrap();
        let src = media_dir.join("clip.mp4");
        std::fs::write(&src, b"video-bytes").unwrap();

        let entry =
            move_file_to_bin(&bin, &src, "Clip", 12.5, (1920, 1080), None, 1_000_000).unwrap();
        assert!(!src.exists());
        assert!(stored_media_path(&bin, &entry).is_file());
        assert_eq!(load_index(&bin).len(), 1);

        // Create a conflicting file at the original path before restoring.
        std::fs::write(&src, b"replacement").unwrap();
        let restored = restore_entry(&bin, &entry.id).unwrap();
        assert_ne!(restored, src);
        assert!(restored.is_file());
        assert_eq!(std::fs::read(&restored).unwrap(), b"video-bytes");
        assert!(load_index(&bin).is_empty());

        let _ = std::fs::remove_dir_all(&root);
    }

    #[test]
    fn auto_purge_and_empty_bin() {
        let root = temp_dir("purge");
        let bin = root.join("bin");
        let media_dir = root.join("Clips");
        std::fs::create_dir_all(&media_dir).unwrap();

        let old_f = media_dir.join("old.mp4");
        let new_f = media_dir.join("new.mp4");
        std::fs::write(&old_f, b"old").unwrap();
        std::fs::write(&new_f, b"new").unwrap();

        let day_ms = 86_400_000u64;
        let e1 = move_file_to_bin(&bin, &old_f, "Old", 1.0, (0, 0), None, 10 * day_ms).unwrap();
        let e2 = move_file_to_bin(&bin, &new_f, "New", 2.0, (0, 0), None, 40 * day_ms).unwrap();

        let purged = purge_expired(&bin, 30, 45 * day_ms);
        assert_eq!(purged, 1);
        assert!(!stored_media_path(&bin, &e1).exists());
        assert!(stored_media_path(&bin, &e2).exists());

        let emptied = empty_bin(&bin).unwrap();
        assert_eq!(emptied, 1);
        assert!(!stored_media_path(&bin, &e2).exists());
        assert!(load_index(&bin).is_empty());

        let _ = std::fs::remove_dir_all(&root);
    }
}
