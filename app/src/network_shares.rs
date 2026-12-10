//! Network shares backend for Windows: SMB (v2/v3), WebDAV, DLNA/UPnP browsing,
//! SSDP + mDNS LAN discovery, and Windows Credential Manager storage.

use base64::Engine as _;
use serde::{Deserialize, Serialize};
use std::collections::{HashMap, HashSet};
use std::net::{Ipv4Addr, SocketAddrV4, UdpSocket};
use std::path::{Path, PathBuf};
use std::time::{Duration, Instant};

const CRED_TARGET_PREFIX: &str = "GX-Player/share/";

#[derive(Serialize, Deserialize, Clone, Copy, PartialEq, Eq, Debug, Hash, Default)]
pub enum NetworkProtocol {
    #[default]
    Smb,
    WebDav,
    Dlna,
}

impl NetworkProtocol {
    pub const ALL: [NetworkProtocol; 3] = [
        NetworkProtocol::Smb,
        NetworkProtocol::WebDav,
        NetworkProtocol::Dlna,
    ];

    pub fn label(self) -> &'static str {
        match self {
            NetworkProtocol::Smb => "SMB (v2/v3)",
            NetworkProtocol::WebDav => "WebDAV",
            NetworkProtocol::Dlna => "DLNA / UPnP",
        }
    }

    pub fn default_port(self, use_tls: bool) -> u16 {
        match self {
            NetworkProtocol::Smb => 445,
            NetworkProtocol::WebDav => {
                if use_tls {
                    443
                } else {
                    80
                }
            }
            NetworkProtocol::Dlna => 1900,
        }
    }
}

/// Non-secret server metadata persisted inside `Settings` JSON.
/// Passwords NEVER live here — they live in Windows Credential Manager.
#[derive(Serialize, Deserialize, Clone, Debug, PartialEq, Eq)]
pub struct NetworkServerConfig {
    pub id: String,
    pub name: String,
    pub protocol: NetworkProtocol,
    pub host: String,
    pub port: u16,
    #[serde(default)]
    pub share: String,
    #[serde(default)]
    pub use_tls: bool,
    #[serde(default)]
    pub username: String,
}

impl NetworkServerConfig {
    pub fn display_address(&self) -> String {
        match self.protocol {
            NetworkProtocol::Smb => {
                if self.share.trim().is_empty() {
                    format!("\\\\{}", self.host.trim())
                } else {
                    format!(
                        "\\\\{}\\{}",
                        self.host.trim(),
                        self.share.trim_matches(['\\', '/'])
                    )
                }
            }
            NetworkProtocol::WebDav => build_webdav_url(self, ""),
            NetworkProtocol::Dlna => {
                if !self.share.trim().is_empty() {
                    self.share.trim().to_string()
                } else {
                    format!("http://{}:{}", self.host.trim(), self.port)
                }
            }
        }
    }
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct DiscoveredServer {
    pub name: String,
    pub protocol: NetworkProtocol,
    pub host: String,
    pub port: u16,
    pub share: String,
    pub use_tls: bool,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct NetworkEntry {
    pub name: String,
    pub path_or_id: String,
    pub is_dir: bool,
    pub size_bytes: u64,
    pub stream_url: String,
    pub http_headers: Vec<String>,
}

pub fn cred_target_name(server_id: &str) -> String {
    format!("{CRED_TARGET_PREFIX}{}", server_id.trim())
}

pub fn new_server_id() -> String {
    let nanos = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .unwrap_or_default()
        .as_nanos();
    format!("srv_{:x}_{}", nanos & 0xFFFF_FFFF_FFFF, std::process::id())
}

fn is_video_name(name: &str) -> bool {
    let ext = Path::new(name)
        .extension()
        .and_then(|e| e.to_str())
        .map(|s| s.to_ascii_lowercase())
        .unwrap_or_default();
    matches!(
        ext.as_str(),
        "mp4"
            | "mkv"
            | "webm"
            | "mov"
            | "avi"
            | "m4v"
            | "ts"
            | "m2ts"
            | "flv"
            | "wmv"
            | "3gp"
            | "mpg"
            | "mpeg"
    )
}

// ---------------------------------------------------------------------------
// Windows Credential Manager
// ---------------------------------------------------------------------------

#[cfg(windows)]
fn to_wide_null(s: &str) -> Vec<u16> {
    use std::os::windows::ffi::OsStrExt;
    std::ffi::OsStr::new(s)
        .encode_wide()
        .chain(std::iter::once(0))
        .collect()
}

#[cfg(windows)]
fn wide_ptr_to_string(ptr: windows::core::PWSTR) -> String {
    if ptr.is_null() {
        return String::new();
    }
    unsafe { ptr.to_string().unwrap_or_default() }
}

#[cfg(windows)]
pub fn store_credential(server_id: &str, username: &str, password: &str) -> Result<(), String> {
    use windows::core::PWSTR;
    use windows::Win32::Security::Credentials::{
        CredWriteW, CREDENTIALW, CRED_FLAGS, CRED_PERSIST_LOCAL_MACHINE, CRED_TYPE_GENERIC,
    };

    if server_id.trim().is_empty() {
        return Err("Missing server id".to_string());
    }
    let target = cred_target_name(server_id);
    let mut target_w = to_wide_null(&target);
    let mut user_w = to_wide_null(username);
    let mut pass_w: Vec<u16> = password.encode_utf16().collect();
    let blob_len = (pass_w.len() * std::mem::size_of::<u16>()) as u32;
    let blob_ptr = if pass_w.is_empty() {
        std::ptr::null_mut()
    } else {
        pass_w.as_mut_ptr() as *mut u8
    };

    let cred = CREDENTIALW {
        Flags: CRED_FLAGS(0),
        Type: CRED_TYPE_GENERIC,
        TargetName: PWSTR(target_w.as_mut_ptr()),
        Comment: PWSTR::null(),
        LastWritten: Default::default(),
        CredentialBlobSize: blob_len,
        CredentialBlob: blob_ptr,
        Persist: CRED_PERSIST_LOCAL_MACHINE,
        AttributeCount: 0,
        Attributes: std::ptr::null_mut(),
        TargetAlias: PWSTR::null(),
        UserName: if username.is_empty() {
            PWSTR::null()
        } else {
            PWSTR(user_w.as_mut_ptr())
        },
    };
    unsafe { CredWriteW(&cred, 0) }
        .map_err(|e| format!("Windows Credential Manager write failed: {e}"))
}

#[cfg(windows)]
pub fn load_credential(server_id: &str) -> Option<(String, String)> {
    use windows::core::PCWSTR;
    use windows::Win32::Security::Credentials::{
        CredFree, CredReadW, CREDENTIALW, CRED_TYPE_GENERIC,
    };

    let target = cred_target_name(server_id);
    let target_w = to_wide_null(&target);
    let mut cred_ptr: *mut CREDENTIALW = std::ptr::null_mut();
    let res = unsafe {
        CredReadW(
            PCWSTR(target_w.as_ptr()),
            CRED_TYPE_GENERIC,
            None,
            &mut cred_ptr,
        )
    };
    if res.is_err() || cred_ptr.is_null() {
        return None;
    }
    let out = unsafe {
        let cred = &*cred_ptr;
        let user = wide_ptr_to_string(cred.UserName);
        let pass = if cred.CredentialBlob.is_null() || cred.CredentialBlobSize < 2 {
            String::new()
        } else {
            let u16_len = (cred.CredentialBlobSize as usize) / 2;
            let slice = std::slice::from_raw_parts(cred.CredentialBlob as *const u16, u16_len);
            String::from_utf16_lossy(slice)
        };
        CredFree(cred_ptr as *const _);
        (user, pass)
    };
    Some(out)
}

#[cfg(windows)]
pub fn delete_credential(server_id: &str) {
    use windows::core::PCWSTR;
    use windows::Win32::Security::Credentials::{CredDeleteW, CRED_TYPE_GENERIC};

    let target = cred_target_name(server_id);
    let target_w = to_wide_null(&target);
    let _ = unsafe { CredDeleteW(PCWSTR(target_w.as_ptr()), CRED_TYPE_GENERIC, None) };
}

#[cfg(not(windows))]
pub fn store_credential(_server_id: &str, _username: &str, _password: &str) -> Result<(), String> {
    Err("Windows Credential Manager is only available on Windows".to_string())
}

#[cfg(not(windows))]
pub fn load_credential(_server_id: &str) -> Option<(String, String)> {
    None
}

#[cfg(not(windows))]
pub fn delete_credential(_server_id: &str) {}

// ---------------------------------------------------------------------------
// SMB (v2/v3) via Windows UNC + WNetAddConnection2W
// ---------------------------------------------------------------------------

pub fn smb_unc_path(host: &str, share: &str, rel_path: &str) -> PathBuf {
    let clean_host = host.trim().trim_start_matches(['\\', '/']);
    let clean_share = share.trim().trim_matches(['\\', '/']);
    let mut unc = if clean_share.is_empty() {
        format!("\\\\{clean_host}")
    } else {
        format!("\\\\{clean_host}\\{clean_share}")
    };
    let clean_rel = rel_path.trim().trim_matches(['\\', '/']);
    if !clean_rel.is_empty() {
        unc.push('\\');
        unc.push_str(&clean_rel.replace('/', "\\"));
    }
    PathBuf::from(unc)
}

#[cfg(windows)]
fn ensure_smb_connection(
    server: &NetworkServerConfig,
    password: Option<&str>,
) -> Result<(), String> {
    use windows::core::{PCWSTR, PWSTR};
    use windows::Win32::Foundation::{
        ERROR_ALREADY_ASSIGNED, ERROR_SESSION_CREDENTIAL_CONFLICT, NO_ERROR,
    };
    use windows::Win32::NetworkManagement::WNet::{
        WNetAddConnection2W, NETRESOURCEW, NET_CONNECT_FLAGS, NET_RESOURCE_SCOPE, RESOURCETYPE_DISK,
    };

    let unc = smb_unc_path(&server.host, &server.share, "");
    let mut remote_w = to_wide_null(&unc.to_string_lossy());
    let nr = NETRESOURCEW {
        dwScope: NET_RESOURCE_SCOPE(0),
        dwType: RESOURCETYPE_DISK,
        dwDisplayType: 0,
        dwUsage: 0,
        lpLocalName: PWSTR::null(),
        lpRemoteName: PWSTR(remote_w.as_mut_ptr()),
        lpComment: PWSTR::null(),
        lpProvider: PWSTR::null(),
    };
    let stored = if password.is_none() {
        load_credential(&server.id)
    } else {
        None
    };
    let (user_str, pass_str): (String, String) = match (password, stored) {
        (Some(p), _) => (server.username.clone(), p.to_string()),
        (None, Some((u, p))) => {
            let effective_u = if u.is_empty() {
                server.username.clone()
            } else {
                u
            };
            (effective_u, p)
        }
        (None, None) => (server.username.clone(), String::new()),
    };
    if user_str.trim().is_empty() && pass_str.is_empty() {
        return Ok(());
    }
    let user_w = to_wide_null(user_str.trim());
    let pass_w = to_wide_null(&pass_str);
    let err = unsafe {
        WNetAddConnection2W(
            &nr,
            if pass_str.is_empty() {
                PCWSTR::null()
            } else {
                PCWSTR(pass_w.as_ptr())
            },
            if user_str.trim().is_empty() {
                PCWSTR::null()
            } else {
                PCWSTR(user_w.as_ptr())
            },
            NET_CONNECT_FLAGS(0),
        )
    };
    if err == NO_ERROR || err == ERROR_ALREADY_ASSIGNED || err == ERROR_SESSION_CREDENTIAL_CONFLICT
    {
        Ok(())
    } else {
        Err(format!("SMB connection failed (Win32 error {})", err.0))
    }
}

#[cfg(not(windows))]
fn ensure_smb_connection(
    _server: &NetworkServerConfig,
    _password: Option<&str>,
) -> Result<(), String> {
    Ok(())
}

pub fn browse_smb(
    server: &NetworkServerConfig,
    rel_path: &str,
    password: Option<&str>,
) -> Result<Vec<NetworkEntry>, String> {
    ensure_smb_connection(server, password)?;
    if server.share.trim().is_empty() && rel_path.trim().is_empty() {
        #[cfg(windows)]
        {
            if let Ok(shares) = list_smb_shares_net_view(&server.host) {
                if !shares.is_empty() {
                    return Ok(shares);
                }
            }
        }
        return Err("Enter the SMB share name in server settings (e.g. Media)".to_string());
    }

    let dir_path = smb_unc_path(&server.host, &server.share, rel_path);
    let rd = std::fs::read_dir(&dir_path)
        .map_err(|e| format!("Cannot read {}: {e}", dir_path.display()))?;
    let mut entries = Vec::new();
    for item in rd.flatten() {
        let name = item.file_name().to_string_lossy().to_string();
        if name.starts_with('.') {
            continue;
        }
        let Ok(meta) = item.metadata() else {
            continue;
        };
        let is_dir = meta.is_dir();
        if !is_dir && !is_video_name(&name) {
            continue;
        }
        let next_rel = if rel_path.trim().is_empty() {
            name.clone()
        } else {
            format!("{}/{}", rel_path.trim_matches(['\\', '/']), name)
        };
        let full = item.path().to_string_lossy().to_string();
        entries.push(NetworkEntry {
            name,
            path_or_id: next_rel,
            is_dir,
            size_bytes: if is_dir { 0 } else { meta.len() },
            stream_url: full,
            http_headers: Vec::new(),
        });
    }
    sort_network_entries(&mut entries);
    Ok(entries)
}

#[cfg(windows)]
fn list_smb_shares_net_view(host: &str) -> Result<Vec<NetworkEntry>, String> {
    use std::os::windows::process::CommandExt;
    const CREATE_NO_WINDOW: u32 = 0x0800_0000;
    let target = format!("\\\\{}", host.trim().trim_start_matches(['\\', '/']));
    let out = std::process::Command::new("net")
        .args(["view", &target, "/ALL"])
        .creation_flags(CREATE_NO_WINDOW)
        .output()
        .map_err(|e| e.to_string())?;
    let text = String::from_utf8_lossy(&out.stdout);
    let mut entries = Vec::new();
    let mut past_sep = false;
    for line in text.lines() {
        let trimmed = line.trim();
        if trimmed.starts_with("----") {
            past_sep = true;
            continue;
        }
        if !past_sep || trimmed.is_empty() || trimmed.starts_with("The command") {
            continue;
        }
        let cols: Vec<&str> = line.split("  ").filter(|s| !s.trim().is_empty()).collect();
        if let Some(share_name) = cols.first().map(|s| s.trim()) {
            if !share_name.ends_with('$') {
                entries.push(NetworkEntry {
                    name: share_name.to_string(),
                    path_or_id: share_name.to_string(),
                    is_dir: true,
                    size_bytes: 0,
                    stream_url: format!("{target}\\{share_name}"),
                    http_headers: Vec::new(),
                });
            }
        }
    }
    Ok(entries)
}

// ---------------------------------------------------------------------------
// WebDAV (RFC 4918 PROPFIND + Basic Auth + mpv http-header-fields)
// ---------------------------------------------------------------------------

pub fn build_webdav_url(server: &NetworkServerConfig, rel_path: &str) -> String {
    let raw_host = server.host.trim();
    if raw_host.starts_with("http://") || raw_host.starts_with("https://") {
        let base = raw_host.trim_end_matches('/');
        let share = server.share.trim().trim_matches('/');
        let rel = rel_path.trim().trim_matches('/');
        let mut out = base.to_string();
        if !share.is_empty() && !base.ends_with(&format!("/{share}")) {
            out.push('/');
            out.push_str(share);
        }
        if !rel.is_empty() {
            out.push('/');
            out.push_str(rel);
        }
        return out;
    }
    let scheme = if server.use_tls { "https" } else { "http" };
    let default_port = server.protocol.default_port(server.use_tls);
    let host_port = if server.port == 0 || server.port == default_port {
        raw_host.to_string()
    } else {
        format!("{raw_host}:{}", server.port)
    };
    let share = server.share.trim().trim_matches('/');
    let rel = rel_path.trim().trim_matches('/');
    let mut url = format!("{scheme}://{host_port}");
    if !share.is_empty() {
        url.push('/');
        url.push_str(share);
    }
    if !rel.is_empty() {
        url.push('/');
        url.push_str(rel);
    }
    if url == format!("{scheme}://{host_port}") {
        url.push('/');
    }
    url
}

pub fn basic_auth_header(username: &str, password: &str) -> Option<String> {
    if username.is_empty() && password.is_empty() {
        return None;
    }
    let token = base64::engine::general_purpose::STANDARD.encode(format!("{username}:{password}"));
    Some(format!("Authorization: Basic {token}"))
}

fn webdav_auth_value(server: &NetworkServerConfig, password: Option<&str>) -> Option<String> {
    let stored = if password.is_none() {
        load_credential(&server.id)
    } else {
        None
    };
    let (u, p) = match (password, stored) {
        (Some(pw), _) => (server.username.clone(), pw.to_string()),
        (None, Some((su, sp))) => (
            if su.is_empty() {
                server.username.clone()
            } else {
                su
            },
            sp,
        ),
        (None, None) => (server.username.clone(), String::new()),
    };
    if u.is_empty() && p.is_empty() {
        None
    } else {
        let token = base64::engine::general_purpose::STANDARD.encode(format!("{u}:{p}"));
        Some(format!("Basic {token}"))
    }
}

pub fn browse_webdav(
    server: &NetworkServerConfig,
    rel_path: &str,
    password: Option<&str>,
) -> Result<Vec<NetworkEntry>, String> {
    let url = build_webdav_url(server, rel_path);
    let root_url = build_webdav_url(server, "");
    let propfind_body = r#"<?xml version="1.0" encoding="utf-8" ?>
<D:propfind xmlns:D="DAV:">
  <D:prop>
    <D:displayname/>
    <D:resourcetype/>
    <D:getcontentlength/>
  </D:prop>
</D:propfind>"#;

    let agent = ureq::AgentBuilder::new()
        .timeout(Duration::from_secs(8))
        .build();
    let mut req = agent
        .request("PROPFIND", &url)
        .set("Depth", "1")
        .set("Content-Type", "application/xml; charset=utf-8");
    let auth_val = webdav_auth_value(server, password);
    if let Some(auth) = auth_val.as_deref() {
        req = req.set("Authorization", auth);
    }
    let resp = req
        .send_string(propfind_body)
        .map_err(|e| format!("WebDAV PROPFIND failed: {e}"))?;
    let body = resp
        .into_string()
        .map_err(|e| format!("WebDAV read body failed: {e}"))?;

    let mut entries = parse_webdav_propfind_xml(&body, &url, &root_url);
    if let Some(auth) = auth_val {
        let header = format!("Authorization: {auth}");
        for entry in &mut entries {
            if !entry.is_dir {
                entry.http_headers.push(header.clone());
            }
        }
    }
    Ok(entries)
}

fn origin_of_url(url: &str) -> String {
    if let Some(scheme_end) = url.find("://") {
        let rest = &url[scheme_end + 3..];
        let host_end = rest.find('/').unwrap_or(rest.len());
        return url[..scheme_end + 3 + host_end].to_string();
    }
    String::new()
}

fn path_of_url(url: &str) -> String {
    if let Some(scheme_end) = url.find("://") {
        let rest = &url[scheme_end + 3..];
        if let Some(slash) = rest.find('/') {
            return rest[slash..].to_string();
        }
        return "/".to_string();
    }
    if url.starts_with('/') {
        url.to_string()
    } else {
        format!("/{url}")
    }
}

fn percent_decode_lossy(input: &str) -> String {
    let bytes = input.as_bytes();
    let mut out = Vec::with_capacity(bytes.len());
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] == b'%' && i + 2 < bytes.len() {
            if let Ok(hex) = std::str::from_utf8(&bytes[i + 1..i + 3]) {
                if let Ok(val) = u8::from_str_radix(hex, 16) {
                    out.push(val);
                    i += 3;
                    continue;
                }
            }
        }
        out.push(bytes[i]);
        i += 1;
    }
    String::from_utf8_lossy(&out).to_string()
}

fn xml_unescape(s: &str) -> String {
    s.replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
}

/// Extracts all occurrences of inner text inside `<prefix:tag ...>...</prefix:tag>` (ignoring namespace prefix).
fn extract_xml_blocks<'a>(xml: &'a str, local_tag: &str) -> Vec<&'a str> {
    let mut blocks = Vec::new();
    let lower = xml.to_ascii_lowercase();
    let target = local_tag.to_ascii_lowercase();
    let needle_close = format!("{target}>");
    let mut cursor = 0usize;
    while cursor < lower.len() {
        let Some(lt) = lower[cursor..].find('<').map(|p| cursor + p) else {
            break;
        };
        let rest = &lower[lt + 1..];
        if rest.starts_with('/') || rest.starts_with('?') || rest.starts_with('!') {
            cursor = lt + 1;
            continue;
        }
        let name_end = rest
            .find(|c: char| c.is_whitespace() || c == '>' || c == '/')
            .unwrap_or(rest.len());
        let full_name = &rest[..name_end];
        let local_name = full_name.rsplit(':').next().unwrap_or(full_name);
        if local_name != target {
            cursor = lt + 1;
            continue;
        }
        let Some(gt) = lower[lt..].find('>').map(|p| lt + p) else {
            break;
        };
        if lower[lt..gt].trim_end().ends_with('/') {
            blocks.push("");
            cursor = gt + 1;
            continue;
        }
        let content_start = gt + 1;
        // Find matching closing tag
        let mut search_from = content_start;
        let mut found_end = None;
        while let Some(c_pos) = lower[search_from..].find("</").map(|p| search_from + p) {
            let after_slash = &lower[c_pos + 2..];
            if let Some(close_gt) = after_slash.find('>') {
                let close_name = after_slash[..close_gt].trim();
                let close_local = close_name.rsplit(':').next().unwrap_or(close_name);
                if close_local == target || format!("{close_local}>") == needle_close {
                    found_end = Some((c_pos, c_pos + 2 + close_gt + 1));
                    break;
                }
                search_from = c_pos + 2 + close_gt + 1;
            } else {
                break;
            }
        }
        if let Some((end_inner, next_cur)) = found_end {
            blocks.push(&xml[content_start..end_inner]);
            cursor = next_cur;
        } else {
            cursor = gt + 1;
        }
    }
    blocks
}

fn has_xml_tag(xml: &str, local_tag: &str) -> bool {
    !extract_xml_blocks(xml, local_tag).is_empty()
}

pub fn parse_webdav_propfind_xml(
    xml: &str,
    request_url: &str,
    root_url: &str,
) -> Vec<NetworkEntry> {
    let origin = origin_of_url(request_url);
    let req_path_norm = path_of_url(request_url).trim_end_matches('/').to_string();
    let root_path_norm = path_of_url(root_url).trim_end_matches('/').to_string();
    let mut out = Vec::new();

    for block in extract_xml_blocks(xml, "response") {
        let Some(raw_href) = extract_xml_blocks(block, "href").into_iter().next() else {
            continue;
        };
        let href = xml_unescape(raw_href.trim());
        let resolved_url = if href.starts_with("http://") || href.starts_with("https://") {
            href.clone()
        } else if href.starts_with('/') {
            format!("{origin}{href}")
        } else {
            format!("{}/{href}", request_url.trim_end_matches('/'))
        };
        let item_path_norm = path_of_url(&resolved_url).trim_end_matches('/').to_string();
        if item_path_norm == req_path_norm {
            continue; // skip self container entry
        }
        let is_dir = has_xml_tag(block, "collection");
        let display = extract_xml_blocks(block, "displayname")
            .into_iter()
            .next()
            .map(|s| xml_unescape(s.trim()))
            .filter(|s| !s.is_empty())
            .unwrap_or_else(|| {
                let seg = item_path_norm.rsplit('/').next().unwrap_or("item");
                percent_decode_lossy(seg)
            });
        if display.starts_with('.') {
            continue;
        }
        if !is_dir && !is_video_name(&display) && !is_video_name(&item_path_norm) {
            continue;
        }
        let size_bytes = extract_xml_blocks(block, "getcontentlength")
            .into_iter()
            .next()
            .and_then(|s| s.trim().parse::<u64>().ok())
            .unwrap_or(0);

        let rel_path = item_path_norm
            .strip_prefix(&root_path_norm)
            .unwrap_or(&item_path_norm)
            .trim_start_matches('/')
            .to_string();
        let rel_decoded = percent_decode_lossy(&rel_path);
        out.push(NetworkEntry {
            name: display,
            path_or_id: rel_decoded,
            is_dir,
            size_bytes: if is_dir { 0 } else { size_bytes },
            stream_url: resolved_url,
            http_headers: Vec::new(),
        });
    }
    sort_network_entries(&mut out);
    out
}

// ---------------------------------------------------------------------------
// DLNA / UPnP (SSDP + ContentDirectory:1 SOAP Browse + DIDL-Lite XML)
// ---------------------------------------------------------------------------

pub fn parse_ssdp_response(raw: &str) -> Option<String> {
    let mut is_media_server = false;
    let mut location: Option<String> = None;
    for line in raw.lines() {
        let Some((k, v)) = line.split_once(':') else {
            continue;
        };
        let key = k.trim().to_ascii_lowercase();
        let val = v.trim();
        match key.as_str() {
            "location" => location = Some(val.to_string()),
            "st" | "nt" | "usn"
                if (val.contains("MediaServer") || val.contains("ContentDirectory")) =>
            {
                is_media_server = true;
            }
            _ => {}
        }
    }
    if is_media_server {
        location
    } else {
        None
    }
}

pub fn parse_upnp_device_xml(xml: &str, location_url: &str) -> Option<DiscoveredServer> {
    let name = extract_xml_blocks(xml, "friendlyName")
        .into_iter()
        .next()
        .map(|s| xml_unescape(s.trim()))
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| "DLNA Media Server".to_string());

    let origin = origin_of_url(location_url);
    let mut control_url = String::new();
    for svc in extract_xml_blocks(xml, "service") {
        let svc_type = extract_xml_blocks(svc, "serviceType")
            .into_iter()
            .next()
            .unwrap_or_default();
        if svc_type.contains("ContentDirectory") {
            if let Some(ctrl) = extract_xml_blocks(svc, "controlURL").into_iter().next() {
                let c = xml_unescape(ctrl.trim());
                control_url = if c.starts_with("http://") || c.starts_with("https://") {
                    c
                } else if c.starts_with('/') {
                    format!("{origin}{c}")
                } else {
                    format!(
                        "{}/{c}",
                        location_url
                            .rsplit_once('/')
                            .map(|(a, _)| a)
                            .unwrap_or(&origin)
                    )
                };
                break;
            }
        }
    }
    if control_url.is_empty() {
        return None;
    }

    let (host, port) = parse_host_port_from_url(location_url, 1900);
    Some(DiscoveredServer {
        name,
        protocol: NetworkProtocol::Dlna,
        host,
        port,
        share: control_url,
        use_tls: location_url.starts_with("https://"),
    })
}

fn parse_host_port_from_url(url: &str, fallback_port: u16) -> (String, u16) {
    let after_scheme = url.split_once("://").map(|(_, r)| r).unwrap_or(url);
    let authority = after_scheme.split('/').next().unwrap_or(after_scheme);
    if let Some((h, p)) = authority.rsplit_once(':') {
        if let Ok(port) = p.parse::<u16>() {
            return (h.to_string(), port);
        }
    }
    (authority.to_string(), fallback_port)
}

pub fn browse_dlna(
    server: &NetworkServerConfig,
    object_id: &str,
) -> Result<Vec<NetworkEntry>, String> {
    let control_url = if !server.share.trim().is_empty() {
        server.share.trim().to_string()
    } else {
        format!(
            "http://{}:{}/ctl/ContentDir",
            server.host.trim(),
            server.port
        )
    };
    let obj_id = if object_id.trim().is_empty() {
        "0"
    } else {
        object_id.trim()
    };
    let soap_env = format!(
        r#"<?xml version="1.0" encoding="utf-8"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
  <s:Body>
    <u:Browse xmlns:u="urn:schemas-upnp-org:service:ContentDirectory:1">
      <ObjectID>{obj_id}</ObjectID>
      <BrowseFlag>BrowseDirectChildren</BrowseFlag>
      <Filter>*</Filter>
      <StartingIndex>0</StartingIndex>
      <RequestedCount>500</RequestedCount>
      <SortCriteria></SortCriteria>
    </u:Browse>
  </s:Body>
</s:Envelope>"#
    );
    let agent = ureq::AgentBuilder::new()
        .timeout(Duration::from_secs(8))
        .build();
    let resp = agent
        .post(&control_url)
        .set("Content-Type", "text/xml; charset=\"utf-8\"")
        .set(
            "SOAPAction",
            "\"urn:schemas-upnp-org:service:ContentDirectory:1#Browse\"",
        )
        .send_string(&soap_env)
        .map_err(|e| format!("DLNA Browse failed: {e}"))?;
    let body = resp
        .into_string()
        .map_err(|e| format!("DLNA read body failed: {e}"))?;
    let result_raw = extract_xml_blocks(&body, "Result")
        .into_iter()
        .next()
        .unwrap_or(&body);
    let didl = xml_unescape(result_raw);
    Ok(parse_didl_lite_xml(&didl))
}

fn extract_attr(tag_open: &str, attr_name: &str) -> Option<String> {
    let needle = format!("{attr_name}=\"");
    if let Some(pos) = tag_open.find(&needle) {
        let rest = &tag_open[pos + needle.len()..];
        if let Some(end) = rest.find('"') {
            return Some(xml_unescape(&rest[..end]));
        }
    }
    let needle_sq = format!("{attr_name}='");
    if let Some(pos) = tag_open.find(&needle_sq) {
        let rest = &tag_open[pos + needle_sq.len()..];
        if let Some(end) = rest.find('\'') {
            return Some(xml_unescape(&rest[..end]));
        }
    }
    None
}

fn extract_open_tags_and_bodies<'a>(xml: &'a str, local_tag: &str) -> Vec<(&'a str, &'a str)> {
    let mut out = Vec::new();
    let lower = xml.to_ascii_lowercase();
    let target = local_tag.to_ascii_lowercase();
    let mut cursor = 0usize;
    while let Some(lt) = lower[cursor..].find('<').map(|p| cursor + p) {
        let rest = &lower[lt + 1..];
        let name_end = rest
            .find(|c: char| c.is_whitespace() || c == '>' || c == '/')
            .unwrap_or(rest.len());
        let local = rest[..name_end]
            .rsplit(':')
            .next()
            .unwrap_or(&rest[..name_end]);
        if local != target {
            cursor = lt + 1;
            continue;
        }
        let Some(gt) = lower[lt..].find('>').map(|p| lt + p) else {
            break;
        };
        let open_tag = &xml[lt..=gt];
        let close_needle = format!("</{target}>");
        if let Some(close_pos) = lower[gt + 1..].find(&close_needle).map(|p| gt + 1 + p) {
            out.push((open_tag, &xml[gt + 1..close_pos]));
            cursor = close_pos + close_needle.len();
        } else {
            cursor = gt + 1;
        }
    }
    out
}

pub fn parse_didl_lite_xml(didl_xml: &str) -> Vec<NetworkEntry> {
    let mut out = Vec::new();
    for (open_tag, inner) in extract_open_tags_and_bodies(didl_xml, "container") {
        let id = extract_attr(open_tag, "id").unwrap_or_default();
        let title = extract_xml_blocks(inner, "title")
            .into_iter()
            .next()
            .map(|s| xml_unescape(s.trim()))
            .filter(|s| !s.is_empty())
            .unwrap_or_else(|| format!("Folder {id}"));
        if id.is_empty() {
            continue;
        }
        out.push(NetworkEntry {
            name: title,
            path_or_id: id,
            is_dir: true,
            size_bytes: 0,
            stream_url: String::new(),
            http_headers: Vec::new(),
        });
    }
    for (_open_tag, inner) in extract_open_tags_and_bodies(didl_xml, "item") {
        let title = extract_xml_blocks(inner, "title")
            .into_iter()
            .next()
            .map(|s| xml_unescape(s.trim()))
            .filter(|s| !s.is_empty())
            .unwrap_or_else(|| "Video".to_string());
        let class_text = extract_xml_blocks(inner, "class")
            .into_iter()
            .next()
            .unwrap_or_default();
        let mut stream_url = String::new();
        let mut size_bytes = 0u64;
        for (res_open, res_body) in extract_open_tags_and_bodies(inner, "res") {
            let proto_info = extract_attr(res_open, "protocolInfo").unwrap_or_default();
            let candidate = xml_unescape(res_body.trim());
            if candidate.starts_with("http://") || candidate.starts_with("https://") {
                let is_video_proto = proto_info.contains("video/")
                    || class_text.contains("videoItem")
                    || is_video_name(&title)
                    || is_video_name(&candidate);
                if stream_url.is_empty() || is_video_proto {
                    stream_url = candidate;
                    size_bytes = extract_attr(res_open, "size")
                        .and_then(|s| s.parse::<u64>().ok())
                        .unwrap_or(0);
                    if is_video_proto {
                        break;
                    }
                }
            }
        }
        if stream_url.is_empty() {
            continue;
        }
        if !class_text.is_empty() && !class_text.contains("video") && !is_video_name(&stream_url) {
            continue;
        }
        out.push(NetworkEntry {
            name: title,
            path_or_id: stream_url.clone(),
            is_dir: false,
            size_bytes,
            stream_url,
            http_headers: Vec::new(),
        });
    }
    sort_network_entries(&mut out);
    out
}

// ---------------------------------------------------------------------------
// LAN Discovery: SSDP (DLNA) + mDNS/DNS-SD (_smb._tcp, _webdav._tcp)
// ---------------------------------------------------------------------------

fn encode_dns_name(name: &str) -> Vec<u8> {
    let mut buf = Vec::new();
    for label in name.split('.').filter(|s| !s.is_empty()) {
        buf.push(label.len() as u8);
        buf.extend_from_slice(label.as_bytes());
    }
    buf.push(0);
    buf
}

fn build_mdns_ptr_query(service: &str) -> Vec<u8> {
    let mut pkt = vec![
        0x00, 0x00, // Transaction ID
        0x00, 0x00, // Flags (standard query)
        0x00, 0x01, // Questions: 1
        0x00, 0x00, // Answer RRs
        0x00, 0x00, // Authority RRs
        0x00, 0x00, // Additional RRs
    ];
    pkt.extend_from_slice(&encode_dns_name(service));
    pkt.extend_from_slice(&[0x00, 0x0C, 0x00, 0x01]); // TYPE=PTR(12), CLASS=IN(1)
    pkt
}

fn read_dns_name(pkt: &[u8], offset: &mut usize) -> Option<String> {
    let mut labels = Vec::new();
    let mut pos = *offset;
    let mut jumped = false;
    let mut jumps = 0usize;
    loop {
        if pos >= pkt.len() || jumps > 16 {
            return None;
        }
        let len = pkt[pos];
        if len == 0 {
            if !jumped {
                *offset = pos + 1;
            }
            break;
        }
        if (len & 0xC0) == 0xC0 {
            if pos + 1 >= pkt.len() {
                return None;
            }
            let ptr = (((len & 0x3F) as usize) << 8) | (pkt[pos + 1] as usize);
            if !jumped {
                *offset = pos + 2;
            }
            pos = ptr;
            jumped = true;
            jumps += 1;
        } else {
            let l = len as usize;
            if pos + 1 + l > pkt.len() {
                return None;
            }
            labels.push(String::from_utf8_lossy(&pkt[pos + 1..pos + 1 + l]).to_string());
            pos += 1 + l;
            if !jumped {
                *offset = pos;
            }
        }
    }
    Some(labels.join("."))
}

pub fn parse_mdns_response(pkt: &[u8]) -> Vec<DiscoveredServer> {
    if pkt.len() < 12 {
        return Vec::new();
    }
    let qdcount = u16::from_be_bytes([pkt[4], pkt[5]]) as usize;
    let total_rr = u16::from_be_bytes([pkt[6], pkt[7]]) as usize
        + u16::from_be_bytes([pkt[8], pkt[9]]) as usize
        + u16::from_be_bytes([pkt[10], pkt[11]]) as usize;

    let mut pos = 12usize;
    for _ in 0..qdcount {
        if read_dns_name(pkt, &mut pos).is_none() || pos + 4 > pkt.len() {
            return Vec::new();
        }
        pos += 4;
    }

    let mut ptr_records: Vec<(String, String)> = Vec::new();
    let mut srv_records: HashMap<String, (u16, String)> = HashMap::new();
    let mut a_records: HashMap<String, Ipv4Addr> = HashMap::new();

    for _ in 0..total_rr {
        let Some(name) = read_dns_name(pkt, &mut pos) else {
            break;
        };
        if pos + 10 > pkt.len() {
            break;
        }
        let rtype = u16::from_be_bytes([pkt[pos], pkt[pos + 1]]);
        let rdlen = u16::from_be_bytes([pkt[pos + 8], pkt[pos + 9]]) as usize;
        pos += 10;
        if pos + rdlen > pkt.len() {
            break;
        }
        let rdata_start = pos;
        match rtype {
            12 => {
                // PTR
                let mut rpos = rdata_start;
                if let Some(instance) = read_dns_name(pkt, &mut rpos) {
                    ptr_records.push((name.to_ascii_lowercase(), instance));
                }
            }
            33 if rdlen >= 6 => {
                // SRV
                let port = u16::from_be_bytes([pkt[rdata_start + 4], pkt[rdata_start + 5]]);
                let mut rpos = rdata_start + 6;
                if let Some(target) = read_dns_name(pkt, &mut rpos) {
                    srv_records.insert(name.to_ascii_lowercase(), (port, target));
                }
            }
            1 if rdlen == 4 => {
                // A
                let ip = Ipv4Addr::new(
                    pkt[rdata_start],
                    pkt[rdata_start + 1],
                    pkt[rdata_start + 2],
                    pkt[rdata_start + 3],
                );
                a_records.insert(name.to_ascii_lowercase(), ip);
            }
            _ => {}
        }
        pos += rdlen;
    }

    let mut discovered = Vec::new();
    for (svc_type, instance) in ptr_records {
        let (proto, tls) = if svc_type.starts_with("_smb._tcp") {
            (NetworkProtocol::Smb, false)
        } else if svc_type.starts_with("_webdavs._tcp") {
            (NetworkProtocol::WebDav, true)
        } else if svc_type.starts_with("_webdav._tcp") {
            (NetworkProtocol::WebDav, false)
        } else {
            continue;
        };

        let key = instance.to_ascii_lowercase();
        let (port, target) = srv_records
            .get(&key)
            .cloned()
            .unwrap_or_else(|| (proto.default_port(tls), instance.clone()));
        let host = a_records
            .get(&target.to_ascii_lowercase())
            .map(|ip| ip.to_string())
            .unwrap_or_else(|| target.trim_end_matches('.').to_string());
        let friendly = instance.split("._").next().unwrap_or(&instance).to_string();
        discovered.push(DiscoveredServer {
            name: friendly,
            protocol: proto,
            host,
            port,
            share: String::new(),
            use_tls: tls,
        });
    }
    discovered
}

pub fn discover_lan_servers(timeout: Duration) -> Vec<DiscoveredServer> {
    let mut results = Vec::new();
    let mut seen: HashSet<(NetworkProtocol, String, u16)> = HashSet::new();

    // 1) SSDP UDP M-SEARCH for UPnP/DLNA MediaServer:1
    if let Ok(sock) = UdpSocket::bind("0.0.0.0:0") {
        let _ = sock.set_read_timeout(Some(Duration::from_millis(200)));
        let ssdp_addr = SocketAddrV4::new(Ipv4Addr::new(239, 255, 255, 250), 1900);
        let msg = concat!(
            "M-SEARCH * HTTP/1.1\r\n",
            "HOST: 239.255.255.250:1900\r\n",
            "MAN: \"ssdp:discover\"\r\n",
            "MX: 2\r\n",
            "ST: urn:schemas-upnp-org:device:MediaServer:1\r\n\r\n"
        );
        let _ = sock.send_to(msg.as_bytes(), ssdp_addr);
        let mut locations = HashSet::new();
        let mut buf = [0u8; 4096];
        let deadline = Instant::now() + (timeout / 2);
        while Instant::now() < deadline {
            match sock.recv_from(&mut buf) {
                Ok((n, _)) => {
                    let text = String::from_utf8_lossy(&buf[..n]);
                    if let Some(loc) = parse_ssdp_response(&text) {
                        locations.insert(loc);
                    }
                }
                Err(_) => break,
            }
        }
        let agent = ureq::AgentBuilder::new()
            .timeout(Duration::from_secs(3))
            .build();
        for loc in locations {
            if let Ok(resp) = agent.get(&loc).call() {
                if let Ok(xml) = resp.into_string() {
                    if let Some(srv) = parse_upnp_device_xml(&xml, &loc) {
                        if seen.insert((srv.protocol, srv.host.clone(), srv.port)) {
                            results.push(srv);
                        }
                    }
                }
            }
        }
    }

    // 2) mDNS UDP DNS-SD queries for SMB and WebDAV
    if let Ok(sock) = UdpSocket::bind("0.0.0.0:0") {
        let _ = sock.set_read_timeout(Some(Duration::from_millis(200)));
        let mdns_addr = SocketAddrV4::new(Ipv4Addr::new(224, 0, 0, 251), 5353);
        for svc in [
            "_smb._tcp.local",
            "_webdav._tcp.local",
            "_webdavs._tcp.local",
        ] {
            let query = build_mdns_ptr_query(svc);
            let _ = sock.send_to(&query, mdns_addr);
        }
        let mut buf = [0u8; 4096];
        let deadline = Instant::now() + (timeout / 2);
        while Instant::now() < deadline {
            match sock.recv_from(&mut buf) {
                Ok((n, addr)) => {
                    for mut srv in parse_mdns_response(&buf[..n]) {
                        if srv.host.is_empty() {
                            srv.host = addr.ip().to_string();
                        }
                        if seen.insert((srv.protocol, srv.host.clone(), srv.port)) {
                            results.push(srv);
                        }
                    }
                }
                Err(_) => break,
            }
        }
    }

    results
}

pub fn browse_server(
    server: &NetworkServerConfig,
    rel_or_id: &str,
) -> Result<Vec<NetworkEntry>, String> {
    match server.protocol {
        NetworkProtocol::Smb => browse_smb(server, rel_or_id, None),
        NetworkProtocol::WebDav => browse_webdav(server, rel_or_id, None),
        NetworkProtocol::Dlna => browse_dlna(server, rel_or_id),
    }
}

fn sort_network_entries(entries: &mut [NetworkEntry]) {
    entries.sort_by(|a, b| {
        b.is_dir.cmp(&a.is_dir).then_with(|| {
            a.name
                .to_ascii_lowercase()
                .cmp(&b.name.to_ascii_lowercase())
        })
    });
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn credential_manager_roundtrip_and_no_plaintext_in_config() {
        let id = format!("test_roundtrip_{}", std::process::id());
        let cfg = NetworkServerConfig {
            id: id.clone(),
            name: "Studio NAS".to_string(),
            protocol: NetworkProtocol::WebDav,
            host: "nas.local".to_string(),
            port: 8443,
            share: "videos".to_string(),
            use_tls: true,
            username: "gxuser".to_string(),
        };
        let secret = "Super$ecretPass99!";
        let json = serde_json::to_string(&cfg).expect("serialize");
        assert!(!json.contains(secret));

        #[cfg(windows)]
        {
            store_credential(&id, "gxuser", secret).expect("store cred");
            let loaded = load_credential(&id).expect("load cred");
            assert_eq!(loaded.0, "gxuser");
            assert_eq!(loaded.1, secret);
            delete_credential(&id);
            assert!(load_credential(&id).is_none());
        }
    }

    #[test]
    fn webdav_propfind_parser_extracts_dirs_and_video_streams() {
        let xml = r#"<?xml version="1.0" encoding="utf-8"?>
<d:multistatus xmlns:d="DAV:">
  <d:response>
    <d:href>/media/</d:href>
    <d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop></d:propstat>
  </d:response>
  <d:response>
    <d:href>/media/Sci%20Fi/</d:href>
    <d:propstat><d:prop><d:displayname>Sci Fi</d:displayname><d:resourcetype><d:collection/></d:resourcetype></d:prop></d:propstat>
  </d:response>
  <d:response>
    <d:href>/media/demo%20clip.mkv</d:href>
    <d:propstat><d:prop><d:getcontentlength>4096</d:getcontentlength><d:resourcetype/></d:prop></d:propstat>
  </d:response>
  <d:response>
    <d:href>/media/notes.txt</d:href>
    <d:propstat><d:prop><d:getcontentlength>42</d:getcontentlength><d:resourcetype/></d:prop></d:propstat>
  </d:response>
</d:multistatus>"#;

        let parsed = parse_webdav_propfind_xml(
            xml,
            "https://nas.local:8443/media/",
            "https://nas.local:8443/media",
        );
        assert_eq!(parsed.len(), 2);
        assert!(parsed[0].is_dir);
        assert_eq!(parsed[0].name, "Sci Fi");
        assert_eq!(parsed[0].path_or_id, "Sci Fi");
        assert!(!parsed[1].is_dir);
        assert_eq!(parsed[1].name, "demo clip.mkv");
        assert_eq!(parsed[1].size_bytes, 4096);
        assert_eq!(
            parsed[1].stream_url,
            "https://nas.local:8443/media/demo%20clip.mkv"
        );
    }

    #[test]
    fn dlna_ssdp_device_and_didl_lite_parsers_work() {
        let ssdp = "HTTP/1.1 200 OK\r\nLOCATION: http://192.168.1.50:8200/rootDesc.xml\r\nST: urn:schemas-upnp-org:device:MediaServer:1\r\n\r\n";
        let loc = parse_ssdp_response(ssdp).expect("ssdp loc");
        assert_eq!(loc, "http://192.168.1.50:8200/rootDesc.xml");

        let dev_xml = r#"<root><device>
            <friendlyName>Living Room DLNA</friendlyName>
            <serviceList><service>
                <serviceType>urn:schemas-upnp-org:service:ContentDirectory:1</serviceType>
                <controlURL>/ctl/ContentDir</controlURL>
            </service></serviceList>
        </device></root>"#;
        let srv = parse_upnp_device_xml(dev_xml, &loc).expect("dlna server");
        assert_eq!(srv.name, "Living Room DLNA");
        assert_eq!(srv.protocol, NetworkProtocol::Dlna);
        assert_eq!(srv.host, "192.168.1.50");
        assert_eq!(srv.port, 8200);
        assert_eq!(srv.share, "http://192.168.1.50:8200/ctl/ContentDir");

        let didl = r#"<DIDL-Lite>
            <container id="64$1" parentID="0"><dc:title>Movies</dc:title></container>
            <item id="101" parentID="0">
                <dc:title>Dune Trailer</dc:title>
                <upnp:class>object.item.videoItem</upnp:class>
                <res protocolInfo="http-get:*:video/mp4:*" size="1048576">http://192.168.1.50:8200/MediaItems/101.mp4</res>
            </item>
            <item id="102" parentID="0">
                <dc:title>Track 1</dc:title>
                <upnp:class>object.item.audioItem</upnp:class>
                <res protocolInfo="http-get:*:audio/mpeg:*" size="9000">http://192.168.1.50:8200/MediaItems/102.mp3</res>
            </item>
        </DIDL-Lite>"#;
        let entries = parse_didl_lite_xml(didl);
        assert_eq!(entries.len(), 2);
        assert!(entries[0].is_dir);
        assert_eq!(entries[0].path_or_id, "64$1");
        assert!(!entries[1].is_dir);
        assert_eq!(entries[1].name, "Dune Trailer");
        assert_eq!(entries[1].size_bytes, 1_048_576);
        assert_eq!(
            entries[1].stream_url,
            "http://192.168.1.50:8200/MediaItems/101.mp4"
        );
    }

    #[test]
    fn mdns_wire_response_parser_extracts_smb_and_webdav() {
        // Synthetic mDNS response with 2 answers (PTR + SRV + A)
        let mut pkt = vec![
            0x00, 0x00, 0x84, 0x00, // Response
            0x00, 0x00, // QDCOUNT=0
            0x00, 0x03, // ANCOUNT=3
            0x00, 0x00, 0x00, 0x00,
        ];
        // RR1: _smb._tcp.local PTR HomeNas._smb._tcp.local
        pkt.extend_from_slice(&encode_dns_name("_smb._tcp.local"));
        pkt.extend_from_slice(&[0x00, 0x0C, 0x00, 0x01, 0, 0, 0, 120]);
        let inst = encode_dns_name("HomeNas._smb._tcp.local");
        pkt.extend_from_slice(&(inst.len() as u16).to_be_bytes());
        pkt.extend_from_slice(&inst);

        // RR2: HomeNas._smb._tcp.local SRV port 445 -> homenas.local
        pkt.extend_from_slice(&encode_dns_name("HomeNas._smb._tcp.local"));
        pkt.extend_from_slice(&[0x00, 0x21, 0x00, 0x01, 0, 0, 0, 120]);
        let target = encode_dns_name("homenas.local");
        pkt.extend_from_slice(&((6 + target.len()) as u16).to_be_bytes());
        pkt.extend_from_slice(&[0, 0, 0, 0, 0x01, 0xBD]); // prio=0, weight=0, port=445
        pkt.extend_from_slice(&target);

        // RR3: homenas.local A 192.168.1.77
        pkt.extend_from_slice(&encode_dns_name("homenas.local"));
        pkt.extend_from_slice(&[0x00, 0x01, 0x00, 0x01, 0, 0, 0, 120]);
        pkt.extend_from_slice(&[0x00, 0x04, 192, 168, 1, 77]);

        let list = parse_mdns_response(&pkt);
        assert_eq!(list.len(), 1);
        assert_eq!(list[0].protocol, NetworkProtocol::Smb);
        assert_eq!(list[0].name, "HomeNas");
        assert_eq!(list[0].host, "192.168.1.77");
        assert_eq!(list[0].port, 445);
    }
}
