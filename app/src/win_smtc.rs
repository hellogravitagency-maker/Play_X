//! Windows desktop integration: SMTC media keys & flyout, `ITaskbarList3` thumbnail buttons,
//! and Jump List for the 10 most recent video files.

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum MediaKeyCommand {
    Play,
    Pause,
    TogglePlayPause,
    Next,
    Previous,
    Stop,
}

pub const THUMB_BTN_PREV: u16 = 100;
pub const THUMB_BTN_PLAY_PAUSE: u16 = 101;
pub const THUMB_BTN_NEXT: u16 = 102;

#[cfg(windows)]
mod imp {
    use super::*;
    use std::path::Path;
    use std::sync::mpsc::{self, Receiver, Sender};
    use windows::Foundation::TypedEventHandler;
    use windows::Media::{
        MediaPlaybackStatus, MediaPlaybackType, SystemMediaTransportControls,
        SystemMediaTransportControlsButton, SystemMediaTransportControlsButtonPressedEventArgs,
    };
    use windows::Storage::Streams::{
        DataWriter, InMemoryRandomAccessStream, RandomAccessStreamReference,
    };
    use windows::Win32::Foundation::{HWND, PROPERTYKEY};
    use windows::Win32::Graphics::Gdi::{
        BI_RGB, BITMAPINFO, BITMAPINFOHEADER, CreateCompatibleDC, CreateDIBSection, DeleteDC,
        DeleteObject, DIB_RGB_COLORS,
    };
    use windows::Win32::System::Com::StructuredStorage::InitPropVariantFromStringVector;
    use windows::Win32::System::Com::{
        CLSCTX_INPROC_SERVER, COINIT_APARTMENTTHREADED, CoCreateInstance, CoInitializeEx,
    };
    use windows::Win32::System::WinRT::ISystemMediaTransportControlsInterop;
    use windows::Win32::UI::Shell::Common::{IObjectArray, IObjectCollection};
    use windows::Win32::UI::Shell::PropertiesSystem::IPropertyStore;
    use windows::Win32::UI::Shell::{
        DestinationList, EnumerableObjectCollection, ICustomDestinationList, IShellLinkW,
        ITaskbarList3, ShellLink, THUMBBUTTON, THUMBBUTTONFLAGS, THUMBBUTTONMASK, TaskbarList,
    };
    use windows::Win32::UI::WindowsAndMessaging::{CreateIconIndirect, DestroyIcon, HICON, ICONINFO};
    use windows::core::{GUID, HSTRING, Interface};

    // System.Title ({F29F85E0-4FF9-1068-AB91-08002B27B3D9}, pid 2)
    const PKEY_TITLE: PROPERTYKEY = PROPERTYKEY {
        fmtid: GUID::from_u128(0xF29F85E0_4FF9_1068_AB91_08002B27B3D9),
        pid: 2,
    };

    const THBF_ENABLED: i32 = 0x0000_0000;
    const THB_ICON: i32 = 0x0000_0002;
    const THB_TOOLTIP: i32 = 0x0000_0004;
    const THB_FLAGS: i32 = 0x0000_0008;

    #[derive(Clone, PartialEq, Eq)]
    struct SyncState {
        active: bool,
        playing: bool,
        title: String,
        thumb_key: String,
    }

    pub struct WinMediaBridge {
        hwnd: isize,
        smtc: Option<SystemMediaTransportControls>,
        _smtc_token: i64,
        taskbar: Option<ITaskbarList3>,
        thumb_bar_added: bool,
        icon_prev: Option<HICON>,
        icon_play: Option<HICON>,
        icon_pause: Option<HICON>,
        icon_next: Option<HICON>,
        rx: Receiver<MediaKeyCommand>,
        tx: Sender<MediaKeyCommand>,
        last_state: SyncState,
        last_recent: Vec<String>,
    }

    impl Drop for WinMediaBridge {
        fn drop(&mut self) {
            unsafe {
                if let Some(ic) = self.icon_prev.take() {
                    let _ = DestroyIcon(ic);
                }
                if let Some(ic) = self.icon_play.take() {
                    let _ = DestroyIcon(ic);
                }
                if let Some(ic) = self.icon_pause.take() {
                    let _ = DestroyIcon(ic);
                }
                if let Some(ic) = self.icon_next.take() {
                    let _ = DestroyIcon(ic);
                }
            }
        }
    }

    impl WinMediaBridge {
        pub fn new() -> Self {
            let (tx, rx) = mpsc::channel();
            Self {
                hwnd: 0,
                smtc: None,
                _smtc_token: 0,
                taskbar: None,
                thumb_bar_added: false,
                icon_prev: create_glyph_icon(Glyph::Prev),
                icon_play: create_glyph_icon(Glyph::Play),
                icon_pause: create_glyph_icon(Glyph::Pause),
                icon_next: create_glyph_icon(Glyph::Next),
                rx,
                tx,
                last_state: SyncState {
                    active: false,
                    playing: false,
                    title: String::new(),
                    thumb_key: String::new(),
                },
                last_recent: Vec::new(),
            }
        }

        pub fn attach_hwnd(&mut self, hwnd_raw: isize) {
            if hwnd_raw == 0 || self.hwnd == hwnd_raw {
                return;
            }
            self.hwnd = hwnd_raw;
            let hwnd = HWND(hwnd_raw as *mut core::ffi::c_void);
            unsafe {
                let _ = CoInitializeEx(None, COINIT_APARTMENTTHREADED);
                if self.smtc.is_none() {
                    if let Ok(interop) = windows::core::factory::<
                        SystemMediaTransportControls,
                        ISystemMediaTransportControlsInterop,
                    >() {
                        if let Ok(ctrl) = interop.GetForWindow::<SystemMediaTransportControls>(hwnd)
                        {
                            let _ = ctrl.SetIsEnabled(true);
                            let _ = ctrl.SetIsPlayEnabled(true);
                            let _ = ctrl.SetIsPauseEnabled(true);
                            let _ = ctrl.SetIsNextEnabled(true);
                            let _ = ctrl.SetIsPreviousEnabled(true);
                            let _ = ctrl.SetIsStopEnabled(true);
                            let tx_btn = self.tx.clone();
                            let handler = TypedEventHandler::<
                                SystemMediaTransportControls,
                                SystemMediaTransportControlsButtonPressedEventArgs,
                            >::new(move |_, args| {
                                if let Some(args) = args.as_ref() {
                                    if let Ok(btn) = args.Button() {
                                        let cmd = match btn {
                                            SystemMediaTransportControlsButton::Play => {
                                                Some(MediaKeyCommand::Play)
                                            }
                                            SystemMediaTransportControlsButton::Pause => {
                                                Some(MediaKeyCommand::Pause)
                                            }
                                            SystemMediaTransportControlsButton::Next => {
                                                Some(MediaKeyCommand::Next)
                                            }
                                            SystemMediaTransportControlsButton::Previous => {
                                                Some(MediaKeyCommand::Previous)
                                            }
                                            SystemMediaTransportControlsButton::Stop => {
                                                Some(MediaKeyCommand::Stop)
                                            }
                                            _ => None,
                                        };
                                        if let Some(c) = cmd {
                                            let _ = tx_btn.send(c);
                                        }
                                    }
                                }
                                Ok(())
                            });
                            if let Ok(tok) = ctrl.ButtonPressed(&handler) {
                                self._smtc_token = tok;
                            }
                            self.smtc = Some(ctrl);
                        }
                    }
                }

                if self.taskbar.is_none() {
                    if let Ok(tb) = CoCreateInstance::<_, ITaskbarList3>(
                        &TaskbarList,
                        None,
                        CLSCTX_INPROC_SERVER,
                    ) {
                        if tb.HrInit().is_ok() {
                            self.taskbar = Some(tb);
                        }
                    }
                }
            }
            self.sync_thumb_bar(false);
        }

        pub fn poll_commands(&self) -> Vec<MediaKeyCommand> {
            let mut cmds = Vec::new();
            while let Ok(c) = self.rx.try_recv() {
                cmds.push(c);
            }
            for btn_id in crate::win_frame::drain_thumb_buttons() {
                match btn_id {
                    THUMB_BTN_PREV => cmds.push(MediaKeyCommand::Previous),
                    THUMB_BTN_PLAY_PAUSE => cmds.push(MediaKeyCommand::TogglePlayPause),
                    THUMB_BTN_NEXT => cmds.push(MediaKeyCommand::Next),
                    _ => {}
                }
            }
            cmds
        }

        pub fn sync_playback(
            &mut self,
            active: bool,
            playing: bool,
            title: &str,
            thumb_key: &str,
            thumb_rgba: Option<(&[u8], usize, usize)>,
        ) {
            let next_state = SyncState {
                active,
                playing,
                title: title.to_string(),
                thumb_key: thumb_key.to_string(),
            };
            if next_state == self.last_state {
                return;
            }
            let title_or_thumb_changed = next_state.title != self.last_state.title
                || next_state.thumb_key != self.last_state.thumb_key
                || (next_state.active && !self.last_state.active);
            self.last_state = next_state;

            self.sync_thumb_bar(playing);

            let Some(ctrl) = &self.smtc else {
                return;
            };
            let status = if !active {
                MediaPlaybackStatus::Stopped
            } else if playing {
                MediaPlaybackStatus::Playing
            } else {
                MediaPlaybackStatus::Paused
            };
            let _ = ctrl.SetPlaybackStatus(status);

            if title_or_thumb_changed {
                if let Ok(updater) = ctrl.DisplayUpdater() {
                    if !active || title.is_empty() {
                        let _ = updater.ClearAll();
                    } else {
                        let _ = updater.SetType(MediaPlaybackType::Video);
                        if let Ok(vp) = updater.VideoProperties() {
                            let _ = vp.SetTitle(&HSTRING::from(title));
                            let _ = vp.SetSubtitle(&HSTRING::from("GX Player"));
                        }
                        if let Some((rgba, w, h)) = thumb_rgba {
                            if let Some(stream_ref) = png_stream_ref(rgba, w as u32, h as u32) {
                                let _ = updater.SetThumbnail(&stream_ref);
                            }
                        }
                    }
                    let _ = updater.Update();
                }
            }
        }

        pub fn sync_jump_list(&mut self, recent_files: &[String]) {
            let trimmed: Vec<String> = recent_files.iter().take(10).cloned().collect();
            if trimmed == self.last_recent {
                return;
            }
            self.last_recent = trimmed.clone();
            std::thread::spawn(move || {
                write_jump_list(&trimmed);
            });
        }

        fn sync_thumb_bar(&mut self, playing: bool) {
            if self.hwnd == 0 {
                return;
            }
            let Some(tb) = &self.taskbar else {
                return;
            };
            let hwnd = HWND(self.hwnd as *mut core::ffi::c_void);
            let buttons = [
                make_thumb_btn(THUMB_BTN_PREV, self.icon_prev, "Previous"),
                make_thumb_btn(
                    THUMB_BTN_PLAY_PAUSE,
                    if playing {
                        self.icon_pause
                    } else {
                        self.icon_play
                    },
                    if playing { "Pause" } else { "Play" },
                ),
                make_thumb_btn(THUMB_BTN_NEXT, self.icon_next, "Next"),
            ];
            unsafe {
                if !self.thumb_bar_added {
                    if tb.ThumbBarAddButtons(hwnd, &buttons).is_ok() {
                        self.thumb_bar_added = true;
                    }
                } else {
                    let _ = tb.ThumbBarUpdateButtons(hwnd, &buttons);
                }
            }
        }
    }

    fn make_thumb_btn(id: u16, icon: Option<HICON>, tip: &str) -> THUMBBUTTON {
        let mut btn = THUMBBUTTON {
            dwMask: THUMBBUTTONMASK(THB_ICON | THB_TOOLTIP | THB_FLAGS),
            iId: id as u32,
            iBitmap: 0,
            hIcon: icon.unwrap_or_default(),
            szTip: [0u16; 260],
            dwFlags: THUMBBUTTONFLAGS(THBF_ENABLED),
        };
        for (i, unit) in tip.encode_utf16().take(259).enumerate() {
            btn.szTip[i] = unit;
        }
        btn
    }

    fn png_stream_ref(rgba: &[u8], w: u32, h: u32) -> Option<RandomAccessStreamReference> {
        if w == 0 || h == 0 || rgba.len() < (w * h * 4) as usize {
            return None;
        }
        let mut png_bytes = Vec::new();
        let encoder = ::image::codecs::png::PngEncoder::new(&mut png_bytes);
        ::image::ImageEncoder::write_image(
            encoder,
            rgba,
            w,
            h,
            ::image::ExtendedColorType::Rgba8,
        )
        .ok()?;
        let stream = InMemoryRandomAccessStream::new().ok()?;
        let out = stream.GetOutputStreamAt(0).ok()?;
        let writer = DataWriter::CreateDataWriter(&out).ok()?;
        writer.WriteBytes(&png_bytes).ok()?;
        let _ = writer.StoreAsync().ok().and_then(|op| op.join().ok());
        let _ = writer.FlushAsync().ok().and_then(|op| op.join().ok());
        let _ = writer.DetachStream();
        RandomAccessStreamReference::CreateFromStream(&stream).ok()
    }

    fn write_jump_list(recent_files: &[String]) {
        unsafe {
            let _ = CoInitializeEx(None, COINIT_APARTMENTTHREADED);
            let Ok(list) = CoCreateInstance::<_, ICustomDestinationList>(
                &DestinationList,
                None,
                CLSCTX_INPROC_SERVER,
            ) else {
                return;
            };
            let mut min_slots: u32 = 10;
            let Ok(_removed) = list.BeginList::<IObjectArray>(&mut min_slots) else {
                return;
            };
            let Ok(exe_path) = std::env::current_exe() else {
                return;
            };
            let exe_w = HSTRING::from(exe_path.to_string_lossy().as_ref());
            let Ok(col) = CoCreateInstance::<_, IObjectCollection>(
                &EnumerableObjectCollection,
                None,
                CLSCTX_INPROC_SERVER,
            ) else {
                return;
            };
            let mut count = 0usize;
            for path_str in recent_files.iter().take(10) {
                let p = Path::new(path_str);
                if !p.is_file() {
                    continue;
                }
                let Ok(link) = CoCreateInstance::<_, IShellLinkW>(
                    &ShellLink,
                    None,
                    CLSCTX_INPROC_SERVER,
                ) else {
                    continue;
                };
                let title = p
                    .file_stem()
                    .map(|s| s.to_string_lossy().to_string())
                    .unwrap_or_else(|| path_str.clone());
                let arg = format!("\"{path_str}\"");
                let _ = link.SetPath(&exe_w);
                let _ = link.SetArguments(&HSTRING::from(arg));
                let _ = link.SetDescription(&HSTRING::from(title.as_str()));
                let _ = link.SetIconLocation(&exe_w, 0);
                if let Ok(store) = link.cast::<IPropertyStore>() {
                    let title_h = HSTRING::from(title.as_str());
                    let ptrs = [windows::core::PCWSTR::from_raw(title_h.as_ptr())];
                    if let Ok(pv) = InitPropVariantFromStringVector(Some(&ptrs)) {
                        let _ = store.SetValue(&PKEY_TITLE, &pv);
                        let _ = store.Commit();
                    }
                }
                if col.AddObject(&link).is_ok() {
                    count += 1;
                }
            }
            if count > 0 {
                if let Ok(arr) = col.cast::<IObjectArray>() {
                    let _ = list.AppendCategory(&HSTRING::from("Recent Videos"), &arr);
                }
            }
            let _ = list.CommitList();
        }
    }

    #[derive(Clone, Copy)]
    enum Glyph {
        Prev,
        Play,
        Pause,
        Next,
    }

    fn create_glyph_icon(glyph: Glyph) -> Option<HICON> {
        let sz = 16i32;
        let mut bgra = vec![0u8; (sz * sz * 4) as usize];
        let set_px = |buf: &mut [u8], x: i32, y: i32, a: u8| {
            if x >= 0 && y >= 0 && x < sz && y < sz {
                let idx = ((y * sz + x) * 4) as usize;
                buf[idx] = 245;
                buf[idx + 1] = 245;
                buf[idx + 2] = 245;
                buf[idx + 3] = a;
            }
        };
        match glyph {
            Glyph::Play => {
                for y in 2..14 {
                    let half = if y <= 7 { y - 2 } else { 13 - y };
                    for x in 4..(5 + half * 2) {
                        set_px(&mut bgra, x, y, 255);
                    }
                }
            }
            Glyph::Pause => {
                for y in 3..13 {
                    for x in 3..6 {
                        set_px(&mut bgra, x, y, 255);
                    }
                    for x in 10..13 {
                        set_px(&mut bgra, x, y, 255);
                    }
                }
            }
            Glyph::Prev => {
                for y in 3..13 {
                    set_px(&mut bgra, 3, y, 255);
                    set_px(&mut bgra, 4, y, 255);
                    let dist = (y - 8).abs();
                    let right = 12 - dist;
                    for x in (6 + dist)..=right {
                        let span = (y <= 8).then_some(y - 3).unwrap_or(12 - y);
                        let _ = span;
                        let _ = x;
                    }
                }
                for y in 3..13 {
                    let h = if y <= 7 { y - 3 } else { 12 - y };
                    for x in (13 - h * 2)..=13 {
                        set_px(&mut bgra, x.max(6), y, 255);
                    }
                }
            }
            Glyph::Next => {
                for y in 3..13 {
                    let h = if y <= 7 { y - 3 } else { 12 - y };
                    for x in 2..(3 + h * 2).min(10) {
                        set_px(&mut bgra, x, y, 255);
                    }
                    set_px(&mut bgra, 11, y, 255);
                    set_px(&mut bgra, 12, y, 255);
                }
            }
        }
        unsafe {
            let hdc = CreateCompatibleDC(None);
            if hdc.is_invalid() {
                return None;
            }
            let bmi = BITMAPINFO {
                bmiHeader: BITMAPINFOHEADER {
                    biSize: std::mem::size_of::<BITMAPINFOHEADER>() as u32,
                    biWidth: sz,
                    biHeight: -sz,
                    biPlanes: 1,
                    biBitCount: 32,
                    biCompression: BI_RGB.0,
                    ..Default::default()
                },
                ..Default::default()
            };
            let mut bits: *mut core::ffi::c_void = core::ptr::null_mut();
            let Ok(hbm_color) = CreateDIBSection(Some(hdc), &bmi, DIB_RGB_COLORS, &mut bits, None, 0) else {
                let _ = DeleteDC(hdc);
                return None;
            };
            if !bits.is_null() {
                core::ptr::copy_nonoverlapping(bgra.as_ptr(), bits.cast::<u8>(), bgra.len());
            }
            let mask_bytes = vec![0u8; (sz * sz * 4) as usize];
            let mut bits_mask: *mut core::ffi::c_void = core::ptr::null_mut();
            let hbm_mask = CreateDIBSection(Some(hdc), &bmi, DIB_RGB_COLORS, &mut bits_mask, None, 0);
            let icon = match hbm_mask {
                Ok(mask_bmp) => {
                    if !bits_mask.is_null() {
                        core::ptr::copy_nonoverlapping(
                            mask_bytes.as_ptr(),
                            bits_mask.cast::<u8>(),
                            mask_bytes.len(),
                        );
                    }
                    let ii = ICONINFO {
                        fIcon: true.into(),
                        xHotspot: 0,
                        yHotspot: 0,
                        hbmMask: mask_bmp,
                        hbmColor: hbm_color,
                    };
                    let res = CreateIconIndirect(&ii).ok();
                    let _ = DeleteObject(mask_bmp.into());
                    res
                }
                Err(_) => None,
            };
            let _ = DeleteObject(hbm_color.into());
            let _ = DeleteDC(hdc);
            icon
        }
    }
}

#[cfg(not(windows))]
mod imp {
    use super::*;

    pub struct WinMediaBridge;

    impl WinMediaBridge {
        pub fn new() -> Self {
            Self
        }
        pub fn attach_hwnd(&mut self, _hwnd: isize) {}
        pub fn poll_commands(&self) -> Vec<MediaKeyCommand> {
            Vec::new()
        }
        pub fn sync_playback(
            &mut self,
            _active: bool,
            _playing: bool,
            _title: &str,
            _thumb_key: &str,
            _thumb_rgba: Option<(&[u8], usize, usize)>,
        ) {
        }
        pub fn sync_jump_list(&mut self, _recent_files: &[String]) {}
    }
}

pub use imp::WinMediaBridge;
