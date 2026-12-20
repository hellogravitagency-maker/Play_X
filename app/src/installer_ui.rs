//! Minimal Setup & Uninstall wizard widget for GX Player Desktop.
//!
//! Styled with GX Player's Echo Calm palette (`ui_kit.rs`, Inter variable font,
//! pure-black dark / crisp white light mode, custom borderless window frame via `win_frame`).

use crate::installer::{
    self, available_disk_bytes, detect_existing_version, estimate_required_bytes, format_bytes,
    launch_exe, locate_source_dll, open_folder, run_install_job, run_uninstall_job,
    validate_install_dir, InstallEvent, InstallOptions, InstallPreset, InstallSummary,
    UninstallEvent, UninstallOutcome, WizardMode, APP_EXE_NAME, APP_NAME, APP_VERSION,
    LICENSE_TEXT, NOTICE_TEXT, PRIVACY_TEXT, TERMS_TEXT,
};
use crate::settings::{Settings, ThemeMode};
use crate::ui_kit::{self as k, Icon};
use eframe::egui::{
    self, pos2, vec2, Align, Align2, Color32, FontFamily, FontId, Id, Layout, Margin, Rect,
    RichText, Sense, Stroke, StrokeKind, Ui, ViewportCommand,
};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::mpsc::{self, Receiver};
use std::sync::Arc;
use std::thread;

pub const WIZARD_WIDTH: f32 = 548.0;
pub const WIZARD_HEIGHT: f32 = 548.0;
const TITLEBAR_HEIGHT: f32 = 40.0;
const FOOTER_HEIGHT: f32 = 66.0;
const SIDE_PAD: f32 = 34.0;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum WizardStep {
    Welcome,
    License,
    Components,
    Location,
    Installing,
    Finish,
    UninstallConfirm,
    Uninstalling,
    UninstallFinish,
}

impl WizardStep {
    pub fn from_cli(raw: &str) -> Option<Self> {
        match raw.trim().to_ascii_lowercase().as_str() {
            "welcome" | "setup" => Some(Self::Welcome),
            "license" | "terms" => Some(Self::License),
            "components" | "options" | "customize" => Some(Self::Components),
            "location" | "folder" => Some(Self::Location),
            "installing" | "progress" => Some(Self::Installing),
            "finish" | "done" => Some(Self::Finish),
            "uninstall" | "uninstall-confirm" => Some(Self::UninstallConfirm),
            "uninstalling" => Some(Self::Uninstalling),
            "uninstall-finish" => Some(Self::UninstallFinish),
            _ => None,
        }
    }
}

pub struct InstallerApp {
    step: WizardStep,
    dark: bool,
    source_exe: PathBuf,
    source_dll: Option<PathBuf>,
    required_bytes: u64,
    exe_size: u64,
    dll_size: u64,

    // Install configuration
    opts: InstallOptions,
    dir_text: String,
    legal_tab: usize,

    // Install execution state
    progress: f32,
    step_label: String,
    step_detail: String,
    logs: Vec<String>,
    show_details: bool,
    install_error: Option<String>,
    install_summary: Option<InstallSummary>,
    install_rx: Option<Receiver<InstallEvent>>,
    cancel_flag: Option<Arc<AtomicBool>>,

    // Uninstall configuration & execution state
    uninstall_dir: PathBuf,
    uninstall_version: String,
    uninstall_delete_prefs: bool,
    uninstall_rx: Option<Receiver<UninstallEvent>>,
    uninstall_outcome: Option<UninstallOutcome>,
    uninstall_error: Option<String>,

    // Optional automated screenshot capture
    screenshot_path: Option<PathBuf>,
    screenshot_frames: u32,
    screenshot_requested: bool,
}

impl InstallerApp {
    pub fn new(
        cc: &eframe::CreationContext<'_>,
        mode: WizardMode,
        initial_install_dir: Option<PathBuf>,
        initial_theme: Option<ThemeMode>,
        initial_step: Option<WizardStep>,
        screenshot_path: Option<PathBuf>,
    ) -> Self {
        let system_dark = cc.egui_ctx.global_style().visuals.dark_mode;
        k::setup_style(&cc.egui_ctx);
        let settings = Settings::load();
        let tm = initial_theme.unwrap_or(settings.theme_mode);
        let dark = match tm {
            ThemeMode::White => false,
            ThemeMode::Dark => true,
            ThemeMode::System => system_dark,
        };
        k::set_accent_color(settings.accent_color);
        k::set_card_color(settings.card_color);
        k::apply_theme(&cc.egui_ctx, dark);

        #[cfg(windows)]
        {
            use raw_window_handle::{HasWindowHandle, RawWindowHandle};
            if let Ok(handle) = cc.window_handle() {
                if let RawWindowHandle::Win32(h) = handle.as_raw() {
                    crate::win_frame::install(h.hwnd.get(), dark);
                }
            }
        }

        let source_exe = std::env::current_exe().unwrap_or_else(|_| PathBuf::from(APP_EXE_NAME));
        Self::build_state(
            mode,
            dark,
            source_exe,
            initial_install_dir,
            initial_step,
            screenshot_path,
        )
    }

    pub fn new_for_test(
        ctx: &egui::Context,
        mode: WizardMode,
        initial_step: Option<WizardStep>,
    ) -> Self {
        k::setup_style(ctx);
        k::apply_theme(ctx, true);
        let mut app = Self::build_state(
            mode,
            true,
            PathBuf::from(r"P:\Craft\Play-x\GX-Player.exe"),
            Some(PathBuf::from(r"C:\Users\Demo\AppData\Local\Programs\GX Player")),
            initial_step,
            None,
        );
        app.required_bytes = 158 * 1024 * 1024;
        app.exe_size = 36 * 1024 * 1024;
        app.dll_size = 121 * 1024 * 1024;
        if app.step == WizardStep::Installing {
            app.progress = 0.68;
            app.step_label = "Copying libmpv-2.dll…".into();
            app.step_detail = "82.4 MB / 121.0 MB".into();
            app.logs = vec![
                "Output folder: C:\\Users\\Demo\\AppData\\Local\\Programs\\GX Player".into(),
                "Installed GX-Player.exe.".into(),
                "Copying libmpv-2.dll…".into(),
            ];
        }
        if app.step == WizardStep::Finish {
            app.install_summary = Some(InstallSummary {
                install_dir: app.opts.install_dir.clone(),
                exe_path: app.opts.install_dir.join(APP_EXE_NAME),
                version: APP_VERSION.to_string(),
                bytes_installed: 157 * 1024 * 1024,
                shortcuts_created: 3,
                file_associations_registered: true,
                context_menu_registered: true,
                in_place_repair: false,
            });
        }
        if app.step == WizardStep::UninstallFinish {
            app.uninstall_outcome = Some(UninstallOutcome {
                scheduled_self_cleanup: true,
                removed_files: 6,
                removed_shortcuts: 3,
                removed_preferences: false,
            });
        }
        app
    }

    fn build_state(
        mode: WizardMode,
        dark: bool,
        source_exe: PathBuf,
        initial_install_dir: Option<PathBuf>,
        initial_step: Option<WizardStep>,
        screenshot_path: Option<PathBuf>,
    ) -> Self {
        let source_dll = locate_source_dll(&source_exe);
        let exe_size = std::fs::metadata(&source_exe).map(|m| m.len()).unwrap_or(0);
        let dll_size = source_dll
            .as_ref()
            .and_then(|p| std::fs::metadata(p).ok())
            .map(|m| m.len())
            .unwrap_or(0);
        let required_bytes = estimate_required_bytes(&source_exe, source_dll.as_deref());

        let manifest = installer::current_install_manifest();
        let default_dir = initial_install_dir
            .clone()
            .or_else(|| manifest.as_ref().map(|m| PathBuf::from(&m.install_dir)))
            .unwrap_or_else(installer::default_install_dir);

        let mut opts = InstallOptions::default();
        opts.install_dir = default_dir.clone();
        opts.preset = InstallPreset::Full;

        let uninstall_dir = initial_install_dir
            .or_else(|| manifest.as_ref().map(|m| PathBuf::from(&m.install_dir)))
            .or_else(|| source_exe.parent().map(Path::to_path_buf))
            .unwrap_or_else(installer::default_install_dir);
        let uninstall_version = manifest
            .as_ref()
            .map(|m| m.version.clone())
            .or_else(|| detect_existing_version(&uninstall_dir).filter(|v| v != "existing"))
            .unwrap_or_else(|| APP_VERSION.to_string());

        let step = match initial_step {
            Some(WizardStep::Location) => WizardStep::Components,
            Some(s) => s,
            None => match mode {
                WizardMode::Install => WizardStep::Welcome,
                WizardMode::Uninstall => WizardStep::UninstallConfirm,
            },
        };

        let mut app = Self {
            step,
            dark,
            source_exe,
            source_dll,
            required_bytes,
            exe_size,
            dll_size,
            dir_text: opts.install_dir.to_string_lossy().into_owned(),
            opts,
            legal_tab: 0,
            progress: 0.0,
            step_label: "Preparing setup…".into(),
            step_detail: String::new(),
            logs: Vec::new(),
            show_details: false,
            install_error: None,
            install_summary: None,
            install_rx: None,
            cancel_flag: None,
            uninstall_dir,
            uninstall_version,
            uninstall_delete_prefs: false,
            uninstall_rx: None,
            uninstall_outcome: None,
            uninstall_error: None,
            screenshot_path,
            screenshot_frames: 0,
            screenshot_requested: false,
        };
        if app.screenshot_path.is_some() && app.step == WizardStep::Installing {
            app.progress = 0.68;
            app.step_label = "Copying libmpv-2.dll…".into();
            app.step_detail = "82.4 / 121.0 MB".into();
            app.logs = vec![
                format!("Output folder: {}", app.opts.install_dir.display()),
                "Disk space check passed.".into(),
                format!("Installed {APP_EXE_NAME}."),
                "Copying libmpv-2.dll…".into(),
            ];
        } else if app.screenshot_path.is_some() && app.step == WizardStep::Finish {
            app.install_summary = Some(InstallSummary {
                install_dir: app.opts.install_dir.clone(),
                exe_path: app.opts.install_dir.join(APP_EXE_NAME),
                version: APP_VERSION.to_string(),
                bytes_installed: app.exe_size.saturating_add(app.dll_size),
                shortcuts_created: 3,
                file_associations_registered: true,
                context_menu_registered: true,
                in_place_repair: false,
            });
        } else if app.screenshot_path.is_some() && app.step == WizardStep::UninstallFinish {
            app.uninstall_outcome = Some(UninstallOutcome {
                scheduled_self_cleanup: true,
                removed_files: 6,
                removed_shortcuts: 3,
                removed_preferences: false,
            });
        }
        app
    }

    pub fn ui_headless(&mut self, ui: &mut Ui) {
        self.render_root(ui);
    }

    fn toggle_theme(&mut self, ctx: &egui::Context) {
        self.dark = !self.dark;
        k::apply_theme(ctx, self.dark);
        crate::win_frame::set_dark_mode(self.dark);
    }

    fn pick_install_folder(&mut self) {
        let start = PathBuf::from(self.dir_text.trim());
        let mut dlg = rfd::FileDialog::new().set_title("Choose GX Player Folder");
        if start.is_dir() {
            dlg = dlg.set_directory(&start);
        } else if let Some(parent) = start.parent().filter(|p| p.is_dir()) {
            dlg = dlg.set_directory(parent);
        }
        if let Some(picked) = dlg.pick_folder() {
            let final_path = if picked
                .file_name()
                .is_some_and(|n| n.eq_ignore_ascii_case(APP_NAME))
            {
                picked
            } else {
                picked.join(APP_NAME)
            };
            self.dir_text = final_path.to_string_lossy().into_owned();
            self.opts.install_dir = final_path;
            self.install_error = None;
        }
    }

    fn start_install(&mut self) {
        let candidate = PathBuf::from(self.dir_text.trim());
        self.opts.install_dir = candidate;
        if let Err(err) = validate_install_dir(&self.opts.install_dir) {
            self.install_error = Some(err);
            self.step = WizardStep::Components;
            return;
        }
        self.install_error = None;
        self.install_summary = None;
        self.logs.clear();
        self.progress = 0.02;
        self.step_label = "Preparing…".into();
        self.step_detail.clear();
        self.step = WizardStep::Installing;

        let cancel = Arc::new(AtomicBool::new(false));
        let (tx, rx) = mpsc::channel();
        self.cancel_flag = Some(cancel.clone());
        self.install_rx = Some(rx);
        let opts = self.opts.clone();
        let src = self.source_exe.clone();
        thread::spawn(move || run_install_job(opts, src, cancel, tx));
    }

    fn start_uninstall(&mut self) {
        self.uninstall_error = None;
        self.uninstall_outcome = None;
        self.logs.clear();
        self.progress = 0.04;
        self.step_label = "Starting uninstall…".into();
        self.step_detail.clear();
        self.step = WizardStep::Uninstalling;

        let (tx, rx) = mpsc::channel();
        self.uninstall_rx = Some(rx);
        let dir = self.uninstall_dir.clone();
        let del_prefs = self.uninstall_delete_prefs;
        thread::spawn(move || run_uninstall_job(dir, del_prefs, tx));
    }

    fn poll_workers(&mut self, ctx: &egui::Context) {
        let mut need_repaint = false;
        let mut done_install = false;
        if let Some(rx) = &self.install_rx {
            while let Ok(ev) = rx.try_recv() {
                need_repaint = true;
                match ev {
                    InstallEvent::Progress {
                        fraction,
                        step_label,
                        detail,
                    } => {
                        self.progress = fraction.clamp(0.0, 1.0);
                        self.step_label = step_label;
                        self.step_detail = detail;
                    }
                    InstallEvent::Log(line) => self.logs.push(line),
                    InstallEvent::Done(res) => {
                        done_install = true;
                        match res {
                            Ok(summary) => {
                                self.progress = 1.0;
                                self.install_summary = Some(summary);
                                self.step = WizardStep::Finish;
                            }
                            Err(err) => {
                                self.install_error = Some(err.clone());
                                self.logs.push(format!("ERROR: {err}"));
                                self.step_label = "Setup stopped".into();
                            }
                        }
                    }
                }
            }
        }
        if done_install {
            self.install_rx = None;
            self.cancel_flag = None;
        }

        let mut done_uninstall = false;
        if let Some(rx) = &self.uninstall_rx {
            while let Ok(ev) = rx.try_recv() {
                need_repaint = true;
                match ev {
                    UninstallEvent::Progress {
                        fraction,
                        step_label,
                    } => {
                        self.progress = fraction.clamp(0.0, 1.0);
                        self.step_label = step_label;
                    }
                    UninstallEvent::Log(line) => self.logs.push(line),
                    UninstallEvent::Done(res) => {
                        done_uninstall = true;
                        match res {
                            Ok(outcome) => {
                                self.progress = 1.0;
                                self.uninstall_outcome = Some(outcome);
                                self.step = WizardStep::UninstallFinish;
                            }
                            Err(err) => {
                                self.uninstall_error = Some(err.clone());
                                self.logs.push(format!("ERROR: {err}"));
                                self.step_label = "Uninstall failed".into();
                            }
                        }
                    }
                }
            }
        }
        if done_uninstall {
            self.uninstall_rx = None;
        }

        if need_repaint || self.install_rx.is_some() || self.uninstall_rx.is_some() {
            ctx.request_repaint_after(std::time::Duration::from_millis(32));
        }
    }

    fn handle_screenshot(&mut self, ctx: &egui::Context) {
        let Some(out_path) = self.screenshot_path.clone() else {
            return;
        };
        self.screenshot_frames += 1;
        if !self.screenshot_requested && self.screenshot_frames >= 4 {
            self.screenshot_requested = true;
            ctx.send_viewport_cmd(ViewportCommand::Screenshot(Default::default()));
        }
        let img = ctx.input(|i| {
            i.events.iter().find_map(|e| match e {
                egui::Event::Screenshot { image, .. } => Some(image.clone()),
                _ => None,
            })
        });
        if let Some(image) = img {
            if let Some(parent) = out_path.parent() {
                let _ = std::fs::create_dir_all(parent);
            }
            let w = image.size[0] as u32;
            let h = image.size[1] as u32;
            let mut rgba = Vec::with_capacity(image.pixels.len() * 4);
            for c in &image.pixels {
                rgba.extend_from_slice(&[c.r(), c.g(), c.b(), c.a()]);
            }
            if let Some(buf) = image::RgbaImage::from_raw(w, h, rgba) {
                let _ = buf.save(&out_path);
            }
            ctx.send_viewport_cmd(ViewportCommand::Close);
        } else if self.screenshot_frames > 120 {
            ctx.send_viewport_cmd(ViewportCommand::Close);
        } else {
            ctx.request_repaint();
        }
    }

    fn finish_and_close(&self, ctx: &egui::Context) {
        if let Some(summary) = &self.install_summary {
            if self.opts.open_default_apps_on_finish {
                let _ = crate::win_assoc::open_default_apps_settings();
            }
            if self.opts.launch_on_finish {
                let _ = launch_exe(&summary.exe_path, &[]);
            }
        }
        ctx.send_viewport_cmd(ViewportCommand::Close);
    }

    fn render_root(&mut self, ui: &mut Ui) {
        let ctx = ui.ctx().clone();
        let rect = ui.max_rect();

        // Clean pure canvas background.
        ui.painter().rect_filled(rect, 0.0, k::bg());

        // Minimal top window controls bar (draggable).
        self.render_titlebar(ui, rect, &ctx);

        let footer_rect = Rect::from_min_max(
            pos2(rect.left(), rect.bottom() - FOOTER_HEIGHT),
            rect.max,
        );
        let body_rect = Rect::from_min_max(
            pos2(rect.left() + SIDE_PAD, rect.top() + TITLEBAR_HEIGHT + 2.0),
            pos2(rect.right() - SIDE_PAD, footer_rect.top() - 12.0),
        );

        ui.scope_builder(egui::UiBuilder::new().max_rect(body_rect), |ui| {
            match self.step {
                WizardStep::Welcome => self.view_setup(ui),
                WizardStep::Components | WizardStep::Location => self.view_options(ui),
                WizardStep::License => self.view_license(ui),
                WizardStep::Installing => self.view_installing(ui),
                WizardStep::Finish => self.view_finish(ui),
                WizardStep::UninstallConfirm => self.view_uninstall_confirm(ui),
                WizardStep::Uninstalling => self.view_uninstalling(ui),
                WizardStep::UninstallFinish => self.view_uninstall_finish(ui),
            }
        });

        self.render_footer(ui, footer_rect, &ctx);

        // Whisper-thin outer frame border so the window floats cleanly on dark or light desktops.
        let border = if k::is_dark() {
            Color32::from_rgba_unmultiplied(255, 255, 255, 22)
        } else {
            Color32::from_rgba_unmultiplied(0, 0, 0, 20)
        };
        ui.painter().rect_stroke(
            rect.shrink(0.5),
            0.0,
            Stroke::new(1.0, border),
            StrokeKind::Inside,
        );
    }

    fn render_titlebar(&mut self, ui: &mut Ui, rect: Rect, ctx: &egui::Context) {
        let bar_r = Rect::from_min_max(rect.min, pos2(rect.right(), rect.top() + TITLEBAR_HEIGHT));
        let btn_w = 32.0;
        let close_r = Rect::from_min_size(pos2(bar_r.right() - btn_w - 8.0, bar_r.top() + 7.0), vec2(btn_w, 26.0));
        let min_r = Rect::from_min_size(pos2(close_r.left() - btn_w - 2.0, bar_r.top() + 7.0), vec2(btn_w, 26.0));
        let theme_r = Rect::from_min_size(pos2(min_r.left() - 30.0, bar_r.top() + 7.0), vec2(26.0, 26.0));

        // Drag anywhere across the empty header.
        let drag_r = Rect::from_min_max(bar_r.min, pos2(theme_r.left() - 6.0, bar_r.bottom()));
        let drag = ui.interact(drag_r, Id::new("gx-wiz-drag"), Sense::click_and_drag());
        if drag.drag_started_by(egui::PointerButton::Primary) {
            ctx.send_viewport_cmd(ViewportCommand::StartDrag);
        }

        // Back button on subviews (Options / License) directly in top-left for instant clarity.
        if matches!(self.step, WizardStep::Components | WizardStep::Location | WizardStep::License) {
            let back_r = Rect::from_min_size(pos2(bar_r.left() + 18.0, bar_r.top() + 7.0), vec2(66.0, 26.0));
            let b_resp = ui.interact(back_r, Id::new("gx-wiz-top-back"), Sense::click());
            if b_resp.hovered() {
                ui.painter().rect_filled(back_r, 8.0, k::sidebar_row_hover());
            }
            let fg = if b_resp.hovered() { k::text() } else { k::text2() };
            k::paint_icon(
                ui.painter(),
                Icon::Back,
                Rect::from_center_size(pos2(back_r.left() + 14.0, back_r.center().y), vec2(12.0, 12.0)),
                fg,
            );
            ui.painter().text(
                pos2(back_r.left() + 26.0, back_r.center().y),
                Align2::LEFT_CENTER,
                "Back",
                FontId::new(12.5, k::semibold()),
                fg,
            );
            if b_resp.clicked() {
                self.install_error = None;
                self.step = WizardStep::Welcome;
            }
        }

        // Theme toggle.
        let t_resp = ui.interact(theme_r, Id::new("gx-wiz-theme"), Sense::click());
        if t_resp.hovered() {
            ui.painter().rect_filled(theme_r, 7.0, k::sidebar_row_hover());
        }
        k::paint_icon(
            ui.painter(),
            if self.dark { Icon::Sun } else { Icon::Moon },
            Rect::from_center_size(theme_r.center(), vec2(13.0, 13.0)),
            if t_resp.hovered() { k::text() } else { k::text3() },
        );
        if t_resp
            .on_hover_text(if self.dark { "Light theme" } else { "Dark theme" })
            .clicked()
        {
            self.toggle_theme(ctx);
        }

        // Minimize.
        let m_resp = ui.interact(min_r, Id::new("gx-wiz-min"), Sense::click());
        if m_resp.hovered() {
            ui.painter().rect_filled(min_r, 7.0, k::sidebar_row_hover());
        }
        let mc = min_r.center();
        ui.painter().line_segment(
            [pos2(mc.x - 4.5, mc.y), pos2(mc.x + 4.5, mc.y)],
            Stroke::new(1.2, if m_resp.hovered() { k::text() } else { k::text3() }),
        );
        if m_resp.clicked() {
            ctx.send_viewport_cmd(ViewportCommand::Minimized(true));
        }

        // Close.
        let busy = matches!(self.step, WizardStep::Installing | WizardStep::Uninstalling)
            && (self.install_rx.is_some() || self.uninstall_rx.is_some());
        let c_resp = ui.interact(close_r, Id::new("gx-wiz-close"), Sense::click());
        if c_resp.hovered() {
            ui.painter().rect_filled(
                close_r,
                7.0,
                if busy {
                    Color32::from_rgba_unmultiplied(255, 69, 58, 36)
                } else {
                    k::sys_red()
                },
            );
        }
        k::paint_icon(
            ui.painter(),
            Icon::Close,
            Rect::from_center_size(close_r.center(), vec2(11.0, 11.0)),
            if c_resp.hovered() && !busy {
                Color32::WHITE
            } else {
                k::text3()
            },
        );
        if c_resp.clicked() {
            if self.step == WizardStep::Installing && self.install_rx.is_some() {
                if let Some(flag) = &self.cancel_flag {
                    flag.store(true, Ordering::Relaxed);
                }
            } else if !busy {
                ctx.send_viewport_cmd(ViewportCommand::Close);
            }
        }
    }

    fn view_setup(&mut self, ui: &mut Ui) {
        let existing = detect_existing_version(&self.opts.install_dir);
        let subtitle = if let Some(ver) = existing.as_deref() {
            if ver == "existing" {
                format!("v{APP_VERSION}  ·  Existing install found")
            } else {
                format!("v{ver} installed  ·  Update or repair")
            }
        } else if self.source_dll.is_some() {
            format!("v{APP_VERSION}  ·  {}", format_bytes(self.required_bytes))
        } else {
            format!("v{APP_VERSION}  ·  Downloads engine (~48 MB)")
        };

        ui.vertical_centered(|ui| {
            ui.add_space(10.0);
            let (badge_r, _) = ui.allocate_exact_size(vec2(58.0, 58.0), Sense::hover());
            k::paint_brand_badge(ui.painter(), badge_r);
            ui.add_space(14.0);
            ui.label(
                RichText::new(APP_NAME)
                    .size(26.0)
                    .family(k::semibold())
                    .color(k::text()),
            );
            ui.add_space(3.0);
            ui.label(RichText::new(subtitle).size(13.0).color(k::text2()));
        });

        ui.add_space(22.0);

        // Single calm grouped options card.
        let card_w = ui.available_width();
        surface_card(ui, card_w, |ui, inner_w| {
            // Row 1: Install location + quiet Change link.
            let full_path = self.dir_text.trim().to_string();
            let short_path = compact_path(&full_path);
            let (r, resp) = ui.allocate_exact_size(vec2(inner_w, 42.0), Sense::hover());
            ui.painter().text(
                pos2(r.left() + 4.0, r.center().y - 7.5),
                Align2::LEFT_CENTER,
                "Install to",
                FontId::new(13.0, k::semibold()),
                k::text(),
            );
            ui.painter().text(
                pos2(r.left() + 4.0, r.center().y + 9.0),
                Align2::LEFT_CENTER,
                &short_path,
                FontId::new(11.5, FontFamily::Monospace),
                k::text3(),
            );
            let _ = resp.on_hover_text(&full_path);
            if text_action_at(ui, pos2(r.right() - 4.0, r.center().y), "Change", "wiz-change-loc") {
                self.pick_install_folder();
            }

            row_divider(ui, inner_w);

            // Row 2: Desktop & Start Menu shortcuts.
            let mut shortcuts_on = self.opts.desktop_shortcut && self.opts.start_menu_shortcut;
            if toggle_row(
                ui,
                inner_w,
                "Shortcuts",
                Some("Start Menu and Desktop"),
                &mut shortcuts_on,
                "wiz-toggle-shortcuts",
            ) {
                self.opts.start_menu_shortcut = shortcuts_on;
                self.opts.desktop_shortcut = shortcuts_on;
                self.opts.sync_preset();
            }

            row_divider(ui, inner_w);

            // Row 3: File associations & icons.
            let mut assoc_on = self.opts.file_associations;
            if toggle_row(
                ui,
                inner_w,
                "Video icons & Open With",
                Some("MP4, MKV, AVI, MOV, WebM"),
                &mut assoc_on,
                "wiz-toggle-assoc",
            ) {
                self.opts.file_associations = assoc_on;
                self.opts.context_menu = assoc_on;
                self.opts.sync_preset();
            }

            row_divider(ui, inner_w);

            // Row 4: More options chevron.
            if nav_row(ui, inner_w, "More options", "Context menu, reset & location", "wiz-more-opts") {
                self.step = WizardStep::Components;
            }
        });

        ui.add_space(12.0);
        ui.vertical_centered(|ui| {
            let note = if self.source_dll.is_some() {
                "Per-user install · No admin required"
            } else {
                "Standalone build · libmpv-2.dll installs automatically"
            };
            ui.label(RichText::new(note).size(11.5).color(k::text3()));
        });
    }

    fn view_options(&mut self, ui: &mut Ui) {
        ui.add_space(4.0);
        ui.label(
            RichText::new("Setup Options")
                .size(21.0)
                .family(k::semibold())
                .color(k::text()),
        );
        ui.add_space(14.0);

        let card_w = ui.available_width();
        surface_card(ui, card_w, |ui, inner_w| {
            ui.label(
                RichText::new("INSTALL FOLDER")
                    .size(10.0)
                    .monospace()
                    .color(k::text3()),
            );
            ui.add_space(6.0);
            ui.horizontal(|ui| {
                let input_w = (inner_w - 86.0).max(160.0);
                let mut changed = false;
                egui::Frame::new()
                    .fill(if k::is_dark() {
                        Color32::from_rgb(24, 24, 29)
                    } else {
                        k::bg()
                    })
                    .stroke(Stroke::new(1.0, subtle_line()))
                    .corner_radius(9.0)
                    .inner_margin(Margin::symmetric(10, 7))
                    .show(ui, |ui| {
                        ui.set_width((input_w - 20.0).max(120.0));
                        let r = ui.add(
                            egui::TextEdit::singleline(&mut self.dir_text)
                                .font(FontId::new(11.0, FontFamily::Monospace))
                                .text_color(k::text())
                                .frame(egui::Frame::NONE)
                                .desired_width(ui.available_width()),
                        );
                        changed = r.changed();
                    });
                if changed {
                    self.install_error = None;
                }
                ui.add_space(6.0);
                if compact_button(ui, "Browse", false) {
                    self.pick_install_folder();
                }
            });
            ui.add_space(5.0);
            let candidate = PathBuf::from(self.dir_text.trim());
            let dir_err = validate_install_dir(&candidate).err();
            let avail = if dir_err.is_none() {
                available_disk_bytes(&candidate)
            } else {
                None
            };
            if let Some(err) = self.install_error.as_deref().or(dir_err.as_deref()) {
                ui.label(RichText::new(err).size(11.0).color(k::sys_red()));
            } else {
                let free_txt = avail.map(format_bytes).unwrap_or_else(|| "—".into());
                ui.label(
                    RichText::new(format!(
                        "{} required  ·  {} free",
                        format_bytes(self.required_bytes),
                        free_txt
                    ))
                    .size(11.0)
                    .monospace()
                    .color(k::text3()),
                );
            }
        });

        ui.add_space(12.0);

        surface_card(ui, card_w, |ui, inner_w| {
            let mut changed = false;
            changed |= toggle_row(
                ui,
                inner_w,
                "Start Menu shortcuts",
                None,
                &mut self.opts.start_menu_shortcut,
                "opt-start-menu",
            );
            row_divider(ui, inner_w);
            changed |= toggle_row(
                ui,
                inner_w,
                "Desktop shortcut",
                None,
                &mut self.opts.desktop_shortcut,
                "opt-desktop",
            );
            row_divider(ui, inner_w);
            changed |= toggle_row(
                ui,
                inner_w,
                "Video file icons & Open With",
                None,
                &mut self.opts.file_associations,
                "opt-assoc",
            );
            row_divider(ui, inner_w);
            changed |= toggle_row(
                ui,
                inner_w,
                "Context menu (\"Play with GX Player\")",
                None,
                &mut self.opts.context_menu,
                "opt-ctx",
            );
            row_divider(ui, inner_w);
            changed |= toggle_row(
                ui,
                inner_w,
                "Reset previous settings",
                None,
                &mut self.opts.reset_preferences,
                "opt-reset",
            );
            if changed {
                self.opts.sync_preset();
            }
        });
    }

    fn view_license(&mut self, ui: &mut Ui) {
        ui.add_space(4.0);
        ui.label(
            RichText::new("Terms & Notices")
                .size(21.0)
                .family(k::semibold())
                .color(k::text()),
        );
        ui.add_space(10.0);

        ui.horizontal(|ui| {
            ui.spacing_mut().item_spacing.x = 6.0;
            for (idx, lbl) in ["Terms", "License", "Privacy", "Notices"].iter().enumerate() {
                if k::chip(ui, lbl, self.legal_tab == idx).clicked() {
                    self.legal_tab = idx;
                }
            }
        });
        ui.add_space(10.0);

        let body = match self.legal_tab {
            0 => TERMS_TEXT,
            1 => LICENSE_TEXT,
            2 => PRIVACY_TEXT,
            _ => NOTICE_TEXT,
        };
        let box_h = (ui.available_height() - 34.0).max(160.0);
        let box_w = (ui.available_width() - 24.0).max(200.0);
        egui::Frame::new()
            .fill(k::card())
            .stroke(Stroke::new(1.0, subtle_line()))
            .corner_radius(14.0)
            .inner_margin(Margin::same(12))
            .show(ui, |ui| {
                ui.set_width(box_w);
                ui.set_height(box_h);
                egui::ScrollArea::vertical()
                    .id_salt(("wiz-legal-scroll", self.legal_tab))
                    .auto_shrink([false, false])
                    .show(ui, |ui| {
                        render_legal_text(ui, body);
                    });
            });
    }

    fn view_installing(&mut self, ui: &mut Ui) {
        let failed = self.install_error.is_some();
        ui.vertical_centered(|ui| {
            ui.add_space(if self.show_details { 12.0 } else { 42.0 });
            let (badge_r, _) = ui.allocate_exact_size(vec2(52.0, 52.0), Sense::hover());
            k::paint_brand_badge(ui.painter(), badge_r);
            ui.add_space(14.0);
            ui.label(
                RichText::new(if failed {
                    "Installation stopped"
                } else {
                    "Installing GX Player…"
                })
                .size(21.0)
                .family(k::semibold())
                .color(k::text()),
            );
            ui.add_space(4.0);
            ui.label(
                RichText::new(if failed {
                    "Review the message below to try again."
                } else {
                    "This usually takes just a few seconds."
                })
                .size(12.5)
                .color(k::text2()),
            );
        });

        ui.add_space(if self.show_details { 18.0 } else { 28.0 });

        let card_w = ui.available_width();
        surface_card(ui, card_w, |ui, _inner_w| {
            ui.horizontal(|ui| {
                ui.label(
                    RichText::new(&self.step_label)
                        .size(13.0)
                        .family(k::semibold())
                        .color(k::text()),
                );
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    ui.label(
                        RichText::new(format!("{:.0}%", self.progress * 100.0))
                            .size(12.0)
                            .monospace()
                            .color(k::text2()),
                    );
                });
            });
            ui.add_space(10.0);
            paint_progress_bar(
                ui,
                self.progress,
                if failed { k::sys_red() } else { k::accent() },
            );
            if !self.step_detail.is_empty() {
                ui.add_space(7.0);
                ui.label(
                    RichText::new(&self.step_detail)
                        .size(11.0)
                        .monospace()
                        .color(k::text3()),
                );
            }
        });

        if let Some(err) = &self.install_error {
            ui.add_space(10.0);
            ui.add(
                egui::Label::new(RichText::new(err).size(12.0).color(k::sys_red())).wrap(),
            );
            if err.contains("libmpv-2.dll") {
                ui.add_space(8.0);
                if compact_button(ui, "Locate libmpv-2.dll…", false) {
                    if let Some(picked) = rfd::FileDialog::new()
                        .set_title("Select libmpv-2.dll")
                        .add_filter("libmpv DLL", &["dll"])
                        .pick_file()
                    {
                        if crate::mpv_loader::is_valid_pe_dll(&picked) {
                            let dest_dir = crate::mpv_loader::runtime_dir();
                            let _ = std::fs::create_dir_all(&dest_dir);
                            let dst = dest_dir.join(crate::mpv_loader::LIBMPV_DLL_NAME);
                            match std::fs::copy(&picked, &dst) {
                                Ok(_) => {
                                    self.source_dll = Some(dst);
                                    self.install_error = None;
                                    self.start_install();
                                }
                                Err(e) => {
                                    self.install_error =
                                        Some(format!("Failed to copy selected DLL: {e}"));
                                }
                            }
                        } else {
                            self.install_error =
                                Some("Selected file is not a valid libmpv-2.dll binary.".into());
                        }
                    }
                }
            }
        }

        ui.add_space(12.0);
        ui.horizontal(|ui| {
            let lbl = if self.show_details {
                "Hide details"
            } else {
                "Show details"
            };
            if inline_link(ui, lbl) {
                self.show_details = !self.show_details;
            }
        });

        if self.show_details {
            ui.add_space(8.0);
            let log_h = (ui.available_height() - 6.0).max(80.0);
            render_log_viewer(ui, "wiz-install-log", &self.logs, log_h);
        }
    }

    fn view_finish(&mut self, ui: &mut Ui) {
        ui.vertical_centered(|ui| {
            ui.add_space(30.0);
            let (ir, _) = ui.allocate_exact_size(vec2(56.0, 56.0), Sense::hover());
            let g = k::sys_green();
            ui.painter().circle_filled(
                ir.center(),
                28.0,
                Color32::from_rgba_unmultiplied(g.r(), g.g(), g.b(), if k::is_dark() { 34 } else { 24 }),
            );
            k::paint_icon(
                ui.painter(),
                Icon::Check,
                Rect::from_center_size(ir.center(), vec2(24.0, 24.0)),
                g,
            );
            ui.add_space(16.0);
            ui.label(
                RichText::new("GX Player is ready")
                    .size(24.0)
                    .family(k::semibold())
                    .color(k::text()),
            );
            ui.add_space(4.0);
            if let Some(summary) = &self.install_summary {
                ui.label(
                    RichText::new(format!(
                        "v{}  ·  {}",
                        summary.version,
                        compact_path(&summary.install_dir.to_string_lossy())
                    ))
                    .size(12.5)
                    .color(k::text2()),
                );
            }
        });

        ui.add_space(28.0);
        let card_w = ui.available_width();
        surface_card(ui, card_w, |ui, inner_w| {
            toggle_row(
                ui,
                inner_w,
                "Launch GX Player now",
                None,
                &mut self.opts.launch_on_finish,
                "fin-launch",
            );
            row_divider(ui, inner_w);
            toggle_row(
                ui,
                inner_w,
                "Set as default video player",
                Some("Opens Windows Default Apps"),
                &mut self.opts.open_default_apps_on_finish,
                "fin-default",
            );
        });

        if let Some(dir) = self.install_summary.as_ref().map(|s| s.install_dir.clone()) {
            ui.add_space(14.0);
            ui.vertical_centered(|ui| {
                if inline_link(ui, "Open install folder") {
                    open_folder(&dir);
                }
            });
        }
    }

    fn view_uninstall_confirm(&mut self, ui: &mut Ui) {
        ui.vertical_centered(|ui| {
            ui.add_space(24.0);
            let (ir, _) = ui.allocate_exact_size(vec2(56.0, 56.0), Sense::hover());
            let r_col = k::sys_red();
            ui.painter().circle_filled(
                ir.center(),
                28.0,
                Color32::from_rgba_unmultiplied(r_col.r(), r_col.g(), r_col.b(), if k::is_dark() { 34 } else { 22 }),
            );
            k::paint_icon(
                ui.painter(),
                Icon::Trash,
                Rect::from_center_size(ir.center(), vec2(22.0, 22.0)),
                r_col,
            );
            ui.add_space(16.0);
            ui.label(
                RichText::new("Uninstall GX Player?")
                    .size(23.0)
                    .family(k::semibold())
                    .color(k::text()),
            );
            ui.add_space(4.0);
            ui.label(
                RichText::new(format!(
                    "v{}  ·  {}",
                    self.uninstall_version,
                    compact_path(&self.uninstall_dir.to_string_lossy())
                ))
                .size(12.5)
                .color(k::text2()),
            );
        });

        ui.add_space(28.0);
        let card_w = ui.available_width();
        surface_card(ui, card_w, |ui, inner_w| {
            toggle_row(
                ui,
                inner_w,
                "Delete saved preferences",
                Some("Removes settings & local cache"),
                &mut self.uninstall_delete_prefs,
                "uninst-prefs",
            );
        });

        ui.add_space(14.0);
        ui.vertical_centered(|ui| {
            ui.label(
                RichText::new("Your videos and personal files are never deleted.")
                    .size(11.5)
                    .color(k::text3()),
            );
        });
    }

    fn view_uninstalling(&mut self, ui: &mut Ui) {
        let failed = self.uninstall_error.is_some();
        ui.vertical_centered(|ui| {
            ui.add_space(42.0);
            let (badge_r, _) = ui.allocate_exact_size(vec2(52.0, 52.0), Sense::hover());
            k::paint_brand_badge(ui.painter(), badge_r);
            ui.add_space(14.0);
            ui.label(
                RichText::new(if failed {
                    "Uninstall error"
                } else {
                    "Removing GX Player…"
                })
                .size(21.0)
                .family(k::semibold())
                .color(k::text()),
            );
        });

        ui.add_space(28.0);
        let card_w = ui.available_width();
        surface_card(ui, card_w, |ui, _inner_w| {
            ui.horizontal(|ui| {
                ui.label(
                    RichText::new(&self.step_label)
                        .size(13.0)
                        .family(k::semibold())
                        .color(k::text()),
                );
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    ui.label(
                        RichText::new(format!("{:.0}%", self.progress * 100.0))
                            .size(12.0)
                            .monospace()
                            .color(k::text2()),
                    );
                });
            });
            ui.add_space(10.0);
            paint_progress_bar(
                ui,
                self.progress,
                if failed { k::sys_red() } else { k::sys_orange() },
            );
        });
        if let Some(err) = &self.uninstall_error {
            ui.add_space(10.0);
            ui.add(
                egui::Label::new(RichText::new(err).size(12.0).color(k::sys_red())).wrap(),
            );
        }
    }

    fn view_uninstall_finish(&mut self, ui: &mut Ui) {
        ui.vertical_centered(|ui| {
            ui.add_space(64.0);
            let (ir, _) = ui.allocate_exact_size(vec2(56.0, 56.0), Sense::hover());
            let g = k::sys_green();
            ui.painter().circle_filled(
                ir.center(),
                28.0,
                Color32::from_rgba_unmultiplied(g.r(), g.g(), g.b(), if k::is_dark() { 34 } else { 24 }),
            );
            k::paint_icon(
                ui.painter(),
                Icon::Check,
                Rect::from_center_size(ir.center(), vec2(24.0, 24.0)),
                g,
            );
            ui.add_space(18.0);
            ui.label(
                RichText::new("GX Player removed")
                    .size(23.0)
                    .family(k::semibold())
                    .color(k::text()),
            );
            ui.add_space(8.0);
            if let Some(out) = &self.uninstall_outcome {
                ui.label(
                    RichText::new(format!(
                        "Removed {} files and {} shortcuts.",
                        out.removed_files, out.removed_shortcuts
                    ))
                    .size(12.5)
                    .color(k::text2()),
                );
                if out.scheduled_self_cleanup {
                    ui.add_space(6.0);
                    ui.label(
                        RichText::new("Final cleanup completes automatically when you close this window.")
                            .size(11.5)
                            .color(k::text3()),
                    );
                }
            }
        });
    }

    fn render_footer(&mut self, ui: &mut Ui, footer_rect: Rect, ctx: &egui::Context) {
        ui.painter().line_segment(
            [
                pos2(footer_rect.left(), footer_rect.top()),
                pos2(footer_rect.right(), footer_rect.top()),
            ],
            Stroke::new(1.0, subtle_line()),
        );
        let inner = footer_rect.shrink2(vec2(SIDE_PAD, 12.0));
        ui.scope_builder(egui::UiBuilder::new().max_rect(inner), |ui| {
            ui.horizontal_centered(|ui| {
                match self.step {
                    WizardStep::Welcome => {
                        if inline_link(ui, "Terms & Privacy") {
                            self.step = WizardStep::License;
                        }
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            if k::pill_button(ui, None, "Install", true).clicked() {
                                self.start_install();
                            }
                        });
                    }
                    WizardStep::Components | WizardStep::Location => {
                        let candidate = PathBuf::from(self.dir_text.trim());
                        let ok = validate_install_dir(&candidate).is_ok()
                            && available_disk_bytes(&candidate)
                                .is_none_or(|a| a >= self.required_bytes);
                        if inline_link(ui, "Terms & Privacy") {
                            self.step = WizardStep::License;
                        }
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            let btn = ui.add_enabled_ui(ok, |ui| {
                                k::pill_button(ui, None, "Install", ok)
                            });
                            if btn.inner.clicked() && ok {
                                self.start_install();
                            }
                        });
                    }
                    WizardStep::License => {
                        ui.label(
                            RichText::new("© 2026 Gravit")
                                .size(11.5)
                                .color(k::text3()),
                        );
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            if k::pill_button(ui, None, "Done", true).clicked() {
                                self.step = WizardStep::Welcome;
                            }
                        });
                    }
                    WizardStep::Installing => {
                        if self.install_error.is_some() {
                            if compact_button(ui, "Back", false) {
                                self.install_error = None;
                                self.step = WizardStep::Welcome;
                            }
                            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                if k::pill_button(ui, None, "Retry", true).clicked() {
                                    self.start_install();
                                }
                            });
                        } else {
                            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                if compact_button(ui, "Cancel", false) {
                                    if let Some(flag) = &self.cancel_flag {
                                        flag.store(true, Ordering::Relaxed);
                                    }
                                    self.step_label = "Cancelling…".into();
                                }
                            });
                        }
                    }
                    WizardStep::Finish => {
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            if k::pill_button(ui, None, "Finish", true).clicked() {
                                self.finish_and_close(ctx);
                            }
                        });
                    }
                    WizardStep::UninstallConfirm => {
                        if compact_button(ui, "Cancel", false) {
                            ctx.send_viewport_cmd(ViewportCommand::Close);
                        }
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            if k::pill_button(ui, None, "Uninstall", true).clicked() {
                                self.start_uninstall();
                            }
                        });
                    }
                    WizardStep::Uninstalling => {
                        if self.uninstall_error.is_some() {
                            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                if k::pill_button(ui, None, "Close", true).clicked() {
                                    ctx.send_viewport_cmd(ViewportCommand::Close);
                                }
                            });
                        } else {
                            ui.label(RichText::new("Please wait…").size(12.0).color(k::text3()));
                        }
                    }
                    WizardStep::UninstallFinish => {
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            if k::pill_button(ui, None, "Close", true).clicked() {
                                ctx.send_viewport_cmd(ViewportCommand::Close);
                            }
                        });
                    }
                }
            });
        });
    }
}

impl eframe::App for InstallerApp {
    fn ui(&mut self, ui: &mut Ui, _frame: &mut eframe::Frame) {
        let ctx = ui.ctx().clone();
        self.poll_workers(&ctx);
        self.render_root(ui);
        self.handle_screenshot(&ctx);
    }
}

fn subtle_line() -> Color32 {
    if k::is_dark() {
        Color32::from_rgba_unmultiplied(255, 255, 255, 18)
    } else {
        Color32::from_rgba_unmultiplied(0, 0, 0, 18)
    }
}

fn compact_path(raw: &str) -> String {
    let normalized = raw.replace('/', "\\");
    if let Some(idx) = normalized.find(r"\AppData\Local\") {
        return normalized[idx + r"\AppData\".len()..].to_string();
    }
    if normalized.len() <= 40 {
        return normalized;
    }
    let tail: String = normalized
        .chars()
        .rev()
        .take(36)
        .collect::<Vec<_>>()
        .into_iter()
        .rev()
        .collect();
    format!("…{tail}")
}

fn surface_card(ui: &mut Ui, width: f32, add_contents: impl FnOnce(&mut Ui, f32)) {
    let pad_x: i8 = 16;
    let pad_y: i8 = 10;
    let inner_w = (width - pad_x as f32 * 2.0).max(160.0);
    egui::Frame::new()
        .fill(k::card())
        .stroke(Stroke::new(1.0, subtle_line()))
        .corner_radius(16.0)
        .inner_margin(Margin::symmetric(pad_x, pad_y))
        .show(ui, |ui| {
            ui.set_min_width(inner_w);
            ui.set_max_width(inner_w);
            ui.spacing_mut().item_spacing.y = 2.0;
            add_contents(ui, inner_w);
        });
}

fn row_divider(ui: &mut Ui, width: f32) {
    let (r, _) = ui.allocate_exact_size(vec2(width, 9.0), Sense::hover());
    ui.painter().line_segment(
        [pos2(r.left() + 4.0, r.center().y), pos2(r.right() - 4.0, r.center().y)],
        Stroke::new(1.0, subtle_line().gamma_multiply(0.75)),
    );
}

fn toggle_row(
    ui: &mut Ui,
    width: f32,
    title: &str,
    subtitle: Option<&str>,
    on: &mut bool,
    id_salt: &str,
) -> bool {
    let h = if subtitle.is_some() { 40.0 } else { 32.0 };
    let (r, resp) = ui.allocate_exact_size(vec2(width, h), Sense::click());
    if resp.hovered() {
        ui.painter().rect_filled(r, 9.0, k::sidebar_row_hover());
    }
    let _ = id_salt;
    if let Some(sub) = subtitle {
        ui.painter().text(
            pos2(r.left() + 4.0, r.center().y - 7.5),
            Align2::LEFT_CENTER,
            title,
            FontId::new(13.0, k::semibold()),
            k::text(),
        );
        ui.painter().text(
            pos2(r.left() + 4.0, r.center().y + 8.5),
            Align2::LEFT_CENTER,
            sub,
            FontId::new(11.2, FontFamily::Proportional),
            k::text3(),
        );
    } else {
        ui.painter().text(
            pos2(r.left() + 4.0, r.center().y),
            Align2::LEFT_CENTER,
            title,
            FontId::new(12.8, FontFamily::Proportional),
            k::text(),
        );
    }

    // Minimal pill toggle switch.
    let sw_r = Rect::from_center_size(pos2(r.right() - 22.0, r.center().y), vec2(34.0, 20.0));
    let track = if *on { k::accent() } else { k::track_neutral() };
    ui.painter().rect_filled(sw_r, 10.0, track);
    let knob_x = if *on {
        sw_r.right() - 10.0
    } else {
        sw_r.left() + 10.0
    };
    let knob_col = if *on {
        k::pill_text()
    } else if k::is_dark() {
        Color32::from_rgb(200, 200, 208)
    } else {
        Color32::WHITE
    };
    ui.painter().circle_filled(pos2(knob_x, sw_r.center().y), 7.5, knob_col);

    if resp.clicked() {
        *on = !*on;
        true
    } else {
        false
    }
}

fn nav_row(ui: &mut Ui, width: f32, title: &str, subtitle: &str, _id_salt: &str) -> bool {
    let (r, resp) = ui.allocate_exact_size(vec2(width, 38.0), Sense::click());
    if resp.hovered() {
        ui.painter().rect_filled(r, 9.0, k::sidebar_row_hover());
    }
    ui.painter().text(
        pos2(r.left() + 4.0, r.center().y - 7.0),
        Align2::LEFT_CENTER,
        title,
        FontId::new(13.0, k::semibold()),
        k::text(),
    );
    ui.painter().text(
        pos2(r.left() + 4.0, r.center().y + 8.5),
        Align2::LEFT_CENTER,
        subtitle,
        FontId::new(11.2, FontFamily::Proportional),
        k::text3(),
    );
    k::paint_icon(
        ui.painter(),
        Icon::Chevron,
        Rect::from_center_size(pos2(r.right() - 12.0, r.center().y), vec2(12.0, 12.0)),
        if resp.hovered() { k::text() } else { k::text3() },
    );
    resp.clicked()
}

fn text_action_at(ui: &mut Ui, right_center: egui::Pos2, label: &str, id_salt: &str) -> bool {
    let rect = Rect::from_min_size(
        pos2(right_center.x - 62.0, right_center.y - 13.0),
        vec2(62.0, 26.0),
    );
    let resp = ui.interact(rect, Id::new(id_salt), Sense::click());
    ui.painter().rect_filled(
        rect,
        8.0,
        if resp.hovered() {
            k::track_neutral()
        } else {
            k::sidebar_row_hover()
        },
    );
    ui.painter().text(
        rect.center(),
        Align2::CENTER_CENTER,
        label,
        FontId::new(11.8, k::semibold()),
        k::text(),
    );
    resp.clicked()
}

fn inline_link(ui: &mut Ui, label: &str) -> bool {
    let resp = ui.add(
        egui::Label::new(
            RichText::new(label)
                .size(12.0)
                .color(k::text2()),
        )
        .sense(Sense::click()),
    );
    if resp.hovered() {
        let y = resp.rect.bottom() - 1.0;
        ui.painter().line_segment(
            [pos2(resp.rect.left(), y), pos2(resp.rect.right(), y)],
            Stroke::new(1.0, k::text2()),
        );
    }
    resp.clicked()
}

fn compact_button(ui: &mut Ui, label: &str, primary: bool) -> bool {
    k::chip(ui, label, primary).clicked()
}

fn paint_progress_bar(ui: &mut Ui, fraction: f32, fill: Color32) {
    let (bar, _) = ui.allocate_exact_size(vec2(ui.available_width(), 6.0), Sense::hover());
    ui.painter().rect_filled(bar, 3.0, k::track_neutral());
    let w = (bar.width() * fraction.clamp(0.0, 1.0)).max(if fraction > 0.0 { 6.0 } else { 0.0 });
    ui.painter()
        .rect_filled(Rect::from_min_size(bar.min, vec2(w, bar.height())), 3.0, fill);
}

fn render_log_viewer(ui: &mut Ui, salt: &str, logs: &[String], height: f32) {
    egui::Frame::new()
        .fill(if k::is_dark() {
            Color32::from_rgb(10, 10, 13)
        } else {
            Color32::from_rgb(245, 246, 249)
        })
        .stroke(Stroke::new(1.0, subtle_line()))
        .corner_radius(10.0)
        .inner_margin(Margin::same(10))
        .show(ui, |ui| {
            ui.set_width((ui.available_width()).max(200.0));
            ui.set_height(height);
            egui::ScrollArea::vertical()
                .id_salt(salt)
                .stick_to_bottom(true)
                .auto_shrink([false, false])
                .show(ui, |ui| {
                    for line in logs {
                        ui.label(
                            RichText::new(line)
                                .size(10.8)
                                .monospace()
                                .color(if line.starts_with("ERROR:") {
                                    k::sys_red()
                                } else {
                                    k::text2()
                                }),
                        );
                    }
                });
        });
}

fn render_legal_text(ui: &mut Ui, raw: &str) {
    for line in raw.lines() {
        let trimmed = line.trim();
        if trimmed.is_empty() {
            ui.add_space(5.0);
            continue;
        }
        if trimmed == "---" {
            ui.add_space(4.0);
            k::bento_divider(ui);
            ui.add_space(4.0);
            continue;
        }
        if let Some(h) = trimmed.strip_prefix("# ") {
            ui.label(
                RichText::new(strip_md_inline(h))
                    .size(14.0)
                    .family(k::semibold())
                    .color(k::text()),
            );
            ui.add_space(2.0);
        } else if let Some(h) = trimmed.strip_prefix("## ") {
            ui.add_space(4.0);
            ui.label(
                RichText::new(strip_md_inline(h))
                    .size(12.5)
                    .family(k::semibold())
                    .color(k::text()),
            );
        } else if let Some(item) = trimmed.strip_prefix("- ") {
            ui.add(
                egui::Label::new(
                    RichText::new(format!("• {}", strip_md_inline(item)))
                        .size(11.4)
                        .color(k::text2()),
                )
                .wrap(),
            );
        } else {
            ui.add(
                egui::Label::new(
                    RichText::new(strip_md_inline(trimmed))
                        .size(11.4)
                        .color(k::text2()),
                )
                .wrap(),
            );
        }
    }
}

fn strip_md_inline(s: &str) -> String {
    s.replace("**", "").replace('`', "")
}
