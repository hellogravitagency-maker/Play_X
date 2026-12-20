#![windows_subsystem = "windows"]

use playx::{app, installer, installer_ui, mpv_loader, settings, win_assoc};

use eframe::egui;
use std::path::PathBuf;

fn main() -> eframe::Result<()> {
    let mut screenshot: Option<PathBuf> = None;
    let mut shoot_out: Option<PathBuf> = None;
    let mut open: Option<PathBuf> = None;
    let mut demo_mode = false;
    let mut legacy_engine = false;
    let mut showcase = false;
    let mut maximized = false;
    let mut topmost = false;
    let mut initial_sheet: Option<String> = None;
    let mut initial_theme: Option<settings::ThemeMode> = None;
    let mut register_icons = false;
    let mut unregister_icons = false;
    let mut set_default = false;
    let mut wizard_mode: Option<installer::WizardMode> = None;
    let mut install_dir_override: Option<PathBuf> = None;
    let mut installer_step: Option<installer_ui::WizardStep> = None;
    let mut args = std::env::args().skip(1);
    while let Some(a) = args.next() {
        if a == "--screenshot" {
            screenshot = args.next().map(PathBuf::from);
        } else if a == "--shoot" {
            shoot_out = args.next().map(PathBuf::from);
            showcase = true;
        } else if a == "--demo" {
            demo_mode = true;
        } else if a == "--legacy-engine" {
            legacy_engine = true;
        } else if a == "--showcase" {
            showcase = true;
        } else if a == "--maximized" {
            maximized = true;
        } else if a == "--topmost" {
            topmost = true;
        } else if a == "--register-icons" {
            register_icons = true;
        } else if a == "--unregister-icons" {
            unregister_icons = true;
        } else if a == "--set-default" {
            set_default = true;
        } else if a == "--install" || a == "--setup" {
            wizard_mode = Some(installer::WizardMode::Install);
        } else if a == "--uninstall" {
            wizard_mode = Some(installer::WizardMode::Uninstall);
        } else if a == "--install-dir" || a == "--uninstall-dir" {
            install_dir_override = args.next().map(PathBuf::from);
        } else if a == "--installer-step" {
            if let Some(s) = args.next() {
                installer_step = installer_ui::WizardStep::from_cli(&s);
            }
        } else if a == "--sheet" {
            initial_sheet = args.next();
        } else if a == "--theme" {
            if let Some(t) = args.next() {
                initial_theme = match t.to_lowercase().as_str() {
                    "white" | "light" => Some(settings::ThemeMode::White),
                    "dark" | "black" => Some(settings::ThemeMode::Dark),
                    "system" => Some(settings::ThemeMode::System),
                    _ => None,
                };
            }
        } else if a == "--" {
            if let Some(next_path) = args.next() {
                open = Some(PathBuf::from(next_path));
            }
        } else if !a.starts_with("--") {
            let normalized = if let Some(stripped) = a.strip_prefix("file:///") {
                stripped.replace('/', "\\")
            } else {
                a
            };
            open = Some(PathBuf::from(normalized));
        }
    }

    if register_icons || set_default {
        if let Err(err) = win_assoc::apply_video_icons() {
            eprintln!("Failed to register GX Player video icons: {err}");
            std::process::exit(1);
        }
        if set_default {
            if let Err(err) = win_assoc::open_default_apps_settings() {
                eprintln!("Failed to open Windows Default Apps: {err}");
                std::process::exit(1);
            }
        }
        return Ok(());
    }
    if unregister_icons {
        if let Err(err) = win_assoc::remove_video_icons() {
            eprintln!("Failed to remove GX Player video icons: {err}");
            std::process::exit(1);
        }
        return Ok(());
    }

    if wizard_mode.is_none() && open.is_none() && screenshot.is_none() && shoot_out.is_none() {
        if let Ok(exe) = std::env::current_exe() {
            wizard_mode = installer::mode_from_exe_name(&exe);
        }
    }

    // Never crash with a Windows "libmpv-2.dll was not found" popup when launched standalone
    // (e.g. a single GX-Player.exe sent via Telegram/browser). If libmpv-2.dll is missing
    // everywhere, open the Setup Wizard so it can install GX Player and fetch the engine cleanly.
    if wizard_mode.is_none() && !legacy_engine && screenshot.is_none() && shoot_out.is_none() {
        if mpv_loader::ensure_loaded().is_err() {
            wizard_mode = Some(installer::WizardMode::Install);
        }
    }

    if let Some(mode) = wizard_mode {
        let title = match mode {
            installer::WizardMode::Install => "GX Player Setup",
            installer::WizardMode::Uninstall => "Uninstall GX Player",
        };
        let mut viewport = egui::ViewportBuilder::default()
            .with_title(title)
            .with_decorations(false)
            .with_resizable(false)
            .with_inner_size([installer_ui::WIZARD_WIDTH, installer_ui::WIZARD_HEIGHT])
            .with_min_inner_size([installer_ui::WIZARD_WIDTH, installer_ui::WIZARD_HEIGHT]);
        let icon_bytes: &[u8] = if matches!(initial_theme, Some(settings::ThemeMode::White)) {
            include_bytes!("../assets/playx_icon_white.png")
        } else {
            include_bytes!("../assets/playx_icon.png")
        };
        if let Ok(icon) = eframe::icon_data::from_png_bytes(icon_bytes) {
            viewport = viewport.with_icon(std::sync::Arc::new(icon));
        }
        if screenshot.is_some() {
            viewport = viewport.with_active(false);
            #[cfg(windows)]
            {
                viewport = viewport.with_window_level(egui::WindowLevel::AlwaysOnBottom);
            }
        }
        let options = eframe::NativeOptions {
            viewport,
            centered: true,
            renderer: eframe::Renderer::Glow,
            ..Default::default()
        };
        return eframe::run_native(
            title,
            options,
            Box::new(move |cc| {
                Ok(Box::new(installer_ui::InstallerApp::new(
                    cc,
                    mode,
                    install_dir_override,
                    initial_theme,
                    installer_step,
                    screenshot,
                )))
            }),
        );
    }

    let win_size = if shoot_out.is_some() {
        [1536.0, 864.0]
    } else {
        [1360.0, 820.0]
    };
    let mut viewport = egui::ViewportBuilder::default()
        .with_title("GX Player")
        .with_decorations(false)
        .with_inner_size(win_size)
        .with_min_inner_size([560.0, 340.0])
        .with_drag_and_drop(true);
    if maximized && shoot_out.is_none() {
        viewport = viewport.with_maximized(true);
    }
    if topmost && shoot_out.is_none() {
        viewport = viewport.with_window_level(egui::WindowLevel::AlwaysOnTop);
    }
    let icon_bytes: &[u8] = if matches!(initial_theme, Some(settings::ThemeMode::White)) {
        include_bytes!("../assets/playx_icon_white.png")
    } else {
        include_bytes!("../assets/playx_icon.png")
    };
    if let Ok(icon) = eframe::icon_data::from_png_bytes(icon_bytes) {
        viewport = viewport.with_icon(std::sync::Arc::new(icon));
    }
    if screenshot.is_some() || shoot_out.is_some() {
        viewport = viewport.with_active(false);
        #[cfg(windows)]
        {
            viewport = viewport.with_window_level(egui::WindowLevel::AlwaysOnBottom);
        }
    }
    #[allow(unused_mut)]
    let mut options = eframe::NativeOptions {
        viewport,
        renderer: eframe::Renderer::Glow,
        ..Default::default()
    };
    #[cfg(target_os = "macos")]
    if screenshot.is_some() || shoot_out.is_some() {
        options.event_loop_builder = Some(Box::new(|b| {
            use winit::platform::macos::EventLoopBuilderExtMacOS;
            b.with_activate_ignoring_other_apps(false);
        }));
    }
    eframe::run_native(
        "GX Player",
        options,
        Box::new(move |cc| {
            Ok(Box::new(app::PlayerApp::new_with_engine(
                cc,
                screenshot,
                shoot_out,
                open,
                demo_mode,
                showcase,
                initial_sheet,
                initial_theme,
                legacy_engine,
            )))
        }),
    )
}
