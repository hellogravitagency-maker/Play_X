//! Windows borderless window guard for GX Player.
//!
//! `winit` creates `.with_decorations(false)` windows with `WS_CAPTION` so Aero Snap and
//! taskbar animations continue to work, relying on `WM_NCCALCSIZE` to hide the frame.
//! However, Win32 `DefWindowProcW` for `WM_NCACTIVATE`, `WM_NCPAINT`, `WM_SETICON`, and
//! `WM_SETTEXT` can still paint the legacy classic light-blue caption bar (without buttons)
//! over the top of the custom title bar on focus changes, icon updates, or maximize/restore
//! transitions. Subclassing the HWND suppresses native non-client caption painting while
//! preserving native window management.

#[cfg(windows)]
mod imp {
    use std::ffi::c_void;
    use std::sync::atomic::{AtomicBool, AtomicIsize, Ordering};
    use std::sync::Mutex;

    #[allow(clippy::upper_case_acronyms)]
    type HWND = isize;
    #[allow(clippy::upper_case_acronyms)]
    type UINT = u32;
    #[allow(clippy::upper_case_acronyms)]
    type WPARAM = usize;
    #[allow(clippy::upper_case_acronyms)]
    type LPARAM = isize;
    #[allow(clippy::upper_case_acronyms)]
    type LRESULT = isize;
    #[allow(clippy::upper_case_acronyms)]
    type BOOL = i32;
    type SubclassProc = unsafe extern "system" fn(
        hwnd: HWND,
        u_msg: UINT,
        w_param: WPARAM,
        l_param: LPARAM,
        u_id_subclass: usize,
        dw_ref_data: usize,
    ) -> LRESULT;

    const SUBCLASS_ID: usize = 0x4758_504C; // "GXPL"
    const GWL_STYLE: i32 = -16;
    const WS_CAPTION: i32 = 0x00C0_0000;
    const WM_ERASEBKGND: UINT = 0x0014;
    const WM_SETTEXT: UINT = 0x000C;
    const WM_SETICON: UINT = 0x0080;
    const WM_NCDESTROY: UINT = 0x0082;
    const WM_NCPAINT: UINT = 0x0085;
    const WM_NCACTIVATE: UINT = 0x0086;
    const WM_COMMAND: UINT = 0x0111;
    const THBN_CLICKED: usize = 0x1800;

    const SWP_NOSIZE: u32 = 0x0001;
    const SWP_NOMOVE: u32 = 0x0002;
    const SWP_NOZORDER: u32 = 0x0004;
    const SWP_NOACTIVATE: u32 = 0x0010;
    const SWP_FRAMECHANGED: u32 = 0x0020;

    const DWMWA_USE_IMMERSIVE_DARK_MODE: u32 = 20;
    const DWMWA_WINDOW_CORNER_PREFERENCE: u32 = 33;
    const DWMWA_BORDER_COLOR: u32 = 34;
    const DWMWA_CAPTION_COLOR: u32 = 35;
    const DWMWA_SYSTEMBACKDROP_TYPE: u32 = 38;
    const DWMWA_COLOR_DEFAULT: u32 = 0xFFFF_FFFD;
    const DWMWCP_ROUND: i32 = 2;
    const DWMSBT_NONE: i32 = 1;

    #[repr(C)]
    struct MARGINS {
        cx_left_width: i32,
        cx_right_width: i32,
        cy_top_height: i32,
        cy_bottom_height: i32,
    }

    static MAIN_HWND: AtomicIsize = AtomicIsize::new(0);
    static LAST_DARK_INIT: AtomicBool = AtomicBool::new(false);
    static LAST_DARK_VAL: AtomicBool = AtomicBool::new(true);
    static LAST_MICA_INIT: AtomicBool = AtomicBool::new(false);
    static LAST_MICA_VAL: AtomicBool = AtomicBool::new(false);
    static THUMB_EVENTS: Mutex<Vec<u16>> = Mutex::new(Vec::new());

    #[link(name = "comctl32")]
    unsafe extern "system" {
        fn SetWindowSubclass(
            hWnd: HWND,
            pfnSubclass: Option<SubclassProc>,
            uIdSubclass: usize,
            dwRefData: usize,
        ) -> BOOL;
        fn RemoveWindowSubclass(
            hWnd: HWND,
            pfnSubclass: Option<SubclassProc>,
            uIdSubclass: usize,
        ) -> BOOL;
        fn DefSubclassProc(hWnd: HWND, uMsg: UINT, wParam: WPARAM, lParam: LPARAM) -> LRESULT;
    }

    #[link(name = "user32")]
    unsafe extern "system" {
        fn GetWindowLongW(hWnd: HWND, nIndex: i32) -> i32;
        fn SetWindowLongW(hWnd: HWND, nIndex: i32, dwNewLong: i32) -> i32;
        fn SetWindowPos(
            hWnd: HWND,
            hWndInsertAfter: HWND,
            x: i32,
            y: i32,
            cx: i32,
            cy: i32,
            uFlags: u32,
        ) -> BOOL;
    }

    #[link(name = "dwmapi")]
    unsafe extern "system" {
        fn DwmSetWindowAttribute(
            hwnd: HWND,
            dwAttribute: u32,
            pvAttribute: *const c_void,
            cbAttribute: u32,
        ) -> i32;
        fn DwmExtendFrameIntoClientArea(hwnd: HWND, pMarInset: *const MARGINS) -> i32;
    }

    unsafe extern "system" fn subclass_proc(
        hwnd: HWND,
        u_msg: UINT,
        w_param: WPARAM,
        l_param: LPARAM,
        _u_id_subclass: usize,
        _dw_ref_data: usize,
    ) -> LRESULT {
        match u_msg {
            WM_ERASEBKGND => 1,
            WM_NCPAINT => 0,
            WM_NCACTIVATE => {
                // lParam == -1 tells Win32 DefWindowProcW not to repaint the non-client caption bar,
                // while still letting winit track activation state.
                unsafe { DefSubclassProc(hwnd, u_msg, w_param, -1) }
            }
            WM_SETICON | WM_SETTEXT => {
                // Temporarily mask WS_CAPTION so DefWindowProcW updates the icon/title for the
                // taskbar & Alt-Tab without invoking UserPaintCaption over our custom title bar.
                let style = unsafe { GetWindowLongW(hwnd, GWL_STYLE) };
                let has_caption = (style & WS_CAPTION) != 0;
                if has_caption {
                    unsafe { SetWindowLongW(hwnd, GWL_STYLE, style & !WS_CAPTION) };
                }
                let res = unsafe { DefSubclassProc(hwnd, u_msg, w_param, l_param) };
                if has_caption {
                    unsafe { SetWindowLongW(hwnd, GWL_STYLE, style) };
                }
                res
            }
            WM_COMMAND => {
                if ((w_param >> 16) & 0xFFFF) == THBN_CLICKED {
                    let btn_id = (w_param & 0xFFFF) as u16;
                    if let Ok(mut q) = THUMB_EVENTS.lock() {
                        q.push(btn_id);
                    }
                    return 0;
                }
                unsafe { DefSubclassProc(hwnd, u_msg, w_param, l_param) }
            }
            WM_NCDESTROY => {
                unsafe { RemoveWindowSubclass(hwnd, Some(subclass_proc), SUBCLASS_ID) };
                MAIN_HWND
                    .compare_exchange(hwnd, 0, Ordering::SeqCst, Ordering::SeqCst)
                    .ok();
                unsafe { DefSubclassProc(hwnd, u_msg, w_param, l_param) }
            }
            _ => unsafe { DefSubclassProc(hwnd, u_msg, w_param, l_param) },
        }
    }

    fn apply_dwm_dark(hwnd: HWND, dark: bool) {
        let val: i32 = if dark { 1 } else { 0 };
        let corners: i32 = DWMWCP_ROUND;
        // COLORREF 0x00BBGGRR: crisp subtle graphite 1px border on Windows 11 dark windows.
        let border_color: u32 = if dark {
            0x0038_3434
        } else {
            DWMWA_COLOR_DEFAULT
        };
        let caption_color: u32 = if dark {
            0x0014_1212
        } else {
            DWMWA_COLOR_DEFAULT
        };
        unsafe {
            DwmSetWindowAttribute(
                hwnd,
                DWMWA_USE_IMMERSIVE_DARK_MODE,
                (&val as *const i32).cast::<c_void>(),
                std::mem::size_of::<i32>() as u32,
            );
            DwmSetWindowAttribute(
                hwnd,
                DWMWA_WINDOW_CORNER_PREFERENCE,
                (&corners as *const i32).cast::<c_void>(),
                std::mem::size_of::<i32>() as u32,
            );
            DwmSetWindowAttribute(
                hwnd,
                DWMWA_BORDER_COLOR,
                (&border_color as *const u32).cast::<c_void>(),
                std::mem::size_of::<u32>() as u32,
            );
            DwmSetWindowAttribute(
                hwnd,
                DWMWA_CAPTION_COLOR,
                (&caption_color as *const u32).cast::<c_void>(),
                std::mem::size_of::<u32>() as u32,
            );
        }
    }

    pub fn is_mica_supported() -> bool {
        use windows::Win32::System::SystemInformation::OSVERSIONINFOW;
        #[link(name = "ntdll")]
        unsafe extern "system" {
            fn RtlGetVersion(lpVersionInformation: *mut OSVERSIONINFOW) -> i32;
        }
        unsafe {
            let mut info = OSVERSIONINFOW {
                dwOSVersionInfoSize: std::mem::size_of::<OSVERSIONINFOW>() as u32,
                ..Default::default()
            };
            if RtlGetVersion(&mut info) == 0 {
                // Windows 11 22H2+ (build 22621+) reliably supports `DWMWA_SYSTEMBACKDROP_TYPE` Mica.
                info.dwMajorVersion >= 10 && info.dwBuildNumber >= 22621
            } else {
                false
            }
        }
    }

    fn apply_dwm_backdrop(hwnd: HWND, _mica: bool) {
        if !is_mica_supported() {
            return;
        }
        // Keep DWM backdrop disabled on opaque GL windows so Windows 11 Mica does not tint
        // the 1px non-client top seam light/white.
        let val: i32 = DWMSBT_NONE;
        unsafe {
            DwmSetWindowAttribute(
                hwnd,
                DWMWA_SYSTEMBACKDROP_TYPE,
                (&val as *const i32).cast::<c_void>(),
                std::mem::size_of::<i32>() as u32,
            );
        }
    }

    pub fn install(hwnd: isize, dark: bool) {
        if hwnd == 0 {
            return;
        }
        let prev = MAIN_HWND.swap(hwnd, Ordering::SeqCst);
        if prev != hwnd {
            unsafe {
                SetWindowSubclass(hwnd, Some(subclass_proc), SUBCLASS_ID, 0);
                apply_dwm_dark(hwnd, dark);
                apply_dwm_backdrop(hwnd, true);
                let shadow_margins = MARGINS {
                    cx_left_width: 0,
                    cx_right_width: 0,
                    cy_top_height: 0,
                    cy_bottom_height: 1,
                };
                DwmExtendFrameIntoClientArea(hwnd, &shadow_margins);
                SetWindowPos(
                    hwnd,
                    0,
                    0,
                    0,
                    0,
                    0,
                    SWP_NOMOVE | SWP_NOSIZE | SWP_NOZORDER | SWP_NOACTIVATE | SWP_FRAMECHANGED,
                );
            }
            LAST_DARK_VAL.store(dark, Ordering::SeqCst);
            LAST_DARK_INIT.store(true, Ordering::SeqCst);
            LAST_MICA_VAL.store(true, Ordering::SeqCst);
            LAST_MICA_INIT.store(true, Ordering::SeqCst);
        } else {
            set_dark_mode(dark);
        }
    }

    pub fn set_dark_mode(dark: bool) {
        let hwnd = MAIN_HWND.load(Ordering::SeqCst);
        if hwnd == 0 {
            return;
        }
        let was_init = LAST_DARK_INIT.swap(true, Ordering::SeqCst);
        let prev_dark = LAST_DARK_VAL.swap(dark, Ordering::SeqCst);
        if !was_init || prev_dark != dark {
            apply_dwm_dark(hwnd, dark);
        }
    }

    pub fn set_backdrop(mica: bool) {
        let hwnd = MAIN_HWND.load(Ordering::SeqCst);
        if hwnd == 0 {
            return;
        }
        let was_init = LAST_MICA_INIT.swap(true, Ordering::SeqCst);
        let prev_mica = LAST_MICA_VAL.swap(mica, Ordering::SeqCst);
        if !was_init || prev_mica != mica {
            apply_dwm_backdrop(hwnd, mica);
        }
    }

    pub fn drain_thumb_buttons() -> Vec<u16> {
        THUMB_EVENTS
            .lock()
            .map(|mut q| std::mem::take(&mut *q))
            .unwrap_or_default()
    }
}

#[cfg(not(windows))]
mod imp {
    pub fn install(_hwnd: isize, _dark: bool) {}
    pub fn set_dark_mode(_dark: bool) {}
    pub fn set_backdrop(_mica: bool) {}
    pub fn is_mica_supported() -> bool {
        false
    }
    pub fn drain_thumb_buttons() -> Vec<u16> {
        Vec::new()
    }
}

pub use imp::{drain_thumb_buttons, install, is_mica_supported, set_backdrop, set_dark_mode};
