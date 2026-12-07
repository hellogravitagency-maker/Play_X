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

    type HWND = isize;
    type UINT = u32;
    type WPARAM = usize;
    type LPARAM = isize;
    type LRESULT = isize;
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
    const WM_SETTEXT: UINT = 0x000C;
    const WM_SETICON: UINT = 0x0080;
    const WM_NCDESTROY: UINT = 0x0082;
    const WM_NCPAINT: UINT = 0x0085;
    const WM_NCACTIVATE: UINT = 0x0086;

    const SWP_NOSIZE: u32 = 0x0001;
    const SWP_NOMOVE: u32 = 0x0002;
    const SWP_NOZORDER: u32 = 0x0004;
    const SWP_NOACTIVATE: u32 = 0x0010;
    const SWP_FRAMECHANGED: u32 = 0x0020;

    const DWMWA_USE_IMMERSIVE_DARK_MODE: u32 = 20;

    static MAIN_HWND: AtomicIsize = AtomicIsize::new(0);
    static LAST_DARK_INIT: AtomicBool = AtomicBool::new(false);
    static LAST_DARK_VAL: AtomicBool = AtomicBool::new(true);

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
            WM_NCDESTROY => {
                unsafe { RemoveWindowSubclass(hwnd, Some(subclass_proc), SUBCLASS_ID) };
                MAIN_HWND.compare_exchange(hwnd, 0, Ordering::SeqCst, Ordering::SeqCst).ok();
                unsafe { DefSubclassProc(hwnd, u_msg, w_param, l_param) }
            }
            _ => unsafe { DefSubclassProc(hwnd, u_msg, w_param, l_param) },
        }
    }

    fn apply_dwm_dark(hwnd: HWND, dark: bool) {
        let val: i32 = if dark { 1 } else { 0 };
        unsafe {
            DwmSetWindowAttribute(
                hwnd,
                DWMWA_USE_IMMERSIVE_DARK_MODE,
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
}

#[cfg(not(windows))]
mod imp {
    pub fn install(_hwnd: isize, _dark: bool) {}
    pub fn set_dark_mode(_dark: bool) {}
}

pub use imp::{install, set_dark_mode};
