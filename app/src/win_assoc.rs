//! Windows File Explorer icon & file-type association registration (per-user HKCU, zero UAC).
//!
//! Registers GX Player's embedded `.ico` resources (`GX-Player.exe,-1` .. `,-12`) with Windows
//! Shell ProgIDs, `OpenWithProgids`, `Applications\GX-Player.exe`, and `RegisteredApplications`
//! so video files in File Explorer display GX Player's custom icons and "Open with GX Player".

use crate::media::VIDEO_EXTS;
use std::path::Path;

/// Resource IDs embedded in `GX-Player.exe` by `build.rs`.
/// Video file icons use 102..=112 so Windows Explorer's icon cache immediately picks up updated icons.
pub const ICON_ID_APP: u16 = 1;
pub const ICON_ID_VIDEO_GENERIC: u16 = 102;
pub const ICON_ID_MP4: u16 = 103;
pub const ICON_ID_MKV: u16 = 104;
pub const ICON_ID_AVI: u16 = 105;
pub const ICON_ID_MOV: u16 = 106;
pub const ICON_ID_WEBM: u16 = 107;
pub const ICON_ID_WMV: u16 = 108;
pub const ICON_ID_FLV: u16 = 109;
pub const ICON_ID_TS: u16 = 110;
pub const ICON_ID_MPG: u16 = 111;
pub const ICON_ID_3GP: u16 = 112;

#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct AssocStatus {
    pub registered: bool,
    pub total_formats: usize,
    pub active_icon_formats: usize,
    pub user_choice_locked: usize,
    pub exe_matches: bool,
}

/// Maps a video file extension (without leading dot) to its embedded icon resource ID and type name.
pub fn video_icon_spec(ext: &str) -> (u16, &'static str) {
    match ext.to_ascii_lowercase().as_str() {
        "mp4" | "m4v" | "f4v" => (ICON_ID_MP4, "GX Player MP4 Video"),
        "mkv" => (ICON_ID_MKV, "GX Player MKV Video"),
        "avi" | "divx" => (ICON_ID_AVI, "GX Player AVI Video"),
        "mov" => (ICON_ID_MOV, "GX Player MOV Video"),
        "webm" | "ogv" | "ogm" => (ICON_ID_WEBM, "GX Player WebM Video"),
        "wmv" | "asf" => (ICON_ID_WMV, "GX Player WMV Video"),
        "flv" => (ICON_ID_FLV, "GX Player FLV Video"),
        "ts" | "m2ts" | "mts" | "tp" | "trp" => (ICON_ID_TS, "GX Player TS Video"),
        "mpg" | "mpeg" | "mpe" | "vob" => (ICON_ID_MPG, "GX Player MPEG Video"),
        "3gp" | "3g2" => (ICON_ID_3GP, "GX Player 3GP Video"),
        _ => (ICON_ID_VIDEO_GENERIC, "GX Player Video File"),
    }
}

pub fn prog_id_for_ext(ext: &str) -> String {
    format!("GXPlayer.{}", ext.to_ascii_lowercase())
}

pub fn icon_location(exe: &Path, resource_id: u16) -> String {
    format!("\"{}\",-{}", exe.display(), resource_id)
}

pub fn open_command(exe: &Path) -> String {
    format!("\"{}\" \"%1\"", exe.display())
}

#[cfg(windows)]
mod win {
    use super::*;
    use std::ffi::c_void;
    use std::os::windows::ffi::OsStrExt;
    use std::ptr::{null, null_mut};

    #[allow(clippy::upper_case_acronyms)]
    type HKEY = *mut c_void;
    #[allow(clippy::upper_case_acronyms)]
    type LSTATUS = i32;

    const HKEY_CURRENT_USER: HKEY = 0x8000_0001usize as HKEY;
    const KEY_READ: u32 = 0x20019;
    const KEY_WRITE: u32 = 0x20006;
    const REG_OPTION_NON_VOLATILE: u32 = 0;
    const REG_NONE: u32 = 0;
    const REG_SZ: u32 = 1;
    const ASSOC_REVISION: &str = "4";
    const ERROR_SUCCESS: LSTATUS = 0;
    const SHCNE_ASSOCCHANGED: i32 = 0x0800_0000;
    const SHCNF_IDLIST: u32 = 0x0000;
    const SHCNF_FLUSH: u32 = 0x1000;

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
        fn RegDeleteValueW(hKey: HKEY, lpValueName: *const u16) -> LSTATUS;
        fn RegDeleteTreeW(hKey: HKEY, lpSubKey: *const u16) -> LSTATUS;
        fn RegCloseKey(hKey: HKEY) -> LSTATUS;
    }

    #[link(name = "shell32")]
    unsafe extern "system" {
        fn SHChangeNotify(
            wEventId: i32,
            uFlags: u32,
            dwItem1: *const c_void,
            dwItem2: *const c_void,
        );
    }

    fn to_wide(s: &str) -> Vec<u16> {
        std::ffi::OsStr::new(s)
            .encode_wide()
            .chain(Some(0))
            .collect()
    }

    fn reg_set_sz(subkey: &str, name: Option<&str>, value: &str) -> Result<(), String> {
        let sub_w = to_wide(subkey);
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
            return Err(format!("RegCreateKeyExW({subkey}) failed with {rc}"));
        }
        let name_w = name.map(to_wide);
        let name_ptr = name_w.as_ref().map_or(null(), |v| v.as_ptr());
        let val_w = to_wide(value);
        let bytes_len = (val_w.len() * 2) as u32;
        let rc_set = unsafe {
            RegSetValueExW(
                hk,
                name_ptr,
                0,
                REG_SZ,
                val_w.as_ptr() as *const u8,
                bytes_len,
            )
        };
        unsafe {
            RegCloseKey(hk);
        }
        if rc_set != ERROR_SUCCESS {
            return Err(format!("RegSetValueExW({subkey}) failed with {rc_set}"));
        }
        Ok(())
    }

    fn reg_set_none(subkey: &str, name: &str) -> Result<(), String> {
        let sub_w = to_wide(subkey);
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
            return Err(format!("RegCreateKeyExW({subkey}) failed with {rc}"));
        }
        let name_w = to_wide(name);
        let rc_set = unsafe { RegSetValueExW(hk, name_w.as_ptr(), 0, REG_NONE, null(), 0) };
        unsafe {
            RegCloseKey(hk);
        }
        if rc_set != ERROR_SUCCESS {
            return Err(format!("RegSetValueExW({subkey}) failed with {rc_set}"));
        }
        Ok(())
    }

    fn reg_ensure_key(subkey: &str) -> Result<(), String> {
        let sub_w = to_wide(subkey);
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
            return Err(format!("RegCreateKeyExW({subkey}) failed with {rc}"));
        }
        unsafe {
            RegCloseKey(hk);
        }
        Ok(())
    }

    fn reg_get_sz(subkey: &str, name: Option<&str>) -> Option<String> {
        let sub_w = to_wide(subkey);
        let mut hk: HKEY = null_mut();
        let rc = unsafe { RegOpenKeyExW(HKEY_CURRENT_USER, sub_w.as_ptr(), 0, KEY_READ, &mut hk) };
        if rc != ERROR_SUCCESS {
            return None;
        }
        let name_w = name.map(to_wide);
        let name_ptr = name_w.as_ref().map_or(null(), |v| v.as_ptr());
        let mut ty: u32 = 0;
        let mut byte_len: u32 = 0;
        let rc1 =
            unsafe { RegQueryValueExW(hk, name_ptr, null(), &mut ty, null_mut(), &mut byte_len) };
        if rc1 != ERROR_SUCCESS || byte_len == 0 || (ty != REG_SZ && ty != 2) {
            unsafe {
                RegCloseKey(hk);
            }
            return None;
        }
        let mut buf = vec![0u16; (byte_len as usize).div_ceil(2)];
        let rc2 = unsafe {
            RegQueryValueExW(
                hk,
                name_ptr,
                null(),
                &mut ty,
                buf.as_mut_ptr() as *mut u8,
                &mut byte_len,
            )
        };
        unsafe {
            RegCloseKey(hk);
        }
        if rc2 != ERROR_SUCCESS {
            return None;
        }
        let used = (byte_len as usize / 2).min(buf.len());
        let trimmed = buf[..used]
            .iter()
            .take_while(|&&c| c != 0)
            .copied()
            .collect::<Vec<_>>();
        Some(String::from_utf16_lossy(&trimmed))
    }

    fn reg_delete_value(subkey: &str, name: Option<&str>) {
        let sub_w = to_wide(subkey);
        let mut hk: HKEY = null_mut();
        if unsafe { RegOpenKeyExW(HKEY_CURRENT_USER, sub_w.as_ptr(), 0, KEY_WRITE, &mut hk) }
            == ERROR_SUCCESS
        {
            let name_w = name.map(to_wide);
            let name_ptr = name_w.as_ref().map_or(null(), |v| v.as_ptr());
            unsafe {
                RegDeleteValueW(hk, name_ptr);
                RegCloseKey(hk);
            }
        }
    }

    fn reg_delete_tree(subkey: &str) {
        let sub_w = to_wide(subkey);
        unsafe {
            RegDeleteTreeW(HKEY_CURRENT_USER, sub_w.as_ptr());
        }
    }

    pub fn notify_shell() {
        unsafe {
            SHChangeNotify(
                SHCNE_ASSOCCHANGED,
                SHCNF_IDLIST | SHCNF_FLUSH,
                null(),
                null(),
            );
        }
    }

    fn write_registration(
        exe: &Path,
        claim_classes_default: bool,
        register_file_types: bool,
        include_context_menu: bool,
    ) -> Result<(), String> {
        let app_icon = icon_location(exe, ICON_ID_APP);
        let cmd = open_command(exe);
        let exe_str = exe.to_string_lossy();

        // 1. App Paths so Explorer/OpenWithList resolves GX-Player.exe from any folder.
        let app_paths_key = r"Software\Microsoft\Windows\CurrentVersion\App Paths\GX-Player.exe";
        reg_set_sz(app_paths_key, None, &exe_str)?;
        if let Some(dir) = exe.parent() {
            reg_set_sz(app_paths_key, Some("Path"), &dir.to_string_lossy())?;
        }

        // 2. Applications\GX-Player.exe for "Open with" flyout & "Choose another app".
        let app_key = r"Software\Classes\Applications\GX-Player.exe";
        reg_set_sz(app_key, Some("FriendlyAppName"), "GX Player")?;
        reg_set_sz(&format!(r"{app_key}\DefaultIcon"), None, &app_icon)?;
        reg_set_sz(&format!(r"{app_key}\shell"), None, "open")?;
        reg_set_sz(
            &format!(r"{app_key}\shell\open"),
            None,
            "Play with GX Player",
        )?;
        reg_set_sz(
            &format!(r"{app_key}\shell\open"),
            Some("FriendlyAppName"),
            "GX Player",
        )?;
        reg_set_sz(&format!(r"{app_key}\shell\open"), Some("Icon"), &app_icon)?;
        reg_set_sz(&format!(r"{app_key}\shell\open\command"), None, &cmd)?;

        // 3. SystemFileAssociations\video -> adds "Play with GX Player" + OpenWithList for all videos.
        let sfa_video = r"Software\Classes\SystemFileAssociations\video";
        let sfa_verb = format!(r"{sfa_video}\shell\PlayWithGXPlayer");
        if include_context_menu {
            reg_ensure_key(&format!(r"{sfa_video}\OpenWithList\GX-Player.exe"))?;
            reg_set_sz(&sfa_verb, None, "Play with GX Player")?;
            reg_set_sz(&sfa_verb, Some("MUIVerb"), "Play with GX Player")?;
            reg_set_sz(&sfa_verb, Some("Icon"), &app_icon)?;
            reg_set_sz(&format!(r"{sfa_verb}\command"), None, &cmd)?;
        } else {
            reg_delete_tree(&sfa_verb);
            if !register_file_types {
                reg_delete_tree(&format!(r"{sfa_video}\OpenWithList\GX-Player.exe"));
            }
        }

        if !register_file_types {
            return Ok(());
        }

        // 4. RegisteredApplications + Clients\Media + Capabilities for Windows Settings -> Default Apps.
        let media_client_key = r"Software\Clients\Media\GX Player";
        reg_set_sz(media_client_key, None, "GX Player")?;
        reg_set_sz(&format!(r"{media_client_key}\DefaultIcon"), None, &app_icon)?;
        reg_set_sz(
            &format!(r"{media_client_key}\shell\open\command"),
            None,
            &cmd,
        )?;

        let cap_keys = [
            r"Software\Clients\Media\GX Player\Capabilities",
            r"Software\GXPlayer\Capabilities",
        ];
        for cap_key in cap_keys {
            reg_set_sz(cap_key, Some("ApplicationName"), "GX Player")?;
            reg_set_sz(
                cap_key,
                Some("ApplicationDescription"),
                "GX Player — Desktop cinema video player with hardware-accelerated playback and gesture controls.",
            )?;
            reg_set_sz(cap_key, Some("ApplicationIcon"), &app_icon)?;
            reg_set_sz(cap_key, Some("AssocRevision"), ASSOC_REVISION)?;
        }
        reg_set_sz(
            r"Software\RegisteredApplications",
            Some("GXPlayer"),
            cap_keys[0],
        )?;

        // 5. Per-extension ProgIDs with format-specific icons, OpenWithProgids, and OpenWithList.
        for &ext in VIDEO_EXTS {
            let prog_id = prog_id_for_ext(ext);
            let (icon_id, friendly) = video_icon_spec(ext);
            let prog_key = format!(r"Software\Classes\{prog_id}");
            reg_set_sz(&prog_key, None, friendly)?;
            reg_set_sz(&prog_key, Some("FriendlyTypeName"), friendly)?;
            reg_set_sz(
                &format!(r"{prog_key}\DefaultIcon"),
                None,
                &icon_location(exe, icon_id),
            )?;
            reg_set_sz(&format!(r"{prog_key}\shell"), None, "open")?;
            reg_set_sz(
                &format!(r"{prog_key}\shell\open"),
                None,
                "Play with GX Player",
            )?;
            reg_set_sz(
                &format!(r"{prog_key}\shell\open"),
                Some("FriendlyAppName"),
                "GX Player",
            )?;
            reg_set_sz(&format!(r"{prog_key}\shell\open"), Some("Icon"), &app_icon)?;
            reg_set_sz(&format!(r"{prog_key}\shell\open\command"), None, &cmd)?;
            reg_set_sz(
                &format!(r"{prog_key}\Application"),
                Some("ApplicationName"),
                "GX Player",
            )?;
            reg_set_sz(
                &format!(r"{prog_key}\Application"),
                Some("ApplicationDescription"),
                "GX Player — Desktop cinema video player",
            )?;
            reg_set_sz(
                &format!(r"{prog_key}\Application"),
                Some("ApplicationIcon"),
                &app_icon,
            )?;
            reg_set_sz(
                &format!(r"{prog_key}\Application"),
                Some("ApplicationCompany"),
                "GX Player",
            )?;

            let ext_dot = format!(".{}", ext.to_ascii_lowercase());
            reg_set_sz(&format!(r"{app_key}\SupportedTypes"), Some(&ext_dot), "")?;
            for cap_key in cap_keys {
                reg_set_sz(
                    &format!(r"{cap_key}\FileAssociations"),
                    Some(&ext_dot),
                    &prog_id,
                )?;
            }
            reg_set_none(
                &format!(r"Software\Classes\{ext_dot}\OpenWithProgids"),
                &prog_id,
            )?;
            reg_ensure_key(&format!(
                r"Software\Classes\{ext_dot}\OpenWithList\GX-Player.exe"
            ))?;

            let ext_class_key = format!(r"Software\Classes\{ext_dot}");
            if claim_classes_default {
                reg_set_sz(&ext_class_key, None, &prog_id)?;
            } else {
                let existing = reg_get_sz(&ext_class_key, None).unwrap_or_default();
                if existing.is_empty() || existing.starts_with("GXPlayer.") {
                    reg_set_sz(&ext_class_key, None, &prog_id)?;
                }
            }
        }
        Ok(())
    }

    pub fn query_status() -> AssocStatus {
        let exe = std::env::current_exe().ok();
        let expected_app_icon = exe.as_ref().map(|p| icon_location(p, ICON_ID_APP));
        let registered_app_icon =
            reg_get_sz(r"Software\GXPlayer\Capabilities", Some("ApplicationIcon"));
        let registered = registered_app_icon.is_some();
        let exe_matches = registered_app_icon.is_some() && registered_app_icon == expected_app_icon;

        let mut active = 0usize;
        let mut locked = 0usize;
        for &ext in VIDEO_EXTS {
            let ext_dot = format!(".{}", ext.to_ascii_lowercase());
            let expected_prog = prog_id_for_ext(ext);
            let uc_latest_key = format!(
                r"Software\Microsoft\Windows\CurrentVersion\Explorer\FileExts\{ext_dot}\UserChoiceLatest\ProgId"
            );
            let uc_key = format!(
                r"Software\Microsoft\Windows\CurrentVersion\Explorer\FileExts\{ext_dot}\UserChoice"
            );
            let user_choice = reg_get_sz(&uc_latest_key, Some("ProgId"))
                .or_else(|| reg_get_sz(&uc_key, Some("ProgId")));
            if let Some(uc) = user_choice {
                if uc == expected_prog {
                    active += 1;
                } else if !uc.is_empty() {
                    locked += 1;
                }
            } else if reg_get_sz(&format!(r"Software\Classes\{ext_dot}"), None).as_deref()
                == Some(expected_prog.as_str())
            {
                active += 1;
            }
        }

        AssocStatus {
            registered,
            total_formats: VIDEO_EXTS.len(),
            active_icon_formats: active,
            user_choice_locked: locked,
            exe_matches,
        }
    }

    pub fn sync_on_startup() {
        let Ok(exe) = std::env::current_exe() else {
            return;
        };
        let status = query_status();
        let rev_ok = reg_get_sz(r"Software\GXPlayer\Capabilities", Some("AssocRevision"))
            .as_deref()
            == Some(ASSOC_REVISION);
        if status.registered && status.exe_matches && rev_ok {
            return;
        }
        if write_registration(&exe, false, true, true).is_ok() {
            notify_shell();
        }
    }

    pub fn register_for_exe(
        exe: &Path,
        claim_classes_default: bool,
        register_file_types: bool,
        include_context_menu: bool,
    ) -> Result<(), String> {
        write_registration(exe, claim_classes_default, register_file_types, include_context_menu)?;
        notify_shell();
        Ok(())
    }

    pub fn is_registered_for_exe(exe: &Path) -> bool {
        let expected = icon_location(exe, ICON_ID_APP);
        if reg_get_sz(r"Software\GXPlayer\Capabilities", Some("ApplicationIcon")).as_deref()
            == Some(expected.as_str())
        {
            return true;
        }
        reg_get_sz(
            r"Software\Microsoft\Windows\CurrentVersion\App Paths\GX-Player.exe",
            None,
        )
        .is_some_and(|p| p.eq_ignore_ascii_case(&exe.to_string_lossy()))
    }

    pub fn apply_video_icons() -> Result<AssocStatus, String> {
        let exe = std::env::current_exe()
            .map_err(|e| format!("Could not resolve executable path: {e}"))?;
        write_registration(&exe, true, true, true)?;
        notify_shell();
        Ok(query_status())
    }

    pub fn remove_video_icons() -> Result<AssocStatus, String> {
        for &ext in VIDEO_EXTS {
            let ext_dot = format!(".{}", ext.to_ascii_lowercase());
            let prog_id = prog_id_for_ext(ext);
            reg_delete_tree(&format!(r"Software\Classes\{prog_id}"));
            reg_delete_value(
                &format!(r"Software\Classes\{ext_dot}\OpenWithProgids"),
                Some(&prog_id),
            );
            reg_delete_tree(&format!(
                r"Software\Classes\{ext_dot}\OpenWithList\GX-Player.exe"
            ));
            if reg_get_sz(&format!(r"Software\Classes\{ext_dot}"), None).as_deref()
                == Some(prog_id.as_str())
            {
                reg_delete_value(&format!(r"Software\Classes\{ext_dot}"), None);
            }
        }
        reg_delete_tree(
            r"Software\Classes\SystemFileAssociations\video\OpenWithList\GX-Player.exe",
        );
        reg_delete_tree(r"Software\Classes\SystemFileAssociations\video\shell\PlayWithGXPlayer");
        reg_delete_tree(r"Software\Microsoft\Windows\CurrentVersion\App Paths\GX-Player.exe");
        reg_delete_tree(r"Software\Classes\Applications\GX-Player.exe");
        reg_delete_tree(r"Software\Clients\Media\GX Player");
        reg_delete_tree(r"Software\GXPlayer");
        reg_delete_value(r"Software\RegisteredApplications", Some("GXPlayer"));
        notify_shell();
        Ok(query_status())
    }

    pub fn open_default_apps_settings() -> Result<(), String> {
        use std::os::windows::process::CommandExt;
        std::process::Command::new("cmd")
            .args([
                "/C",
                "start",
                "",
                "ms-settings:defaultapps?registeredAppUser=GXPlayer",
            ])
            .creation_flags(0x0800_0000)
            .spawn()
            .map_err(|e| format!("Failed to open Windows Default Apps: {e}"))?;
        Ok(())
    }
}

#[cfg(not(windows))]
mod win {
    use super::*;
    pub fn query_status() -> AssocStatus {
        AssocStatus {
            total_formats: VIDEO_EXTS.len(),
            ..Default::default()
        }
    }
    pub fn sync_on_startup() {}
    pub fn register_for_exe(
        _exe: &Path,
        _claim_classes_default: bool,
        _register_file_types: bool,
        _include_context_menu: bool,
    ) -> Result<(), String> {
        Ok(())
    }
    pub fn is_registered_for_exe(_exe: &Path) -> bool {
        false
    }
    pub fn apply_video_icons() -> Result<AssocStatus, String> {
        Ok(query_status())
    }
    pub fn remove_video_icons() -> Result<AssocStatus, String> {
        Ok(query_status())
    }
    pub fn open_default_apps_settings() -> Result<(), String> {
        Ok(())
    }
}

pub use win::{
    apply_video_icons, is_registered_for_exe, open_default_apps_settings, query_status,
    register_for_exe, remove_video_icons, sync_on_startup,
};

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn every_video_extension_maps_to_embedded_icon() {
        for &ext in VIDEO_EXTS {
            let (id, label) = video_icon_spec(ext);
            assert!((ICON_ID_VIDEO_GENERIC..=ICON_ID_3GP).contains(&id));
            assert!(label.starts_with("GX Player "));
        }
        assert_eq!(video_icon_spec("MP4").0, ICON_ID_MP4);
        assert_eq!(video_icon_spec("mkv").0, ICON_ID_MKV);
        assert_eq!(video_icon_spec("webm").0, ICON_ID_WEBM);
        assert_eq!(video_icon_spec("mxf").0, ICON_ID_VIDEO_GENERIC);
    }

    #[test]
    fn formats_icon_location_and_open_command() {
        let p = Path::new(r"C:\Apps\GX-Player.exe");
        assert_eq!(
            icon_location(p, ICON_ID_MP4),
            "\"C:\\Apps\\GX-Player.exe\",-103"
        );
        assert_eq!(open_command(p), "\"C:\\Apps\\GX-Player.exe\" \"%1\"");
        assert_eq!(prog_id_for_ext("MKV"), "GXPlayer.mkv");
    }
}
