//! Embedded Edge WebView2 Browser + Live Network & DOM Asset Sniffer (Windows)
//! Captures videos, images, audio, documents, archives, and any downloadable files
//! directly inside the Link Downloader page.

use crate::link_downloader::{
    classify_asset_kind_from_url, looks_like_http_url, url_ext_lower, DetectedAsset, MediaAssetKind,
};

#[derive(Clone, Debug)]
pub enum BrowserEvent {
    Ready,
    InitError(String),
    NavStarted(String),
    NavCompleted {
        url: String,
        title: String,
        can_go_back: bool,
        can_go_forward: bool,
    },
    TitleChanged(String),
    UrlChanged(String),
    AssetCaptured(DetectedAsset),
    AssetsBatch(Vec<DetectedAsset>),
    DownloadRequested {
        url: String,
        filename: String,
    },
    CookiesFetched {
        url: String,
        cookie_header: String,
    },
}

/// Shared JS DOM + performance resource scanner that extracts all videos, images,
/// audio, and downloadable files from the currently rendered page.
pub const BROWSER_INIT_SNIFFER_JS: &str = r#"
(function() {
  if (window.__gxSnifferInstalled) return;
  window.__gxSnifferInstalled = true;

  function postAssets(items) {
    if (!items || !items.length) return;
    try {
      window.chrome.webview.postMessage(JSON.stringify({ type: 'gx_assets', items: items }));
    } catch (_) {}
  }

  function inferKind(u) {
    if (!u || typeof u !== 'string') return null;
    var low = u.split('?')[0].split('#')[0].toLowerCase();
    if (/\.(mp4|mkv|webm|mov|m4v|avi|flv|ts|m3u8|mpd|3gp|ogv)$/.test(low)) return 'video';
    if (/\.(jpg|jpeg|png|webp|gif|avif|svg|bmp|ico|heic|tiff|jfif)$/.test(low)) return 'image';
    if (/\.(mp3|m4a|aac|opus|ogg|flac|wav|weba)$/.test(low)) return 'audio';
    if (/\.(pdf|zip|rar|7z|tar|gz|bz2|xz|tgz|apk|exe|msi|dmg|doc|docx|xls|xlsx|ppt|pptx|csv|json|xml|txt|epub|srt|vtt|torrent)$/.test(low)) return 'file';
    return null;
  }

  function absUrl(u) {
    try { return new URL(u, location.href).href; } catch (_) { return u; }
  }

  function scanNow() {
    var out = [];
    var seen = Object.create(null);
    function add(kind, url, title, w, h, src) {
      if (!url || typeof url !== 'string') return;
      var abs = absUrl(url);
      if (!/^https?:\/\//i.test(abs)) return;
      if (seen[abs]) return;
      seen[abs] = true;
      out.push({
        kind: kind,
        url: abs,
        title: (title || '').trim().slice(0, 140),
        width: w || 0,
        height: h || 0,
        source: src || 'DOM'
      });
    }

    document.querySelectorAll('video').forEach(function(v) {
      var u = v.currentSrc || v.src;
      if (u) add('video', u, document.title, v.videoWidth, v.videoHeight, 'DOM <video>');
      if (v.poster) add('image', v.poster, 'Video Poster', 0, 0, 'Video Poster');
      v.querySelectorAll('source').forEach(function(s) {
        if (s.src) add('video', s.src, document.title, v.videoWidth, v.videoHeight, 'DOM <source>');
      });
    });

    document.querySelectorAll('audio').forEach(function(a) {
      var u = a.currentSrc || a.src;
      if (u) add('audio', u, document.title, 0, 0, 'DOM <audio>');
      a.querySelectorAll('source').forEach(function(s) {
        if (s.src) add('audio', s.src, document.title, 0, 0, 'DOM <source>');
      });
    });

    document.querySelectorAll('img').forEach(function(img) {
      var w = img.naturalWidth || img.width || 0;
      var h = img.naturalHeight || img.height || 0;
      if ((w > 0 && w < 16) || (h > 0 && h < 16)) return;
      var u = img.currentSrc || img.src || img.getAttribute('data-src') || img.getAttribute('data-original');
      if (u) add('image', u, img.alt || img.title || '', w, h, 'DOM <img>');
    });

    document.querySelectorAll('picture source[srcset]').forEach(function(s) {
      var ss = (s.getAttribute('srcset') || '').split(',');
      var last = ss[ss.length - 1];
      if (last) {
        var u = last.trim().split(/\s+/)[0];
        if (u) add('image', u, '', 0, 0, 'DOM <picture>');
      }
    });

    document.querySelectorAll('a[href]').forEach(function(a) {
      var href = a.getAttribute('href');
      if (!href) return;
      var abs = absUrl(href);
      var k = inferKind(abs) || (a.hasAttribute('download') ? 'file' : null);
      if (k) {
        add(k, abs, a.getAttribute('download') || a.textContent || a.title || '', 0, 0, 'DOM Link');
      }
    });

    try {
      var allEls = document.querySelectorAll('[style*="background"]');
      for (var i = 0; i < Math.min(allEls.length, 80); i++) {
        var bg = getComputedStyle(allEls[i]).backgroundImage;
        if (bg && bg !== 'none') {
          var m = bg.match(/url\(["']?(https?:[^"')]+)["']?\)/i);
          if (m && m[1]) add('image', m[1], '', 0, 0, 'CSS');
        }
      }
    } catch (_) {}

    try {
      performance.getEntriesByType('resource').forEach(function(r) {
        var k = inferKind(r.name);
        if (k) add(k, r.name, '', 0, 0, 'Resource');
      });
    } catch (_) {}

    if (out.length) postAssets(out.slice(0, 400));
  }

  window.__gxScanPage = scanNow;

  var origFetch = window.fetch;
  if (origFetch) {
    window.fetch = function(input) {
      try {
        var u = typeof input === 'string' ? input : (input && input.url);
        var k = inferKind(u);
        if (k) postAssets([{ kind: k, url: absUrl(u), title: '', width: 0, height: 0, source: 'fetch' }]);
      } catch (_) {}
      return origFetch.apply(this, arguments);
    };
  }

  var origOpen = XMLHttpRequest.prototype.open;
  XMLHttpRequest.prototype.open = function(method, url) {
    try {
      var k = inferKind(url);
      if (k) postAssets([{ kind: k, url: absUrl(url), title: '', width: 0, height: 0, source: 'XHR' }]);
    } catch (_) {}
    return origOpen.apply(this, arguments);
  };
})();
"#;

pub const BROWSER_SCAN_NOW_JS: &str = r#"if (window.__gxScanPage) { window.__gxScanPage(); }"#;

pub fn normalize_browser_input(raw: &str) -> String {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return "https://duckduckgo.com".to_string();
    }
    let low = trimmed.to_ascii_lowercase();
    if low.starts_with("http://") || low.starts_with("https://") {
        return trimmed.to_string();
    }
    if !trimmed.chars().any(char::is_whitespace) && trimmed.contains('.') {
        return format!("https://{trimmed}");
    }
    let encoded: String = trimmed
        .bytes()
        .map(|b| match b {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' | b'~' => {
                (b as char).to_string()
            }
            b' ' => "+".to_string(),
            _ => format!("%{b:02X}"),
        })
        .collect();
    format!("https://duckduckgo.com/?q={encoded}")
}

pub fn parse_sniffer_message_json(raw_json: &str, page_url: &str) -> Vec<DetectedAsset> {
    let Ok(val) = serde_json::from_str::<serde_json::Value>(raw_json) else {
        return Vec::new();
    };
    let Some(items) = val.get("items").and_then(|v| v.as_array()) else {
        return Vec::new();
    };
    let mut out = Vec::with_capacity(items.len());
    for (idx, item) in items.iter().enumerate() {
        let Some(url) = item.get("url").and_then(|v| v.as_str()) else {
            continue;
        };
        if !looks_like_http_url(url) {
            continue;
        }
        let kind = match item.get("kind").and_then(|v| v.as_str()) {
            Some("video") => MediaAssetKind::Video,
            Some("image") => MediaAssetKind::Image,
            Some("audio") => MediaAssetKind::Audio,
            Some("file") => MediaAssetKind::File,
            _ => match classify_asset_kind_from_url(url, None) {
                Some(k) => k,
                None => continue,
            },
        };
        let ext = {
            let e = url_ext_lower(url);
            if !e.is_empty() {
                e
            } else {
                match kind {
                    MediaAssetKind::Video => "mp4".into(),
                    MediaAssetKind::Image => "jpg".into(),
                    MediaAssetKind::Audio => "mp3".into(),
                    MediaAssetKind::File => "bin".into(),
                }
            }
        };
        let title_raw = item
            .get("title")
            .and_then(|v| v.as_str())
            .unwrap_or("")
            .trim();
        let title = if !title_raw.is_empty() {
            title_raw.to_string()
        } else {
            url.rsplit('/')
                .next()
                .and_then(|s| s.split(['?', '#']).next())
                .filter(|s| !s.is_empty())
                .unwrap_or(kind.label())
                .to_string()
        };
        let w = item
            .get("width")
            .and_then(|v| v.as_u64())
            .filter(|&n| n > 0)
            .map(|n| n as u32);
        let h = item
            .get("height")
            .and_then(|v| v.as_u64())
            .filter(|&n| n > 0)
            .map(|n| n as u32);
        let source = item
            .get("source")
            .and_then(|v| v.as_str())
            .unwrap_or("Browser")
            .to_string();
        let mut headers = Vec::new();
        if looks_like_http_url(page_url) {
            headers.push(format!("Referer: {page_url}"));
        }
        out.push(DetectedAsset {
            id: format!("br_{idx}_{}", url.len()),
            kind,
            title,
            url: url.to_string(),
            ext,
            mime_type: None,
            size_bytes: None,
            width: w,
            height: h,
            thumbnail_url: if kind == MediaAssetKind::Image {
                Some(url.to_string())
            } else {
                None
            },
            source,
            http_headers: headers,
            selected: true,
        });
    }
    out
}

#[cfg(windows)]
mod imp {
    use super::*;
    use std::path::PathBuf;
    use std::sync::mpsc;
    use webview2_com::Microsoft::Web::WebView2::Win32::*;
    use webview2_com::{
        take_pwstr, CoTaskMemPWSTR, CreateCoreWebView2ControllerCompletedHandler,
        CreateCoreWebView2EnvironmentCompletedHandler, DocumentTitleChangedEventHandler,
        DownloadStartingEventHandler, ExecuteScriptCompletedHandler, GetCookiesCompletedHandler,
        NavigationCompletedEventHandler, NavigationStartingEventHandler,
        NewWindowRequestedEventHandler, SourceChangedEventHandler, WebMessageReceivedEventHandler,
        WebResourceResponseReceivedEventHandler,
    };
    use windows_wv2::core::{Interface, BOOL, PCWSTR, PWSTR};
    use windows_wv2::Win32::Foundation::{HWND, RECT};
    use windows_wv2::Win32::UI::WindowsAndMessaging::{
        CreateWindowExW, DestroyWindow, GetWindowLongW, MoveWindow, SetWindowLongW, ShowWindow,
        GWL_STYLE, SW_HIDE, SW_SHOWNA, WS_CHILD, WS_CLIPCHILDREN, WS_CLIPSIBLINGS,
    };

    pub struct DesktopBrowser {
        parent_hwnd: isize,
        host_hwnd: Option<HWND>,
        controller: Option<ICoreWebView2Controller>,
        webview: Option<ICoreWebView2>,
        tx: mpsc::Sender<BrowserEvent>,
        rx: mpsc::Receiver<BrowserEvent>,
        pending_url: Option<String>,
        init_started: bool,
        init_done: bool,
        visible: bool,
        last_bounds: (i32, i32, i32, i32),
        pub current_url: String,
        pub current_title: String,
        pub can_go_back: bool,
        pub can_go_forward: bool,
        pub is_loading: bool,
        pub init_error: Option<String>,
        egui_ctx: Option<eframe::egui::Context>,
    }

    impl DesktopBrowser {
        pub fn new() -> Self {
            let (tx, rx) = mpsc::channel();
            Self {
                parent_hwnd: 0,
                host_hwnd: None,
                controller: None,
                webview: None,
                tx,
                rx,
                pending_url: None,
                init_started: false,
                init_done: false,
                visible: false,
                last_bounds: (0, 0, 0, 0),
                current_url: "https://duckduckgo.com".to_string(),
                current_title: String::new(),
                can_go_back: false,
                can_go_forward: false,
                is_loading: false,
                init_error: None,
                egui_ctx: None,
            }
        }

        pub fn attach_parent(&mut self, hwnd_raw: isize, ctx: eframe::egui::Context) {
            self.parent_hwnd = hwnd_raw;
            self.egui_ctx = Some(ctx);
        }

        pub fn navigate(&mut self, raw: &str) {
            let url = normalize_browser_input(raw);
            self.current_url = url.clone();
            if let Some(wv) = &self.webview {
                let wide = CoTaskMemPWSTR::from(url.as_str());
                let _ = unsafe { wv.Navigate(*wide.as_ref().as_pcwstr()) };
            } else {
                self.pending_url = Some(url);
            }
        }

        pub fn go_back(&self) {
            if let Some(wv) = &self.webview {
                let _ = unsafe { wv.GoBack() };
            }
        }

        pub fn go_forward(&self) {
            if let Some(wv) = &self.webview {
                let _ = unsafe { wv.GoForward() };
            }
        }

        pub fn reload(&self) {
            if let Some(wv) = &self.webview {
                let _ = unsafe { wv.Reload() };
            }
        }

        pub fn stop(&self) {
            if let Some(wv) = &self.webview {
                let _ = unsafe { wv.Stop() };
            }
        }

        pub fn scan_page(&self) {
            if let Some(wv) = &self.webview {
                let js = CoTaskMemPWSTR::from(BROWSER_SCAN_NOW_JS);
                let handler = ExecuteScriptCompletedHandler::create(Box::new(|_, _| Ok(())));
                let _ = unsafe { wv.ExecuteScript(*js.as_ref().as_pcwstr(), &handler) };
            }
        }

        pub fn request_cookies(&self, url: &str) {
            let Some(wv) = &self.webview else { return };
            let Ok(wv2) = wv.cast::<ICoreWebView2_2>() else {
                return;
            };
            let Ok(cm) = (unsafe { wv2.CookieManager() }) else {
                return;
            };
            let tx = self.tx.clone();
            let ctx = self.egui_ctx.clone();
            let target_url = url.to_string();
            let url_w = CoTaskMemPWSTR::from(url);
            let handler = GetCookiesCompletedHandler::create(Box::new(move |res, list| {
                if res.is_ok() {
                    if let Some(list) = list {
                        let mut count = 0u32;
                        if unsafe { list.Count(&mut count) }.is_ok() && count > 0 {
                            let mut parts = Vec::with_capacity(count as usize);
                            for i in 0..count {
                                if let Ok(c) = unsafe { list.GetValueAtIndex(i) } {
                                    let mut n = PWSTR::null();
                                    let mut v = PWSTR::null();
                                    if unsafe { c.Name(&mut n) }.is_ok()
                                        && unsafe { c.Value(&mut v) }.is_ok()
                                    {
                                        let name = take_pwstr(n);
                                        let val = take_pwstr(v);
                                        if !name.is_empty() {
                                            parts.push(format!("{name}={val}"));
                                        }
                                    }
                                }
                            }
                            if !parts.is_empty() {
                                let _ = tx.send(BrowserEvent::CookiesFetched {
                                    url: target_url,
                                    cookie_header: parts.join("; "),
                                });
                                if let Some(c) = ctx {
                                    c.request_repaint();
                                }
                            }
                        }
                    }
                }
                Ok(())
            }));
            let _ = unsafe { cm.GetCookies(*url_w.as_ref().as_pcwstr(), &handler) };
        }

        pub fn set_visible_and_bounds(&mut self, show: bool, x: i32, y: i32, w: i32, h: i32) {
            if show && !self.init_started && self.parent_hwnd != 0 {
                self.start_init(x, y, w.max(64), h.max(64));
            }
            if let Some(host) = self.host_hwnd {
                if show {
                    let bounds = (x, y, w.max(64), h.max(64));
                    if bounds != self.last_bounds {
                        self.last_bounds = bounds;
                        unsafe {
                            let _ = MoveWindow(host, bounds.0, bounds.1, bounds.2, bounds.3, true);
                        }
                        if let Some(ctrl) = &self.controller {
                            let _ = unsafe {
                                ctrl.SetBounds(RECT {
                                    left: 0,
                                    top: 0,
                                    right: bounds.2,
                                    bottom: bounds.3,
                                })
                            };
                        }
                    }
                    if !self.visible {
                        self.visible = true;
                        unsafe {
                            let _ = ShowWindow(host, SW_SHOWNA);
                        }
                        if let Some(ctrl) = &self.controller {
                            let _ = unsafe { ctrl.SetIsVisible(true) };
                        }
                    }
                } else if self.visible {
                    self.visible = false;
                    if let Some(ctrl) = &self.controller {
                        let _ = unsafe { ctrl.SetIsVisible(false) };
                    }
                    unsafe {
                        let _ = ShowWindow(host, SW_HIDE);
                    }
                }
            }
        }

        pub fn hide(&mut self) {
            self.set_visible_and_bounds(false, 0, 0, 0, 0);
        }

        pub fn poll_events(&mut self) -> Vec<BrowserEvent> {
            let mut out = Vec::new();
            while let Ok(ev) = self.rx.try_recv() {
                match &ev {
                    BrowserEvent::Ready => {
                        self.init_done = true;
                    }
                    BrowserEvent::InitError(e) => {
                        self.init_error = Some(e.clone());
                    }
                    BrowserEvent::NavStarted(u) => {
                        self.is_loading = true;
                        self.current_url = u.clone();
                    }
                    BrowserEvent::NavCompleted {
                        url,
                        title,
                        can_go_back,
                        can_go_forward,
                    } => {
                        self.is_loading = false;
                        if !url.is_empty() {
                            self.current_url = url.clone();
                        }
                        if !title.is_empty() {
                            self.current_title = title.clone();
                        }
                        self.can_go_back = *can_go_back;
                        self.can_go_forward = *can_go_forward;
                    }
                    BrowserEvent::TitleChanged(t) => {
                        if !t.is_empty() {
                            self.current_title = t.clone();
                        }
                    }
                    BrowserEvent::UrlChanged(u) => {
                        if !u.is_empty() {
                            self.current_url = u.clone();
                        }
                    }
                    _ => {}
                }
                out.push(ev);
            }
            out
        }

        pub fn attach_controller(
            &mut self,
            controller: ICoreWebView2Controller,
            webview: ICoreWebView2,
        ) {
            self.controller = Some(controller.clone());
            self.webview = Some(webview);
            self.init_done = true;
            if self.visible {
                let (_, _, w, h) = self.last_bounds;
                let _ = unsafe {
                    controller.SetBounds(RECT {
                        left: 0,
                        top: 0,
                        right: w.max(64),
                        bottom: h.max(64),
                    })
                };
                let _ = unsafe { controller.SetIsVisible(true) };
            } else {
                let _ = unsafe { controller.SetIsVisible(false) };
            }
            if let Some(pending) = self.pending_url.take() {
                self.navigate(&pending);
            } else {
                let initial = self.current_url.clone();
                self.navigate(&initial);
            }
        }

        fn start_init(&mut self, x: i32, y: i32, w: i32, h: i32) {
            self.init_started = true;
            let parent = HWND(self.parent_hwnd as *mut core::ffi::c_void);
            unsafe {
                let style = GetWindowLongW(parent, GWL_STYLE);
                let clip_flag = WS_CLIPCHILDREN.0 as i32;
                if (style & clip_flag) == 0 {
                    let _ = SetWindowLongW(parent, GWL_STYLE, style | clip_flag);
                }
            }
            let cls = CoTaskMemPWSTR::from("STATIC");
            let title = CoTaskMemPWSTR::from("GXWebViewHost");
            let host = match unsafe {
                CreateWindowExW(
                    Default::default(),
                    *cls.as_ref().as_pcwstr(),
                    *title.as_ref().as_pcwstr(),
                    WS_CHILD | WS_CLIPCHILDREN | WS_CLIPSIBLINGS,
                    x,
                    y,
                    w,
                    h,
                    Some(parent),
                    None,
                    None,
                    None,
                )
            } {
                Ok(hwnd) => hwnd,
                Err(e) => {
                    self.init_error = Some(format!("Failed creating WebView host window: {e}"));
                    return;
                }
            };
            self.host_hwnd = Some(host);
            self.last_bounds = (x, y, w, h);

            let user_data_dir = std::env::var_os("LOCALAPPDATA")
                .map(PathBuf::from)
                .unwrap_or_else(std::env::temp_dir)
                .join("GX-Player")
                .join("WebView2");
            let _ = std::fs::create_dir_all(&user_data_dir);
            let udf_str = user_data_dir.to_string_lossy().to_string();
            let udf_w = CoTaskMemPWSTR::from(udf_str.as_str());

            let tx = self.tx.clone();
            let ctx = self.egui_ctx.clone();
            let host_raw = host.0 as isize;
            // Store created controller/webview via shared slot? We send them? No, COM interfaces
            // are apartment-threaded; we pass an Rc/RefCell? No, callbacks happen on the SAME UI thread,
            // so we can pass a channel of controller? No, ICoreWebView2Controller is !Send.
            // Instead we store it in a thread_local pending slot and send BrowserEvent::Ready!
            let env_handler =
                CreateCoreWebView2EnvironmentCompletedHandler::create(Box::new(move |res, env| {
                    if let Err(e) = res {
                        let _ = tx.send(BrowserEvent::InitError(format!(
                            "Edge WebView2 unavailable: {e}"
                        )));
                        if let Some(c) = &ctx {
                            c.request_repaint();
                        }
                        return Ok(());
                    }
                    let Some(env) = env else {
                        let _ = tx.send(BrowserEvent::InitError(
                            "Edge WebView2 environment returned null".into(),
                        ));
                        return Ok(());
                    };
                    let tx2 = tx.clone();
                    let ctx2 = ctx.clone();
                    let host_hwnd = HWND(host_raw as *mut core::ffi::c_void);
                    let ctrl_handler = CreateCoreWebView2ControllerCompletedHandler::create(
                        Box::new(move |res2, ctrl| {
                            if let Err(e) = res2 {
                                let _ = tx2.send(BrowserEvent::InitError(format!(
                                    "WebView2 controller error: {e}"
                                )));
                                if let Some(c) = &ctx2 {
                                    c.request_repaint();
                                }
                                return Ok(());
                            }
                            let Some(ctrl) = ctrl else {
                                let _ = tx2.send(BrowserEvent::InitError(
                                    "WebView2 controller was null".into(),
                                ));
                                return Ok(());
                            };
                            match unsafe { ctrl.CoreWebView2() } {
                                Ok(wv) => {
                                    wire_webview_events(&wv, tx2.clone(), ctx2.clone());
                                    PENDING_INIT.with(|slot| {
                                        *slot.borrow_mut() = Some((ctrl, wv));
                                    });
                                    let _ = tx2.send(BrowserEvent::Ready);
                                    if let Some(c) = &ctx2 {
                                        c.request_repaint();
                                    }
                                }
                                Err(e) => {
                                    let _ = tx2.send(BrowserEvent::InitError(format!(
                                        "CoreWebView2 error: {e}"
                                    )));
                                }
                            }
                            Ok(())
                        }),
                    );
                    let _ = unsafe { env.CreateCoreWebView2Controller(host_hwnd, &ctrl_handler) };
                    Ok(())
                }));

            let res =
                unsafe { create_webview2_env_dynamic(*udf_w.as_ref().as_pcwstr(), &env_handler) };
            if let Err(e) = res {
                self.init_error = Some(e);
            }
        }

        pub fn finish_pending_init(&mut self) {
            PENDING_INIT.with(|slot| {
                if let Some((ctrl, wv)) = slot.borrow_mut().take() {
                    self.attach_controller(ctrl, wv);
                }
            });
        }
    }

    impl Drop for DesktopBrowser {
        fn drop(&mut self) {
            if let Some(ctrl) = self.controller.take() {
                let _ = unsafe { ctrl.Close() };
            }
            if let Some(host) = self.host_hwnd.take() {
                unsafe {
                    let _ = DestroyWindow(host);
                }
            }
        }
    }

    thread_local! {
        static PENDING_INIT: std::cell::RefCell<Option<(ICoreWebView2Controller, ICoreWebView2)>> =
            const { std::cell::RefCell::new(None) };
    }

    #[link(name = "kernel32")]
    extern "system" {
        fn LoadLibraryW(lpLibFileName: *const u16) -> isize;
        fn GetProcAddress(hModule: isize, lpProcName: *const u8) -> *const core::ffi::c_void;
    }

    fn find_embedded_webview2_dll() -> Option<PathBuf> {
        let sub_arch = if cfg!(target_arch = "aarch64") {
            "arm64"
        } else if cfg!(target_arch = "x86") {
            "x86"
        } else {
            "x64"
        };
        let mut bases = Vec::new();
        for env_key in ["ProgramFiles(x86)", "ProgramFiles", "LOCALAPPDATA"] {
            if let Some(p) = std::env::var_os(env_key) {
                let pb = PathBuf::from(p);
                bases.push(pb.join("Microsoft").join("EdgeWebView").join("Application"));
                bases.push(pb.join("Microsoft").join("Edge").join("Application"));
            }
        }
        bases.push(PathBuf::from(
            r"C:\Program Files (x86)\Microsoft\EdgeWebView\Application",
        ));

        for base in bases {
            let Ok(entries) = std::fs::read_dir(&base) else {
                continue;
            };
            let mut candidates: Vec<(Vec<u32>, PathBuf)> = Vec::new();
            for entry in entries.flatten() {
                let name = entry.file_name().to_string_lossy().to_string();
                let ver: Vec<u32> = name
                    .split('.')
                    .filter_map(|part| part.parse::<u32>().ok())
                    .collect();
                if ver.len() >= 3 {
                    let dll = entry
                        .path()
                        .join("EBWebView")
                        .join(sub_arch)
                        .join("EmbeddedBrowserWebView.dll");
                    if dll.is_file() {
                        candidates.push((ver, dll));
                    }
                }
            }
            candidates.sort_by(|a, b| b.0.cmp(&a.0));
            if let Some((_, dll)) = candidates.into_iter().next() {
                return Some(dll);
            }
        }
        None
    }

    unsafe fn load_library_path(path: &str) -> isize {
        let wide: Vec<u16> = path.encode_utf16().chain(std::iter::once(0)).collect();
        LoadLibraryW(wide.as_ptr())
    }

    unsafe fn create_webview2_env_dynamic(
        user_data_folder: PCWSTR,
        env_handler: &ICoreWebView2CreateCoreWebView2EnvironmentCompletedHandler,
    ) -> Result<(), String> {
        // 1. Optional side-by-side / system WebView2Loader.dll (dynamic so exe doesn't require it at load)
        let loader_name = std::env::current_exe()
            .ok()
            .and_then(|p| p.parent().map(|d| d.join("WebView2Loader.dll")))
            .filter(|p| p.is_file())
            .map(|p| p.to_string_lossy().to_string())
            .unwrap_or_else(|| "WebView2Loader.dll".to_string());
        let h_loader = load_library_path(&loader_name);
        if h_loader != 0 {
            let proc = GetProcAddress(
                h_loader,
                b"CreateCoreWebView2EnvironmentWithOptions\0".as_ptr(),
            );
            if !proc.is_null() {
                type CreateEnvPublicFn = unsafe extern "system" fn(
                    PCWSTR,
                    PCWSTR,
                    *mut core::ffi::c_void,
                    *mut core::ffi::c_void,
                )
                    -> windows_wv2::core::HRESULT;
                let func: CreateEnvPublicFn = core::mem::transmute(proc);
                let hr = func(
                    PCWSTR::null(),
                    user_data_folder,
                    core::ptr::null_mut(),
                    env_handler.as_raw(),
                );
                return hr.ok().map_err(|e| format!("WebView2 init failed: {e}"));
            }
        }

        // 2. Directly load installed Microsoft Edge WebView2 Runtime's EmbeddedBrowserWebView.dll
        let dll_path = find_embedded_webview2_dll().ok_or_else(|| {
            "Microsoft Edge WebView2 Runtime was not found on this PC.".to_string()
        })?;
        let h_eb = load_library_path(&dll_path.to_string_lossy());
        if h_eb == 0 {
            return Err(format!(
                "Failed to load WebView2 Runtime DLL: {}",
                dll_path.display()
            ));
        }
        let proc = GetProcAddress(
            h_eb,
            b"CreateWebViewEnvironmentWithOptionsInternal\0".as_ptr(),
        );
        if proc.is_null() {
            return Err(
                "WebView2 entry point CreateWebViewEnvironmentWithOptionsInternal missing".into(),
            );
        }
        type CreateEnvInternalFn = unsafe extern "system" fn(
            i32,
            i32,
            PCWSTR,
            *mut core::ffi::c_void,
            *mut core::ffi::c_void,
        ) -> windows_wv2::core::HRESULT;
        let func: CreateEnvInternalFn = core::mem::transmute(proc);
        let hr = func(
            1, // check_edge_version = true
            0, // WebView2 runtime type
            user_data_folder,
            core::ptr::null_mut(),
            env_handler.as_raw(),
        );
        hr.ok().map_err(|e| format!("WebView2 init failed: {e}"))
    }

    fn wire_webview_events(
        wv: &ICoreWebView2,
        tx: mpsc::Sender<BrowserEvent>,
        ctx: Option<eframe::egui::Context>,
    ) {
        let notify = move || {
            if let Some(c) = &ctx {
                c.request_repaint();
            }
        };

        // 1. Inject passive DOM + XHR/fetch sniffer on every document
        let init_js = CoTaskMemPWSTR::from(BROWSER_INIT_SNIFFER_JS);
        let init_handler = ExecuteScriptCompletedHandler::create(Box::new(|_, _| Ok(())));
        let _ = unsafe {
            let _ = init_handler;
            wv.AddScriptToExecuteOnDocumentCreated(*init_js.as_ref().as_pcwstr(), None)
        };

        // 2. WebMessageReceived from JS sniffer
        let tx_msg = tx.clone();
        let notify_msg = notify.clone();
        let mut tok = 0i64;
        let _ = unsafe {
            wv.add_WebMessageReceived(
                &WebMessageReceivedEventHandler::create(Box::new(move |sender, args| {
                    if let Some(args) = args {
                        let mut msg_p = PWSTR::null();
                        if args.TryGetWebMessageAsString(&mut msg_p).is_ok() {
                            let raw = take_pwstr(msg_p);
                            let page_url = sender
                                .as_ref()
                                .and_then(|s| {
                                    let mut u = PWSTR::null();
                                    s.Source(&mut u).ok()?;
                                    Some(take_pwstr(u))
                                })
                                .unwrap_or_default();
                            let assets = parse_sniffer_message_json(&raw, &page_url);
                            if !assets.is_empty() {
                                let _ = tx_msg.send(BrowserEvent::AssetsBatch(assets));
                                notify_msg();
                            }
                        }
                    }
                    Ok(())
                })),
                &mut tok,
            )
        };

        // 3. Network response sniffer (captures videos, images, audio, files loaded over HTTP)
        if let Ok(wv2) = wv.cast::<ICoreWebView2_2>() {
            let tx_net = tx.clone();
            let notify_net = notify.clone();
            let mut tok_net = 0i64;
            let _ = unsafe {
                wv2.add_WebResourceResponseReceived(
                    &WebResourceResponseReceivedEventHandler::create(Box::new(
                        move |sender, args| {
                            let Some(args) = args else { return Ok(()) };
                            let Ok(req) = args.Request() else {
                                return Ok(());
                            };
                            let Ok(resp) = args.Response() else {
                                return Ok(());
                            };
                            let mut uri_p = PWSTR::null();
                            if req.Uri(&mut uri_p).is_err() {
                                return Ok(());
                            }
                            let uri = take_pwstr(uri_p);
                            if !looks_like_http_url(&uri) {
                                return Ok(());
                            }
                            let mut ct = String::new();
                            if let Ok(hdrs) = resp.Headers() {
                                let key = CoTaskMemPWSTR::from("Content-Type");
                                let mut val_p = PWSTR::null();
                                if hdrs
                                    .GetHeader(*key.as_ref().as_pcwstr(), &mut val_p)
                                    .is_ok()
                                {
                                    ct = take_pwstr(val_p);
                                }
                            }
                            if let Some(kind) = classify_asset_kind_from_url(&uri, Some(&ct)) {
                                let page_url = sender
                                    .as_ref()
                                    .and_then(|s| {
                                        let mut u = PWSTR::null();
                                        s.Source(&mut u).ok()?;
                                        Some(take_pwstr(u))
                                    })
                                    .unwrap_or_default();
                                let ext = {
                                    let e = url_ext_lower(&uri);
                                    if !e.is_empty() {
                                        e
                                    } else {
                                        match kind {
                                            MediaAssetKind::Video => "mp4".into(),
                                            MediaAssetKind::Image => "jpg".into(),
                                            MediaAssetKind::Audio => "mp3".into(),
                                            MediaAssetKind::File => "bin".into(),
                                        }
                                    }
                                };
                                let title = uri
                                    .rsplit('/')
                                    .next()
                                    .and_then(|s| s.split(['?', '#']).next())
                                    .filter(|s| !s.is_empty())
                                    .unwrap_or(kind.label())
                                    .to_string();
                                let mut headers = Vec::new();
                                if looks_like_http_url(&page_url) {
                                    headers.push(format!("Referer: {page_url}"));
                                }
                                let _ = tx_net.send(BrowserEvent::AssetCaptured(DetectedAsset {
                                    id: format!("net_{}_{}", kind.label(), uri.len()),
                                    kind,
                                    title,
                                    thumbnail_url: if kind == MediaAssetKind::Image {
                                        Some(uri.clone())
                                    } else {
                                        None
                                    },
                                    url: uri,
                                    ext,
                                    mime_type: if ct.is_empty() { None } else { Some(ct) },
                                    size_bytes: None,
                                    width: None,
                                    height: None,
                                    source: "Network".into(),
                                    http_headers: headers,
                                    selected: true,
                                }));
                                notify_net();
                            }
                            Ok(())
                        },
                    )),
                    &mut tok_net,
                )
            };
        }

        // 4. NavigationStarting
        let tx_ns = tx.clone();
        let notify_ns = notify.clone();
        let mut tok_ns = 0i64;
        let _ = unsafe {
            wv.add_NavigationStarting(
                &NavigationStartingEventHandler::create(Box::new(move |_sender, args| {
                    if let Some(args) = args {
                        let mut uri_p = PWSTR::null();
                        if args.Uri(&mut uri_p).is_ok() {
                            let _ = tx_ns.send(BrowserEvent::NavStarted(take_pwstr(uri_p)));
                            notify_ns();
                        }
                    }
                    Ok(())
                })),
                &mut tok_ns,
            )
        };

        // 5. NavigationCompleted (triggers DOM scan!)
        let tx_nc = tx.clone();
        let notify_nc = notify.clone();
        let mut tok_nc = 0i64;
        let _ = unsafe {
            wv.add_NavigationCompleted(
                &NavigationCompletedEventHandler::create(Box::new(move |sender, _args| {
                    if let Some(wv) = sender {
                        let mut uri_p = PWSTR::null();
                        let url = if wv.Source(&mut uri_p).is_ok() {
                            take_pwstr(uri_p)
                        } else {
                            String::new()
                        };
                        let mut title_p = PWSTR::null();
                        let title = if wv.DocumentTitle(&mut title_p).is_ok() {
                            take_pwstr(title_p)
                        } else {
                            String::new()
                        };
                        let mut back = BOOL(0);
                        let mut fwd = BOOL(0);
                        let _ = wv.CanGoBack(&mut back);
                        let _ = wv.CanGoForward(&mut fwd);
                        let _ = tx_nc.send(BrowserEvent::NavCompleted {
                            url,
                            title,
                            can_go_back: back.as_bool(),
                            can_go_forward: fwd.as_bool(),
                        });
                        let js = CoTaskMemPWSTR::from(BROWSER_SCAN_NOW_JS);
                        let _ = wv.ExecuteScript(*js.as_ref().as_pcwstr(), None);
                        notify_nc();
                    }
                    Ok(())
                })),
                &mut tok_nc,
            )
        };

        // 6. SourceChanged & DocumentTitleChanged
        let tx_sc = tx.clone();
        let notify_sc = notify.clone();
        let mut tok_sc = 0i64;
        let _ = unsafe {
            wv.add_SourceChanged(
                &SourceChangedEventHandler::create(Box::new(move |sender, _args| {
                    if let Some(wv) = sender {
                        let mut uri_p = PWSTR::null();
                        if wv.Source(&mut uri_p).is_ok() {
                            let _ = tx_sc.send(BrowserEvent::UrlChanged(take_pwstr(uri_p)));
                            notify_sc();
                        }
                    }
                    Ok(())
                })),
                &mut tok_sc,
            )
        };

        let tx_tc = tx.clone();
        let notify_tc = notify.clone();
        let mut tok_tc = 0i64;
        let _ = unsafe {
            wv.add_DocumentTitleChanged(
                &DocumentTitleChangedEventHandler::create(Box::new(move |sender, _args| {
                    if let Some(wv) = sender {
                        let mut title_p = PWSTR::null();
                        if wv.DocumentTitle(&mut title_p).is_ok() {
                            let _ = tx_tc.send(BrowserEvent::TitleChanged(take_pwstr(title_p)));
                            notify_tc();
                        }
                    }
                    Ok(())
                })),
                &mut tok_tc,
            )
        };

        // 7. NewWindowRequested -> keep inside same browser!
        let mut tok_nw = 0i64;
        let _ = unsafe {
            wv.add_NewWindowRequested(
                &NewWindowRequestedEventHandler::create(Box::new(move |sender, args| {
                    if let (Some(wv), Some(args)) = (sender, args) {
                        let mut uri_p = PWSTR::null();
                        if args.Uri(&mut uri_p).is_ok() {
                            let u = take_pwstr(uri_p);
                            let _ = args.SetHandled(true);
                            let w = CoTaskMemPWSTR::from(u.as_str());
                            let _ = wv.Navigate(*w.as_ref().as_pcwstr());
                        }
                    }
                    Ok(())
                })),
                &mut tok_nw,
            )
        };

        // 8. DownloadStarting -> intercept & send straight to GX Downloader!
        if let Ok(wv4) = wv.cast::<ICoreWebView2_4>() {
            let tx_dl = tx;
            let notify_dl = notify;
            let mut tok_dl = 0i64;
            let _ = unsafe {
                wv4.add_DownloadStarting(
                    &DownloadStartingEventHandler::create(Box::new(move |_sender, args| {
                        if let Some(args) = args {
                            let mut path_p = PWSTR::null();
                            let filename = if args.ResultFilePath(&mut path_p).is_ok() {
                                let full = take_pwstr(path_p);
                                std::path::Path::new(&full)
                                    .file_stem()
                                    .and_then(|s| s.to_str())
                                    .unwrap_or("")
                                    .to_string()
                            } else {
                                String::new()
                            };
                            if let Ok(op) = args.DownloadOperation() {
                                let mut uri_p = PWSTR::null();
                                if op.Uri(&mut uri_p).is_ok() {
                                    let uri = take_pwstr(uri_p);
                                    if looks_like_http_url(&uri) {
                                        let _ = args.SetCancel(true);
                                        let _ = args.SetHandled(true);
                                        let _ = tx_dl.send(BrowserEvent::DownloadRequested {
                                            url: uri,
                                            filename,
                                        });
                                        notify_dl();
                                    }
                                }
                            }
                        }
                        Ok(())
                    })),
                    &mut tok_dl,
                )
            };
        }
    }
}

#[cfg(not(windows))]
mod imp {
    use super::*;

    pub struct DesktopBrowser {
        pub current_url: String,
        pub current_title: String,
        pub can_go_back: bool,
        pub can_go_forward: bool,
        pub is_loading: bool,
        pub init_error: Option<String>,
    }

    impl DesktopBrowser {
        pub fn new() -> Self {
            Self {
                current_url: "https://duckduckgo.com".to_string(),
                current_title: String::new(),
                can_go_back: false,
                can_go_forward: false,
                is_loading: false,
                init_error: Some("Embedded WebView2 browser is only available on Windows".into()),
            }
        }
        pub fn attach_parent(&mut self, _hwnd: isize, _ctx: eframe::egui::Context) {}
        pub fn navigate(&mut self, raw: &str) {
            self.current_url = normalize_browser_input(raw);
        }
        pub fn go_back(&self) {}
        pub fn go_forward(&self) {}
        pub fn reload(&self) {}
        pub fn stop(&self) {}
        pub fn scan_page(&self) {}
        pub fn request_cookies(&self, _url: &str) {}
        pub fn set_visible_and_bounds(&mut self, _show: bool, _x: i32, _y: i32, _w: i32, _h: i32) {}
        pub fn hide(&mut self) {}
        pub fn poll_events(&mut self) -> Vec<BrowserEvent> {
            Vec::new()
        }
        pub fn finish_pending_init(&mut self) {}
    }
}

pub use imp::DesktopBrowser;

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn normalizes_browser_urls_and_searches() {
        assert_eq!(
            normalize_browser_input("https://example.com/gallery"),
            "https://example.com/gallery"
        );
        assert_eq!(
            normalize_browser_input("pinterest.com/ideas"),
            "https://pinterest.com/ideas"
        );
        assert_eq!(
            normalize_browser_input("nature 4k wallpaper"),
            "https://duckduckgo.com/?q=nature+4k+wallpaper"
        );
    }

    #[test]
    fn parses_sniffer_json_messages() {
        let msg = r#"{
            "type": "gx_assets",
            "items": [
                {"kind": "video", "url": "https://cdn.example.com/v.mp4", "title": "Clip", "width": 1920, "height": 1080, "source": "DOM <video>"},
                {"kind": "image", "url": "https://cdn.example.com/pic.webp", "title": "Hero", "width": 800, "height": 600, "source": "DOM <img>"},
                {"kind": "file", "url": "https://cdn.example.com/guide.pdf", "title": "Guide", "source": "DOM Link"}
            ]
        }"#;
        let parsed = parse_sniffer_message_json(msg, "https://example.com/page");
        assert_eq!(parsed.len(), 3);
        assert_eq!(parsed[0].kind, MediaAssetKind::Video);
        assert_eq!(parsed[1].kind, MediaAssetKind::Image);
        assert_eq!(parsed[2].kind, MediaAssetKind::File);
        assert_eq!(parsed[2].ext, "pdf");
        assert!(parsed[0]
            .http_headers
            .iter()
            .any(|h| h == "Referer: https://example.com/page"));
    }
}
