//! Private folder vault behind Windows Hello (`UserConsentVerifier`):
//! moves selected media files into app-private storage (`PrivateVault`) and stores
//! thumbnails encrypted via Windows DPAPI (`CryptProtectData`).

use serde::{Deserialize, Serialize};
use std::path::{Path, PathBuf};

const THUMB_MAGIC: &[u8; 5] = b"GXVT1";

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq)]
pub struct PrivateVaultEntry {
    pub id: String,
    pub title: String,
    pub file_name: String,
    pub size_bytes: u64,
    pub duration_s: f64,
    pub width: u32,
    pub height: u32,
    pub added_at_ms: u64,
    pub original_parent: String,
}

pub fn default_vault_dir() -> PathBuf {
    let base = std::env::var_os("LOCALAPPDATA")
        .or_else(|| std::env::var_os("APPDATA"))
        .map(PathBuf::from)
        .unwrap_or_else(std::env::temp_dir);
    base.join("PlayX").join("PrivateVault")
}

fn ensure_vault_dir(vault_dir: &Path) -> Result<(), String> {
    std::fs::create_dir_all(vault_dir).map_err(|e| format!("Vault dir create failed: {e}"))?;
    let nomedia = vault_dir.join(".nomedia");
    if !nomedia.exists() {
        let _ = std::fs::write(&nomedia, b"");
    }
    Ok(())
}

fn index_path(vault_dir: &Path) -> PathBuf {
    vault_dir.join("index.json")
}

pub fn media_path(vault_dir: &Path, entry: &PrivateVaultEntry) -> PathBuf {
    vault_dir.join(format!("{}_{}", entry.id, entry.file_name))
}

pub fn encrypted_thumb_path(vault_dir: &Path, id: &str) -> PathBuf {
    vault_dir.join(format!("{id}.thumb.enc"))
}

pub fn load_index(vault_dir: &Path) -> Vec<PrivateVaultEntry> {
    let p = index_path(vault_dir);
    let Ok(bytes) = std::fs::read(&p) else {
        return Vec::new();
    };
    serde_json::from_slice(&bytes).unwrap_or_default()
}

pub fn save_index(vault_dir: &Path, entries: &[PrivateVaultEntry]) -> Result<(), String> {
    ensure_vault_dir(vault_dir)?;
    let json = serde_json::to_vec_pretty(entries).map_err(|e| e.to_string())?;
    std::fs::write(index_path(vault_dir), json).map_err(|e| format!("Save vault index failed: {e}"))
}

#[cfg(windows)]
pub fn encrypt_thumbnail_bytes(plain: &[u8]) -> Result<Vec<u8>, String> {
    use windows::core::PCWSTR;
    use windows::Win32::Foundation::{LocalFree, HLOCAL};
    use windows::Win32::Security::Cryptography::{
        CryptProtectData, CRYPTPROTECT_UI_FORBIDDEN, CRYPT_INTEGER_BLOB,
    };

    if plain.is_empty() {
        return Ok(Vec::new());
    }
    let in_blob = CRYPT_INTEGER_BLOB {
        cbData: plain.len() as u32,
        pbData: plain.as_ptr() as *mut u8,
    };
    let mut out_blob = CRYPT_INTEGER_BLOB::default();
    let desc: Vec<u16> = "GX-VaultThumb\0".encode_utf16().collect();
    unsafe {
        CryptProtectData(
            &in_blob,
            PCWSTR(desc.as_ptr()),
            None,
            None,
            None,
            CRYPTPROTECT_UI_FORBIDDEN,
            &mut out_blob,
        )
        .map_err(|e| format!("CryptProtectData failed: {e}"))?;
        let slice = std::slice::from_raw_parts(out_blob.pbData, out_blob.cbData as usize);
        let mut out = Vec::with_capacity(THUMB_MAGIC.len() + slice.len());
        out.extend_from_slice(THUMB_MAGIC);
        out.extend_from_slice(slice);
        let _ = LocalFree(Some(HLOCAL(out_blob.pbData as *mut _)));
        Ok(out)
    }
}

#[cfg(windows)]
pub fn decrypt_thumbnail_bytes(cipher: &[u8]) -> Result<Vec<u8>, String> {
    use windows::Win32::Foundation::{LocalFree, HLOCAL};
    use windows::Win32::Security::Cryptography::{
        CryptUnprotectData, CRYPTPROTECT_UI_FORBIDDEN, CRYPT_INTEGER_BLOB,
    };

    if cipher.is_empty() {
        return Ok(Vec::new());
    }
    if !cipher.starts_with(THUMB_MAGIC) {
        return Err("Corrupted encrypted thumbnail header".into());
    }
    let body = &cipher[THUMB_MAGIC.len()..];
    let in_blob = CRYPT_INTEGER_BLOB {
        cbData: body.len() as u32,
        pbData: body.as_ptr() as *mut u8,
    };
    let mut out_blob = CRYPT_INTEGER_BLOB::default();
    unsafe {
        CryptUnprotectData(
            &in_blob,
            None,
            None,
            None,
            None,
            CRYPTPROTECT_UI_FORBIDDEN,
            &mut out_blob,
        )
        .map_err(|e| format!("CryptUnprotectData failed: {e}"))?;
        let out = std::slice::from_raw_parts(out_blob.pbData, out_blob.cbData as usize).to_vec();
        let _ = LocalFree(Some(HLOCAL(out_blob.pbData as *mut _)));
        Ok(out)
    }
}

#[cfg(not(windows))]
pub fn encrypt_thumbnail_bytes(plain: &[u8]) -> Result<Vec<u8>, String> {
    let mut out = THUMB_MAGIC.to_vec();
    out.extend(plain.iter().map(|b| b ^ 0xA5));
    Ok(out)
}

#[cfg(not(windows))]
pub fn decrypt_thumbnail_bytes(cipher: &[u8]) -> Result<Vec<u8>, String> {
    if !cipher.starts_with(THUMB_MAGIC) {
        return Err("Invalid thumbnail header".into());
    }
    Ok(cipher[THUMB_MAGIC.len()..]
        .iter()
        .map(|b| b ^ 0xA5)
        .collect())
}

pub fn load_decrypted_thumbnail(vault_dir: &Path, entry_id: &str) -> Option<Vec<u8>> {
    let enc = std::fs::read(encrypted_thumb_path(vault_dir, entry_id)).ok()?;
    decrypt_thumbnail_bytes(&enc).ok()
}

pub fn store_encrypted_thumbnail(
    vault_dir: &Path,
    entry_id: &str,
    plain_png: &[u8],
) -> Result<(), String> {
    ensure_vault_dir(vault_dir)?;
    let enc = encrypt_thumbnail_bytes(plain_png)?;
    std::fs::write(encrypted_thumb_path(vault_dir, entry_id), enc)
        .map_err(|e| format!("Write encrypted thumbnail failed: {e}"))
}

pub fn move_file_into_vault(
    vault_dir: &Path,
    source: &Path,
    thumb_png: Option<&[u8]>,
    duration_s: f64,
    dims: (u32, u32),
) -> Result<PrivateVaultEntry, String> {
    if !source.is_file() {
        return Err("Source video file not found on disk.".into());
    }
    ensure_vault_dir(vault_dir)?;
    let file_name = source
        .file_name()
        .map(|n| n.to_string_lossy().to_string())
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| "video.mp4".to_string());
    let title = source
        .file_stem()
        .map(|s| s.to_string_lossy().to_string())
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| file_name.clone());
    let added_at_ms = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .unwrap_or_default()
        .as_millis() as u64;
    let id = format!(
        "pv_{:x}_{}",
        added_at_ms & 0xFFFF_FFFF_FFFF,
        std::process::id()
    );
    let original_parent = source
        .parent()
        .map(|p| p.to_string_lossy().to_string())
        .unwrap_or_default();
    let expected_size = std::fs::metadata(source).map(|m| m.len()).unwrap_or(0);

    let entry = PrivateVaultEntry {
        id: id.clone(),
        title,
        file_name,
        size_bytes: expected_size,
        duration_s: duration_s.max(0.0),
        width: dims.0,
        height: dims.1,
        added_at_ms,
        original_parent,
    };
    let dest = media_path(vault_dir, &entry);
    if std::fs::rename(source, &dest).is_err() {
        let copied = std::fs::copy(source, &dest)
            .map_err(|e| format!("Copy to Private folder failed: {e}"))?;
        if expected_size > 0 && copied != expected_size {
            let _ = std::fs::remove_file(&dest);
            return Err("Incomplete copy into Private folder".into());
        }
        std::fs::remove_file(source)
            .map_err(|e| format!("Copied file but could not remove original: {e}"))?;
    }

    if let Some(png) = thumb_png.filter(|b| !b.is_empty()) {
        store_encrypted_thumbnail(vault_dir, &id, png)?;
    }

    let mut index = load_index(vault_dir);
    index.insert(0, entry.clone());
    save_index(vault_dir, &index)?;
    Ok(entry)
}

pub fn restore_entry_from_vault(vault_dir: &Path, entry_id: &str) -> Result<PathBuf, String> {
    let mut index = load_index(vault_dir);
    let Some(pos) = index.iter().position(|e| e.id == entry_id) else {
        return Err("Private folder item not found.".into());
    };
    let entry = index.remove(pos);
    let src = media_path(vault_dir, &entry);
    let parent = PathBuf::from(&entry.original_parent);
    let dest_dir = if !entry.original_parent.is_empty() && parent.is_dir() {
        parent
    } else {
        crate::settings::default_folders()
            .into_iter()
            .next()
            .unwrap_or_else(std::env::temp_dir)
    };
    std::fs::create_dir_all(&dest_dir).map_err(|e| e.to_string())?;
    let mut dest = dest_dir.join(&entry.file_name);
    if dest.exists() {
        dest = dest_dir.join(format!("restored_{}_{}", entry.id, entry.file_name));
    }
    if src.is_file() && std::fs::rename(&src, &dest).is_err() {
        std::fs::copy(&src, &dest).map_err(|e| format!("Restore copy failed: {e}"))?;
        let _ = std::fs::remove_file(&src);
    }
    let _ = std::fs::remove_file(encrypted_thumb_path(vault_dir, entry_id));
    save_index(vault_dir, &index)?;
    Ok(dest)
}

pub fn delete_entry_from_vault(vault_dir: &Path, entry_id: &str) -> Result<(), String> {
    let mut index = load_index(vault_dir);
    if let Some(pos) = index.iter().position(|e| e.id == entry_id) {
        let entry = index.remove(pos);
        let _ = std::fs::remove_file(media_path(vault_dir, &entry));
        let _ = std::fs::remove_file(encrypted_thumb_path(vault_dir, entry_id));
        save_index(vault_dir, &index)?;
    }
    Ok(())
}

#[cfg(windows)]
pub fn verify_windows_hello(reason: &str) -> Result<(), String> {
    use windows::core::HSTRING;
    use windows::Security::Credentials::UI::{
        UserConsentVerificationResult, UserConsentVerifier, UserConsentVerifierAvailability,
    };

    let avail = UserConsentVerifier::CheckAvailabilityAsync()
        .map_err(|e| format!("Windows Hello check failed: {e}"))?
        .join()
        .map_err(|e| format!("Windows Hello check failed: {e}"))?;
    if avail != UserConsentVerifierAvailability::Available {
        return Err(
            "Windows Hello is not configured on this PC. Set up PIN or biometrics in Windows Settings."
                .into(),
        );
    }
    let res = UserConsentVerifier::RequestVerificationAsync(&HSTRING::from(reason))
        .map_err(|e| format!("Windows Hello prompt failed: {e}"))?
        .join()
        .map_err(|e| format!("Windows Hello prompt failed: {e}"))?;
    if res == UserConsentVerificationResult::Verified {
        Ok(())
    } else {
        Err("Windows Hello verification was cancelled or failed.".into())
    }
}

#[cfg(not(windows))]
pub fn verify_windows_hello(_reason: &str) -> Result<(), String> {
    Err("Windows Hello is only available on Windows.".into())
}

#[cfg(test)]
mod tests {
    use super::*;

    fn temp_test_dir(tag: &str) -> PathBuf {
        let nanos = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .unwrap_or_default()
            .as_nanos();
        let d = std::env::temp_dir().join(format!(
            "gx_vault_test_{tag}_{nanos}_{}",
            std::process::id()
        ));
        std::fs::create_dir_all(&d).unwrap();
        d
    }

    #[test]
    fn dpapi_thumbnail_encryption_hides_png_bytes_and_roundtrips() {
        let plain = b"\x89PNG\r\n\x1a\n\x00\x00\x00\rIHDR-private-thumbnail-sample-bytes".to_vec();
        let enc = encrypt_thumbnail_bytes(&plain).expect("encrypt thumb");
        assert!(enc.starts_with(THUMB_MAGIC));
        assert!(!enc.windows(4).any(|w| w == b"\x89PNG"));
        assert!(!String::from_utf8_lossy(&enc).contains("private-thumbnail"));

        let dec = decrypt_thumbnail_bytes(&enc).expect("decrypt thumb");
        assert_eq!(dec, plain);

        let mut tampered = enc.clone();
        let last = tampered.len() - 1;
        tampered[last] ^= 0xFF;
        assert!(decrypt_thumbnail_bytes(&tampered).is_err());
    }

    #[test]
    fn move_into_vault_stores_file_in_app_storage_writes_nomedia_and_restores() {
        let root = temp_test_dir("move");
        let src_dir = root.join("Movies");
        let vault_dir = root.join("PrivateVault");
        std::fs::create_dir_all(&src_dir).unwrap();
        let src_file = src_dir.join("secret_clip.mp4");
        std::fs::write(&src_file, b"fake-mp4-video-payload-123456").unwrap();

        let fake_png = b"\x89PNG\r\n\x1a\nTHUMB";
        let entry = move_file_into_vault(&vault_dir, &src_file, Some(fake_png), 42.5, (1920, 1080))
            .expect("move into vault");

        assert!(
            !src_file.exists(),
            "original file should be moved out of library"
        );
        assert!(
            vault_dir.join(".nomedia").exists(),
            "vault must write .nomedia"
        );
        assert!(media_path(&vault_dir, &entry).is_file());

        let raw_thumb = std::fs::read(encrypted_thumb_path(&vault_dir, &entry.id)).unwrap();
        assert!(!raw_thumb.windows(4).any(|w| w == b"\x89PNG"));
        assert_eq!(
            load_decrypted_thumbnail(&vault_dir, &entry.id).unwrap(),
            fake_png
        );

        let restored = restore_entry_from_vault(&vault_dir, &entry.id).expect("restore");
        assert!(restored.is_file());
        assert!(!media_path(&vault_dir, &entry).exists());
        assert!(load_index(&vault_dir).is_empty());

        let _ = std::fs::remove_dir_all(&root);
    }
}
