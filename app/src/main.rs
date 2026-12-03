#![windows_subsystem = "windows"]

mod app;
mod demo;
mod home_ui;
mod inspector_ui;
mod jam;
mod jam_ui;
mod mechanics;
mod media;
mod settings;
mod subtitles;
mod ui_kit;

use eframe::egui;
use std::path::PathBuf;

fn main() -> eframe::Result<()> {
    let mut screenshot: Option<PathBuf> = None;
    let mut open: Option<PathBuf> = None;
    let mut demo_mode = false;
    let mut initial_sheet: Option<String> = None;
    let mut initial_theme: Option<settings::ThemeMode> = None;
    let mut args = std::env::args().skip(1);
    while let Some(a) = args.next() {
        if a == "--screenshot" {
            screenshot = args.next().map(PathBuf::from);
        } else if a == "--demo" {
            demo_mode = true;
        } else if a == "--sheet" {
            initial_sheet = args.next();
        } else if a == "--theme" {
            if let Some(t) = args.next() {
                initial_theme = match t.to_lowercase().as_str() {
                    "white" | "light" => Some(settings::ThemeMode::White),
                    "dark" => Some(settings::ThemeMode::Dark),
                    "system" => Some(settings::ThemeMode::System),
                    _ => None,
                };
            }
        } else if !a.starts_with("--") {
            open = Some(PathBuf::from(a));
        }
    }

    let mut viewport = egui::ViewportBuilder::default()
        .with_title("GX Player")
        .with_inner_size([1360.0, 820.0])
        .with_min_inner_size([560.0, 340.0])
        .with_drag_and_drop(true);
    if let Ok(icon) = eframe::icon_data::from_png_bytes(include_bytes!("../assets/playx_icon.png")) {
        viewport = viewport.with_icon(std::sync::Arc::new(icon));
    }
    if screenshot.is_some() {
        viewport = viewport.with_active(false);
        #[cfg(windows)]
        {
            viewport = viewport.with_window_level(egui::WindowLevel::AlwaysOnBottom);
        }
    }
    #[allow(unused_mut)]
    let mut options = eframe::NativeOptions { viewport, ..Default::default() };
    #[cfg(target_os = "macos")]
    if screenshot.is_some() {
        options.event_loop_builder = Some(Box::new(|b| {
            use winit::platform::macos::EventLoopBuilderExtMacOS;
            b.with_activate_ignoring_other_apps(false);
        }));
    }
    eframe::run_native(
        "GX Player",
        options,
        Box::new(move |cc| Ok(Box::new(app::PlayerApp::new(cc, screenshot, open, demo_mode, initial_sheet, initial_theme)))),
    )
}
