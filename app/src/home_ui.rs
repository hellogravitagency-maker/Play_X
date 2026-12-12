//! Desktop Home Workspace, Explorer, Favorites, Recent, and System Settings (Apple White & Black).

use crate::app::{ExplorerSubfolder, FolderSummary, PlayerApp, SettingsPage};
use crate::demo;
use crate::jam::DesktopJamController;
use crate::mechanics as m;
use crate::media;
use crate::settings::{
    HomeViewTab, LibraryCategory, LoopMode, SmartPlaylist, SortMode, ThemeMode, VideoDisplayMode,
    VideoViewMode,
};
use crate::ui_kit::{self as k, Icon};
use crate::update;
use eframe::egui::{
    self, pos2, vec2, Align, Align2, Color32, FontId, Layout, Rect, RichText, Sense, Stroke,
    TextureHandle, Ui, UiBuilder,
};
use std::path::{Path, PathBuf};

#[derive(Clone, Copy, PartialEq, Eq)]
enum VideoAction {
    Play,
    PlayStart,
    ToggleFav,
    ToggleSelect,
    MoveToPrivate,
    MoveToRecycleBin,
    CopyPath,
    Reveal,
}

#[derive(Clone)]
enum FolderAction {
    ToggleSelect(PathBuf),
    Play(PathBuf),
    ToggleNomedia(PathBuf),
    MoveToPrivate(PathBuf),
    MoveToRecycleBin(PathBuf),
    Exclude(PathBuf),
    Properties(PathBuf),
}

impl PlayerApp {
    pub(crate) fn home_rail_ui(&mut self, ui: &mut Ui) {
        let collapsed = ui.available_width() < 120.0;
        let drives = self.drive_summaries();
        let quick = self.quick_access_dirs();
        let total_n = self.items.len();

        if collapsed {
            let dark = k::is_dark();
            let win_w = ui
                .ctx()
                .input(|i| i.viewport().inner_rect)
                .map_or_else(|| ui.ctx().content_rect().width(), |r| r.width());
            let can_expand = win_w >= 640.0;
            ui.vertical_centered(|ui| {
                ui.spacing_mut().item_spacing.y = 6.0;
                let (badge_rect, _) = ui.allocate_exact_size(vec2(30.0, 30.0), Sense::hover());
                k::paint_brand_badge(ui.painter(), badge_rect);
                if can_expand
                    && k::icon_button(ui, Icon::Sidebar, 32.0, false, "Show sidebar").clicked()
                {
                    self.s.home_rail_collapsed = false;
                    if win_w < crate::gx_tokens::size::SIDEBAR_COLLAPSE_WIDTH {
                        self.home_rail_force_open = true;
                    }
                    self.s.save();
                }
                k::bento_divider(ui);
            });

            let footer_h = 96.0;
            let scroll_h = (ui.available_height() - footer_h).max(120.0);
            ui.allocate_ui_with_layout(
                vec2(ui.available_width(), scroll_h),
                Layout::top_down(Align::Center),
                |ui| {
                    ui.spacing_mut().item_spacing.y = 4.0;
                    egui::ScrollArea::vertical()
                        .id_salt("home-rail-collapsed-scroll")
                        .auto_shrink([false, false])
                        .scroll_bar_visibility(egui::scroll_area::ScrollBarVisibility::AlwaysHidden)
                        .show(ui, |ui| {
                            ui.vertical_centered(|ui| {
                                ui.spacing_mut().item_spacing.y = 4.0;
                                if rail_nav_row(
                                    ui,
                                    Icon::Home,
                                    "Home",
                                    "",
                                    self.s.home_view == HomeViewTab::Explorer,
                                    true,
                                    true,
                                )
                                .clicked()
                                {
                                    self.switch_home_view(HomeViewTab::Explorer);
                                }
                                if rail_nav_row(
                                    ui,
                                    Icon::VideoFile,
                                    "Library",
                                    "",
                                    matches!(
                                        self.s.home_view,
                                        HomeViewTab::AllVideos | HomeViewTab::Folders
                                    ),
                                    true,
                                    true,
                                )
                                .clicked()
                                {
                                    self.switch_home_view(HomeViewTab::AllVideos);
                                }
                                if DesktopJamController::is_configured()
                                    && rail_nav_row(
                                        ui,
                                        Icon::Groups,
                                        "Together",
                                        "",
                                        self.s.home_view == HomeViewTab::WatchTogether,
                                        true,
                                        true,
                                    )
                                    .clicked()
                                {
                                    self.switch_home_view(HomeViewTab::WatchTogether);
                                }
                                if rail_nav_row(
                                    ui,
                                    Icon::Link,
                                    "Network shares",
                                    "",
                                    self.s.home_view == HomeViewTab::NetworkShares,
                                    true,
                                    true,
                                )
                                .clicked()
                                {
                                    self.switch_home_view(HomeViewTab::NetworkShares);
                                }
                                if rail_nav_row(
                                    ui,
                                    Icon::Trash,
                                    "Recycle Bin",
                                    "",
                                    self.s.home_view == HomeViewTab::RecycleBin,
                                    true,
                                    true,
                                )
                                .clicked()
                                {
                                    self.refresh_recycle_bin();
                                    self.switch_home_view(HomeViewTab::RecycleBin);
                                }
                                if rail_nav_row(
                                    ui,
                                    Icon::Download,
                                    "Downloader",
                                    "",
                                    self.s.home_view == HomeViewTab::Downloader,
                                    true,
                                    true,
                                )
                                .clicked()
                                {
                                    self.switch_home_view(HomeViewTab::Downloader);
                                }
                                if rail_nav_row(
                                    ui,
                                    Icon::Eye,
                                    "Hidden & Status",
                                    "",
                                    self.s.home_view == HomeViewTab::HiddenStatus,
                                    true,
                                    true,
                                )
                                .clicked()
                                {
                                    self.switch_home_view(HomeViewTab::HiddenStatus);
                                    self.refresh_hidden_and_statuses(ui.ctx());
                                }
                            });
                        });
                },
            );

            ui.vertical_centered(|ui| {
                ui.spacing_mut().item_spacing.y = 6.0;
                k::bento_divider(ui);
                if rail_nav_row(
                    ui,
                    Icon::Settings,
                    "Settings",
                    "",
                    self.s.home_view == HomeViewTab::Settings,
                    true,
                    true,
                )
                .clicked()
                {
                    self.switch_home_view(HomeViewTab::Settings);
                }
                if k::icon_button(
                    ui,
                    if dark { Icon::Sun } else { Icon::Moon },
                    32.0,
                    false,
                    if dark {
                        "Switch to White Theme"
                    } else {
                        "Switch to Black Theme"
                    },
                )
                .clicked()
                {
                    self.s.theme_mode = if dark {
                        ThemeMode::White
                    } else {
                        ThemeMode::Dark
                    };
                    self.show_home_jam_sheet = false;
                    self.s.save();
                }
            });
            return;
        }

        ui.horizontal(|ui| {
            ui.spacing_mut().item_spacing.x = 8.0;
            let (badge_rect, _) = ui.allocate_exact_size(vec2(30.0, 30.0), Sense::hover());
            k::paint_brand_badge(ui.painter(), badge_rect);
            ui.vertical(|ui| {
                ui.spacing_mut().item_spacing.y = 0.0;
                ui.set_max_width(108.0);
                ui.label(
                    RichText::new("GX Player")
                        .size(14.5)
                        .family(k::semibold())
                        .color(k::text()),
                );
                ui.add(
                    egui::Label::new(
                        RichText::new(format!(
                            "{} item{} · {} drive{}",
                            k::fmt_count(total_n),
                            if total_n == 1 { "" } else { "s" },
                            drives.len(),
                            if drives.len() == 1 { "" } else { "s" }
                        ))
                        .size(crate::gx_tokens::typography::CAPTION.size)
                        .color(k::text3()),
                    )
                    .truncate(),
                );
            });
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                ui.spacing_mut().item_spacing.x = 6.0;
                if k::icon_button(ui, Icon::Sidebar, 30.0, false, "Hide sidebar").clicked() {
                    self.s.home_rail_collapsed = true;
                    self.home_rail_force_open = false;
                    self.s.save();
                }
                let dark = k::is_dark();
                if k::icon_button(
                    ui,
                    if dark { Icon::Sun } else { Icon::Moon },
                    30.0,
                    false,
                    if dark {
                        "Switch to White Theme"
                    } else {
                        "Switch to Black Theme"
                    },
                )
                .clicked()
                {
                    self.s.theme_mode = if dark {
                        ThemeMode::White
                    } else {
                        ThemeMode::Dark
                    };
                    self.show_home_jam_sheet = false;
                    self.s.save();
                }
            });
        });
        ui.add_space(7.0);
        k::bento_divider(ui);
        ui.add_space(2.0);

        let footer_h = 128.0;
        let scroll_h = (ui.available_height() - footer_h).max(120.0);
        ui.allocate_ui_with_layout(
            vec2(ui.available_width(), scroll_h),
            Layout::top_down(Align::LEFT),
            |ui| {
                ui.spacing_mut().item_spacing.y = 2.0;
                egui::ScrollArea::vertical()
                    .id_salt("home-rail-scroll")
                    .auto_shrink([false, false])
                    .scroll_bar_visibility(egui::scroll_area::ScrollBarVisibility::AlwaysHidden)
                    .show(ui, |ui| {
                        ui.spacing_mut().item_spacing.y = 2.0;
                        k::section(ui, "WORKSPACE");
                        if rail_nav_row(
                            ui,
                            Icon::Home,
                            "Home",
                            "",
                            self.s.home_view == HomeViewTab::Explorer,
                            true,
                            false,
                        )
                        .clicked()
                        {
                            self.switch_home_view(HomeViewTab::Explorer);
                        }
                        if rail_nav_row(
                            ui,
                            Icon::VideoFile,
                            "Library",
                            &k::fmt_count(total_n),
                            matches!(
                                self.s.home_view,
                                HomeViewTab::AllVideos | HomeViewTab::Folders
                            ),
                            true,
                            false,
                        )
                        .clicked()
                        {
                            self.switch_home_view(HomeViewTab::AllVideos);
                        }
                        let jam_badge = if self.jam.snap.active {
                            if self.jam.snap.is_host {
                                "HOST"
                            } else {
                                "SYNC"
                            }
                        } else {
                            ""
                        };
                        if DesktopJamController::is_configured()
                            && rail_nav_row(
                                ui,
                                Icon::Groups,
                                "Together",
                                jam_badge,
                                self.s.home_view == HomeViewTab::WatchTogether,
                                true,
                                false,
                            )
                            .clicked()
                        {
                            self.switch_home_view(HomeViewTab::WatchTogether);
                        }

                        ui.add_space(4.0);
                        k::section(ui, "DRIVE LOCATIONS");
                        let library_drive_view = matches!(
                            self.s.home_view,
                            HomeViewTab::Folders | HomeViewTab::AllVideos
                        );
                        let at_pc = (self.s.home_view == HomeViewTab::Explorer
                            && self.explorer_dir.is_none())
                            || (library_drive_view && self.drive_filter.is_none());
                        let pc_label = if self.showcase {
                            "All Media"
                        } else {
                            "This PC"
                        };
                        if rail_nav_row(
                            ui,
                            Icon::Drive,
                            pc_label,
                            &k::fmt_count(total_n),
                            at_pc,
                            false,
                            false,
                        )
                        .clicked()
                        {
                            if library_drive_view {
                                self.drive_filter = None;
                                self.folder_filter = None;
                                self.flat_limit = 240;
                                self.show_actions_menu = false;
                                self.show_sort_menu = false;
                                self.show_home_jam_sheet = false;
                            } else {
                                self.go_explorer_dir(None);
                            }
                        }
                        for d in &drives {
                            let active = if self.s.home_view == HomeViewTab::Explorer {
                                self.explorer_dir
                                    .as_ref()
                                    .is_some_and(|cur| media::path_drive_root(cur) == d.root)
                            } else if library_drive_view {
                                self.drive_filter.as_ref() == Some(&d.root)
                            } else {
                                false
                            };
                            let clicked = ui
                                .push_id(&d.root, |ui| {
                                    rail_nav_row(
                                        ui,
                                        Icon::Drive,
                                        &d.label,
                                        &k::fmt_count(d.video_count),
                                        active,
                                        false,
                                        false,
                                    )
                                    .clicked()
                                })
                                .inner;
                            if clicked {
                                if library_drive_view {
                                    self.drive_filter = Some(d.root.clone());
                                    self.folder_filter = None;
                                    self.flat_limit = 240;
                                    self.show_actions_menu = false;
                                    self.show_sort_menu = false;
                                    self.show_home_jam_sheet = false;
                                } else {
                                    self.go_explorer_dir(Some(d.root.clone()));
                                }
                            }
                        }
                        let net_count_badge = if self.s.network_servers.is_empty() {
                            String::new()
                        } else {
                            self.s.network_servers.len().to_string()
                        };
                        if rail_nav_row(
                            ui,
                            Icon::Link,
                            "Network shares",
                            &net_count_badge,
                            self.s.home_view == HomeViewTab::NetworkShares,
                            true,
                            false,
                        )
                        .clicked()
                        {
                            self.switch_home_view(HomeViewTab::NetworkShares);
                        }
                        let bin_badge = if self.recycle_bin_entries.is_empty() {
                            String::new()
                        } else {
                            self.recycle_bin_entries.len().to_string()
                        };
                        if rail_nav_row(
                            ui,
                            Icon::Trash,
                            "Recycle Bin",
                            &bin_badge,
                            self.s.home_view == HomeViewTab::RecycleBin,
                            true,
                            false,
                        )
                        .clicked()
                        {
                            self.refresh_recycle_bin();
                            self.switch_home_view(HomeViewTab::RecycleBin);
                        }
                        let dl_active_n = self
                            .download_jobs
                            .iter()
                            .filter(|j| {
                                matches!(
                                    j.status,
                                    crate::link_downloader::DownloadStatus::Queued
                                        | crate::link_downloader::DownloadStatus::Resolving
                                        | crate::link_downloader::DownloadStatus::Downloading
                                )
                            })
                            .count();
                        let dl_badge = if dl_active_n > 0 {
                            dl_active_n.to_string()
                        } else {
                            String::new()
                        };
                        if rail_nav_row(
                            ui,
                            Icon::Download,
                            "Downloader",
                            &dl_badge,
                            self.s.home_view == HomeViewTab::Downloader,
                            true,
                            false,
                        )
                        .clicked()
                        {
                            self.switch_home_view(HomeViewTab::Downloader);
                        }
                        if rail_nav_row(
                            ui,
                            Icon::Eye,
                            "Hidden & Status",
                            "",
                            self.s.home_view == HomeViewTab::HiddenStatus,
                            true,
                            false,
                        )
                        .clicked()
                        {
                            self.switch_home_view(HomeViewTab::HiddenStatus);
                            self.refresh_hidden_and_statuses(ui.ctx());
                        }

                        if !quick.is_empty() {
                            ui.add_space(4.0);
                            k::section(ui, "PINNED FOLDERS");
                            for (label, path, count) in quick {
                                let active = self.s.home_view == HomeViewTab::Explorer
                                    && self.explorer_dir.as_ref() == Some(&path);
                                let clicked = ui
                                    .push_id(&path, |ui| {
                                        rail_nav_row(
                                            ui,
                                            Icon::Folder,
                                            &label,
                                            &k::fmt_count(count),
                                            active,
                                            false,
                                            false,
                                        )
                                        .clicked()
                                    })
                                    .inner;
                                if clicked {
                                    self.go_explorer_dir(Some(path));
                                }
                            }
                        }
                    });
            },
        );

        ui.add_space(4.0);
        if rail_nav_row(
            ui,
            Icon::Settings,
            "Settings",
            "",
            self.s.home_view == HomeViewTab::Settings,
            true,
            false,
        )
        .clicked()
        {
            self.switch_home_view(HomeViewTab::Settings);
        }
        let has_upd = self.update_available.is_some();
        let upd_label = if has_upd {
            "Update Ready"
        } else {
            "Show Update"
        };
        let upd_tag = if let Some(info) = &self.update_available {
            format!("v{}", info.version_name)
        } else {
            format!("v{}", update::CURRENT_VERSION)
        };
        if rail_nav_row(
            ui,
            if has_upd {
                Icon::Download
            } else {
                Icon::Sparkles
            },
            upd_label,
            &upd_tag,
            has_upd || self.show_current_update,
            false,
            false,
        )
        .clicked()
        {
            if has_upd {
                self.show_update_dialog = true;
            } else {
                self.show_current_update = true;
            }
        }
        ui.add_space(6.0);
        let btn_w = ((ui.available_width() - 8.0) * 0.5).floor();
        ui.horizontal(|ui| {
            ui.spacing_mut().item_spacing.x = 8.0;
            if k::chip_fixed_icon(
                ui,
                Some(Icon::FolderPlus),
                "Folder",
                btn_w,
                false,
                k::text(),
            )
            .clicked()
            {
                if let Some(dir) = rfd::FileDialog::new().pick_folder() {
                    self.open_path(&dir);
                    if matches!(
                        self.s.home_view,
                        HomeViewTab::Settings | HomeViewTab::WatchTogether
                    ) {
                        self.go_explorer_dir(Some(dir));
                    }
                }
            }
            if k::chip_fixed_icon(
                ui,
                Some(Icon::Refresh),
                if self.scan_rx.is_some() {
                    "Scanning"
                } else {
                    "Rescan"
                },
                btn_w,
                self.scan_rx.is_some(),
                k::text(),
            )
            .clicked()
            {
                self.rescan();
            }
        });
        ui.add_space(4.0);
    }

    fn new_folder_dialog_card(&mut self, ui: &mut Ui) {
        if !self.show_new_folder {
            return;
        }
        let base_label = if self.showcase {
            "Studio Library".to_string()
        } else {
            self.explorer_dir
                .as_ref()
                .or_else(|| self.s.folders.first())
                .map(|p| p.display().to_string())
                .unwrap_or_else(|| "Library".into())
        };
        k::bento_frame().show(ui, |ui| {
            ui.horizontal(|ui| {
                ui.label(
                    RichText::new("New Folder")
                        .size(13.5)
                        .family(k::semibold())
                        .color(k::text()),
                );
                ui.label(
                    RichText::new(format!("in {base_label}"))
                        .size(11.5)
                        .color(k::text3()),
                );
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    if k::chip(ui, "Cancel", false).clicked() {
                        self.show_new_folder = false;
                        self.new_folder_name.clear();
                    }
                    if k::chip(ui, "Create", true).clicked()
                        && !self.new_folder_name.trim().is_empty()
                    {
                        let name = self.new_folder_name.clone();
                        self.create_new_folder(&name);
                        self.show_new_folder = false;
                        self.new_folder_name.clear();
                    }
                });
            });
            ui.add_space(6.0);
            let edit_resp = k::text_input_box(
                ui,
                &mut self.new_folder_name,
                "Folder name…",
                ui.available_width(),
            );
            if edit_resp.lost_focus()
                && ui.input(|i| i.key_pressed(egui::Key::Enter))
                && !self.new_folder_name.trim().is_empty()
            {
                let name = self.new_folder_name.clone();
                self.create_new_folder(&name);
                self.show_new_folder = false;
                self.new_folder_name.clear();
            }
        });
        ui.add_space(8.0);
    }

    fn selection_action_bar(&mut self, ui: &mut Ui) {
        let folder_n = self.selected_folders.len();
        let video_n = self.selected_videos.len();
        let item_keys = self.selected_item_keys();
        let total_items = item_keys.len();

        k::bento_frame().show(ui, |ui| {
            ui.horizontal_wrapped(|ui| {
                ui.spacing_mut().item_spacing = vec2(8.0, 6.0);
                let label = if folder_n > 0 && video_n > 0 {
                    format!(
                        "{folder_n} folder(s) · {video_n} video(s) selected ({total_items} total)"
                    )
                } else if folder_n > 0 {
                    format!("{folder_n} folder(s) selected ({total_items} video(s))")
                } else if video_n > 0 {
                    format!("{video_n} video(s) selected")
                } else {
                    "Selection mode · Click folders or videos to select".to_string()
                };
                ui.label(
                    RichText::new(label)
                        .size(13.0)
                        .family(k::semibold())
                        .color(k::text()),
                );
                if total_items > 0
                    && k::chip_icon(ui, Icon::Play, "Play", true, k::pill_text()).clicked()
                {
                    self.play_selected();
                }
                if folder_n > 0 {
                    let all_hidden = self
                        .selected_folders
                        .iter()
                        .all(|f| Self::folder_has_nomedia(f));
                    let hide_lbl = if all_hidden {
                        "Unhide (.nomedia)"
                    } else {
                        "Hide (.nomedia)"
                    };
                    if k::chip_icon(ui, Icon::Eye, hide_lbl, false, k::text()).clicked() {
                        self.toggle_hide_selected_folders();
                    }
                    if k::chip(ui, "Exclude", false).clicked() {
                        self.exclude_selected_folders();
                    }
                }
                if total_items > 0 {
                    if k::chip_icon(ui, Icon::Lock, "Private", false, k::text()).clicked() {
                        self.move_selected_to_private_vault(ui.ctx());
                    }
                    if k::chip_icon(ui, Icon::Trash, "Recycle Bin", false, k::sys_red()).clicked() {
                        self.move_selected_to_recycle_bin();
                    }
                }
                if (folder_n > 0 || video_n > 0)
                    && k::chip_icon(
                        ui,
                        Icon::Info,
                        "Properties",
                        self.show_selection_properties,
                        k::text(),
                    )
                    .clicked()
                {
                    self.show_selection_properties = !self.show_selection_properties;
                }
                if k::chip(ui, "Done", false).clicked() {
                    self.clear_selection();
                }
            });
        });
    }

    fn selection_properties_card(&mut self, ui: &mut Ui) {
        let keys = self.selected_item_keys();
        let mut total_size = 0u64;
        let mut total_dur = 0.0f64;
        for it in &self.items {
            if keys.contains(&it.key) {
                total_size = total_size.saturating_add(it.size);
                total_dur += it.info.as_ref().map_or(0.0, |i| i.duration);
            }
        }
        k::bento_frame().show(ui, |ui| {
            ui.horizontal(|ui| {
                ui.label(
                    RichText::new("Selection Properties")
                        .size(14.0)
                        .family(k::semibold())
                        .color(k::text()),
                );
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    if k::chip(ui, "Close", false).clicked() {
                        self.show_selection_properties = false;
                    }
                });
            });
            ui.add_space(4.0);
            ui.label(
                RichText::new(format!(
                    "{} folder(s)  ·  {} video(s)  ·  {}  ·  {}",
                    self.selected_folders.len(),
                    keys.len(),
                    k::fmt_size(total_size),
                    if total_dur > 0.0 {
                        k::fmt_time(total_dur)
                    } else {
                        "Unknown duration".into()
                    }
                ))
                .size(12.5)
                .color(k::text2()),
            );
            for f in self.selected_folders.iter().take(6) {
                ui.label(
                    RichText::new(f.display().to_string())
                        .size(11.0)
                        .monospace()
                        .color(k::text3()),
                );
            }
        });
    }

    fn quick_actions_panel(&mut self, ui: &mut Ui, anchor: egui::Pos2, just_opened: bool) {
        if !self.show_actions_menu {
            return;
        }
        if ui.input(|i| i.key_pressed(egui::Key::Escape)) {
            self.show_actions_menu = false;
            return;
        }
        let dark = k::is_dark();
        let screen = ui.ctx().content_rect();
        let pop_w = (screen.width() - 24.0).clamp(240.0, 288.0);
        let safe_anchor = pos2(
            anchor
                .x
                .clamp(screen.left() + pop_w + 12.0, screen.right() - 12.0),
            anchor
                .y
                .min(screen.bottom() - 220.0)
                .max(screen.top() + 8.0),
        );
        let area_resp = egui::Area::new(egui::Id::new("home-quick-actions-popover"))
            .order(egui::Order::Foreground)
            .pivot(Align2::RIGHT_TOP)
            .fixed_pos(safe_anchor)
            .show(ui.ctx(), |ui| {
                k::popover_frame()
                    .inner_margin(egui::Margin::same(12))
                    .show(ui, |ui| {
                        ui.set_width(pop_w);
                        ui.label(
                            RichText::new("Quick Actions")
                                .size(14.5)
                                .family(k::semibold())
                                .color(k::text()),
                        );
                        ui.add_space(6.0);
                        if k::settings_nav_row_colored(
                            ui,
                            Icon::Folder,
                            k::text(),
                            "Open Local File",
                            "Browse PC folders or drives",
                        )
                        .clicked()
                        {
                            self.show_actions_menu = false;
                            self.pick_open_file();
                        }
                        k::bento_divider(ui);
                        if k::settings_nav_row_colored(
                            ui,
                            Icon::Link,
                            k::text(),
                            "Network Stream",
                            "Play an MP4, HLS, or DASH URL",
                        )
                        .clicked()
                        {
                            self.show_actions_menu = false;
                            self.show_url = true;
                        }
                        k::bento_divider(ui);
                        if k::settings_nav_row_colored(
                            ui,
                            Icon::FolderPlus,
                            k::text(),
                            "New Folder",
                            "Create a folder in your library",
                        )
                        .clicked()
                        {
                            self.show_actions_menu = false;
                            self.show_new_folder = true;
                        }
                        k::bento_divider(ui);
                        if k::settings_nav_row_colored(
                            ui,
                            Icon::Sparkles,
                            k::text(),
                            "Demo Reel",
                            "Play 60s built-in 720p showcase",
                        )
                        .clicked()
                        {
                            self.show_actions_menu = false;
                            self.open_demo();
                        }
                        if DesktopJamController::is_configured() {
                            k::bento_divider(ui);
                            if k::settings_nav_row_colored(
                                ui,
                                Icon::Groups,
                                k::text(),
                                "Watch Together",
                                "Open encrypted room popup",
                            )
                            .clicked()
                            {
                                self.show_actions_menu = false;
                                self.show_home_jam_sheet = true;
                            }
                        }
                        k::bento_divider(ui);
                        if k::settings_nav_row_colored(
                            ui,
                            Icon::Lock,
                            k::text(),
                            "Private folder",
                            "Hidden media secured with Windows Hello",
                        )
                        .clicked()
                        {
                            self.show_actions_menu = false;
                            self.switch_home_view(HomeViewTab::PrivateVault);
                            self.request_unlock_private_vault(ui.ctx());
                        }
                        k::bento_divider(ui);
                        let bin_sub = if self.recycle_bin_entries.is_empty() {
                            "Recover deleted media or empty bin".to_string()
                        } else {
                            format!(
                                "{} item(s) · {}",
                                self.recycle_bin_entries.len(),
                                k::fmt_size(crate::recycle_bin::total_bin_size(
                                    &self.recycle_bin_entries
                                ))
                            )
                        };
                        if k::settings_nav_row_colored(
                            ui,
                            Icon::Trash,
                            k::text(),
                            "Recycle Bin",
                            &bin_sub,
                        )
                        .clicked()
                        {
                            self.show_actions_menu = false;
                            self.refresh_recycle_bin();
                            self.switch_home_view(HomeViewTab::RecycleBin);
                        }
                        k::bento_divider(ui);
                        if k::settings_nav_row_colored(
                            ui,
                            Icon::Download,
                            k::text(),
                            "Link & Playlist Downloader",
                            "Instagram, Pinterest, playlists, or any URL",
                        )
                        .clicked()
                        {
                            self.show_actions_menu = false;
                            self.switch_home_view(HomeViewTab::Downloader);
                        }
                        k::bento_divider(ui);
                        if k::settings_nav_row_colored(
                            ui,
                            Icon::Eye,
                            k::text(),
                            "Hidden Media & Status Saver",
                            "Find .nomedia media and save WhatsApp statuses",
                        )
                        .clicked()
                        {
                            self.show_actions_menu = false;
                            self.switch_home_view(HomeViewTab::HiddenStatus);
                            self.refresh_hidden_and_statuses(ui.ctx());
                        }
                        k::bento_divider(ui);
                        let theme_icon = if dark { Icon::Sun } else { Icon::Moon };
                        let theme_title = if dark {
                            "Switch to White Theme"
                        } else {
                            "Switch to Black Theme"
                        };
                        if k::settings_nav_row_colored(
                            ui,
                            theme_icon,
                            k::text(),
                            theme_title,
                            "Toggle White or Black monochrome theme",
                        )
                        .clicked()
                        {
                            self.show_actions_menu = false;
                            self.s.theme_mode = if dark {
                                ThemeMode::White
                            } else {
                                ThemeMode::Dark
                            };
                            self.s.save();
                        }
                    });
            });
        let clicked_outside = !just_opened
            && ui.ctx().input(|i| {
                i.pointer.any_click()
                    && i.pointer
                        .interact_pos()
                        .is_none_or(|p| !area_resp.response.rect.contains(p))
            });
        if clicked_outside {
            self.show_actions_menu = false;
        }
    }

    fn advanced_sort_panel(&mut self, ui: &mut Ui, anchor: egui::Pos2, just_opened: bool) {
        if !self.show_sort_menu {
            return;
        }
        if ui.input(|i| i.key_pressed(egui::Key::Escape)) {
            self.show_sort_menu = false;
            return;
        }
        let view_mode = self.s.view_mode();
        let display_mode = self.s.home_display_mode;
        let folders = self.folder_summaries();
        let drives = self.drive_summaries();
        let screen = ui.ctx().content_rect();
        let pop_w = (screen.width() - 24.0).clamp(260.0, 356.0);
        let safe_anchor = pos2(
            anchor
                .x
                .clamp(screen.left() + pop_w + 12.0, screen.right() - 12.0),
            anchor
                .y
                .min(screen.bottom() - 260.0)
                .max(screen.top() + 8.0),
        );
        let area_resp = egui::Area::new(egui::Id::new("home-view-arrange-popover"))
            .order(egui::Order::Foreground)
            .pivot(Align2::RIGHT_TOP)
            .fixed_pos(safe_anchor)
            .show(ui.ctx(), |ui| {
                k::popover_frame().show(ui, |ui| {
                    ui.set_width(pop_w);
                    ui.horizontal(|ui| {
                        ui.label(
                            RichText::new("Density")
                                .size(11.5)
                                .family(k::semibold())
                                .color(k::text3()),
                        );
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            if k::chip(ui, "Done", true).clicked() {
                                self.show_sort_menu = false;
                            }
                        });
                    });
                    ui.add_space(6.0);
                    egui::Frame::new()
                        .fill(k::card())
                        .stroke(Stroke::NONE)
                        .corner_radius(14.0)
                        .inner_margin(egui::Margin::same(3))
                        .show(ui, |ui| {
                            ui.horizontal(|ui| {
                                ui.spacing_mut().item_spacing.x = 4.0;
                                let btn_w = (pop_w - 6.0 - 8.0) / 3.0;
                                for d_mode in VideoDisplayMode::ALL {
                                    if k::chip_fixed(
                                        ui,
                                        d_mode.label(),
                                        btn_w,
                                        display_mode == d_mode,
                                    )
                                    .clicked()
                                    {
                                        self.s.home_display_mode = d_mode;
                                        self.s.save();
                                    }
                                }
                            });
                        });

                    ui.add_space(10.0);
                    ui.label(
                        RichText::new("Layout")
                            .size(11.5)
                            .family(k::semibold())
                            .color(k::text3()),
                    );
                    ui.add_space(6.0);
                    egui::Frame::new()
                        .fill(k::card())
                        .stroke(Stroke::NONE)
                        .corner_radius(14.0)
                        .inner_margin(egui::Margin::same(3))
                        .show(ui, |ui| {
                            ui.horizontal(|ui| {
                                ui.spacing_mut().item_spacing.x = 4.0;
                                let modes = [VideoViewMode::List, VideoViewMode::Grid];
                                let btn_w = (pop_w - 6.0 - 4.0) * 0.5;
                                for mode in modes {
                                    let m_icon = match mode {
                                        VideoViewMode::List => Icon::List,
                                        VideoViewMode::Grid
                                        | VideoViewMode::Flex
                                        | VideoViewMode::Details => Icon::Grid,
                                    };
                                    if k::chip_fixed_icon(
                                        ui,
                                        Some(m_icon),
                                        mode.label(),
                                        btn_w,
                                        view_mode == mode,
                                        k::accent(),
                                    )
                                    .clicked()
                                    {
                                        self.s.set_view_mode(mode);
                                        self.s.save();
                                    }
                                }
                            });
                        });

                    ui.add_space(10.0);
                    ui.horizontal(|ui| {
                        ui.label(
                            RichText::new("Sort by")
                                .size(11.5)
                                .family(k::semibold())
                                .color(k::text3()),
                        );
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            let (asc, desc) = self.s.sort.dir_labels();
                            if k::chip(ui, desc, self.s.sort_desc).clicked() && !self.s.sort_desc {
                                self.toggle_sort_dir();
                            }
                            if k::chip(ui, asc, !self.s.sort_desc).clicked() && self.s.sort_desc {
                                self.toggle_sort_dir();
                            }
                        });
                    });
                    ui.add_space(6.0);
                    ui.horizontal_wrapped(|ui| {
                        ui.spacing_mut().item_spacing = vec2(6.0, 6.0);
                        for mode in SortMode::ALL {
                            if k::chip(ui, mode.label(), self.s.sort == mode).clicked() {
                                self.set_sort_mode(mode);
                            }
                        }
                    });

                    if folders.len() > 1 {
                        ui.add_space(8.0);
                        k::bento_divider(ui);
                        ui.add_space(6.0);
                        ui.label(
                            RichText::new("Folder")
                                .size(11.5)
                                .family(k::semibold())
                                .color(k::text3()),
                        );
                        ui.add_space(6.0);
                        ui.horizontal_wrapped(|ui| {
                            ui.spacing_mut().item_spacing = vec2(6.0, 6.0);
                            if k::chip(ui, "All", self.folder_filter.is_none()).clicked() {
                                self.folder_filter = None;
                            }
                            for f in folders.iter().take(6) {
                                let active = self.folder_filter.as_ref() == Some(&f.path);
                                if k::chip(
                                    ui,
                                    &format!("{} ({})", k::ellipsize(&f.name, 14), f.count),
                                    active,
                                )
                                .clicked()
                                {
                                    self.folder_filter = Some(f.path.clone());
                                    self.show_sort_menu = false;
                                }
                            }
                        });
                    }

                    if drives.len() > 1 {
                        ui.add_space(8.0);
                        k::bento_divider(ui);
                        ui.add_space(6.0);
                        ui.label(
                            RichText::new("Storage")
                                .size(11.5)
                                .family(k::semibold())
                                .color(k::text3()),
                        );
                        ui.add_space(6.0);
                        ui.horizontal_wrapped(|ui| {
                            ui.spacing_mut().item_spacing = vec2(6.0, 6.0);
                            if k::chip(ui, "All", self.drive_filter.is_none()).clicked() {
                                self.drive_filter = None;
                            }
                            for d in &drives {
                                let active = self.drive_filter.as_ref() == Some(&d.root);
                                if k::chip(
                                    ui,
                                    &format!("{} ({})", d.short_tag, d.video_count),
                                    active,
                                )
                                .clicked()
                                {
                                    self.drive_filter = Some(d.root.clone());
                                    self.show_sort_menu = false;
                                }
                            }
                        });
                    }

                    ui.add_space(10.0);
                    k::bento_divider(ui);
                    ui.add_space(8.0);
                    ui.horizontal_wrapped(|ui| {
                        ui.spacing_mut().item_spacing = vec2(6.0, 6.0);
                        let fld_lbl = if self.s.home_folders_first {
                            "✓ Folders"
                        } else {
                            "Folders"
                        };
                        if k::chip(ui, fld_lbl, self.s.home_folders_first).clicked() {
                            self.s.home_folders_first = !self.s.home_folders_first;
                            self.s.save();
                        }
                        if k::chip(ui, "All Drives", !self.s.scan_custom_only).clicked() {
                            self.s.scan_custom_only = !self.s.scan_custom_only;
                            self.s.save();
                            self.rescan();
                        }
                        if k::chip(ui, "+ New Folder", self.show_new_folder).clicked() {
                            self.show_new_folder = true;
                            self.show_sort_menu = false;
                        }
                    });
                });
            });
        let clicked_outside = !just_opened
            && ui.ctx().input(|i| {
                i.pointer.any_click()
                    && i.pointer
                        .interact_pos()
                        .is_none_or(|p| !area_resp.response.rect.contains(p))
            });
        if clicked_outside {
            self.show_sort_menu = false;
        }
    }

    fn home_floating_bottom_nav(
        &mut self,
        ctx: &egui::Context,
        has_rail: bool,
        avail: Rect,
        content_w: f32,
    ) {
        if has_rail {
            return;
        }
        let mut tabs = vec![
            (HomeViewTab::Explorer, "Home"),
            (HomeViewTab::AllVideos, "Library"),
        ];
        if DesktopJamController::is_configured() {
            tabs.push((HomeViewTab::WatchTogether, "Together"));
        }
        let dock_w = (content_w - 24.0).clamp(240.0, 420.0);
        let dock_pos = pos2(avail.center().x, avail.bottom() - 14.0);
        egui::Area::new(egui::Id::new("home-floating-bottom-nav"))
            .order(egui::Order::Foreground)
            .pivot(Align2::CENTER_BOTTOM)
            .fixed_pos(dock_pos)
            .show(ctx, |ui| {
                egui::Frame::new()
                    .fill(k::glass())
                    .stroke(Stroke::NONE)
                    .corner_radius(crate::gx_tokens::radius::DOCK)
                    .inner_margin(egui::Margin::same(4))
                    .shadow(k::soft_shadow())
                    .show(ui, |ui| {
                        ui.set_width(dock_w);
                        if let Some(next_tab) = home_pill_bar(ui, self.s.home_view, &tabs) {
                            self.switch_home_view(next_tab);
                        }
                    });
            });
    }

    pub(crate) fn home_ui(&mut self, ui: &mut Ui, has_rail: bool) {
        let total_videos = self.items.len();
        let avail = ui.available_rect_before_wrap();
        let min_pad = if avail.width() >= 760.0 { 28.0 } else { 14.0 };
        let content_w = (avail.width() - min_pad * 2.0).clamp(260.0, 1240.0);
        let pad_x = ((avail.width() - content_w) * 0.5).max(min_pad);
        let content_rect = Rect::from_min_size(
            pos2(avail.left() + pad_x, avail.top()),
            vec2(content_w, (avail.height() - 4.0).max(200.0)),
        );

        ui.scope_builder(UiBuilder::new().max_rect(content_rect), |ui| {
            ui.set_width(content_w);

            if self.s.home_view == HomeViewTab::Settings {
                self.home_settings_workspace(ui, content_w, has_rail);
                self.home_floating_bottom_nav(ui.ctx(), has_rail, avail, content_w);
                self.home_jam_modal_ui(ui.ctx());
                return;
            }
            if self.s.home_view == HomeViewTab::WatchTogether {
                self.home_watch_together_workspace(ui, content_w, has_rail);
                self.home_floating_bottom_nav(ui.ctx(), has_rail, avail, content_w);
                self.home_jam_modal_ui(ui.ctx());
                return;
            }

            let drives = if matches!(self.s.home_view, HomeViewTab::Explorer | HomeViewTab::Folders) {
                self.drive_summaries()
            } else {
                Vec::new()
            };
            let folders = if self.s.home_view == HomeViewTab::Folders {
                self.folder_summaries()
            } else {
                Vec::new()
            };

            let mut tune_anchor = pos2(content_rect.right(), content_rect.top() + 58.0);
            let mut actions_anchor = pos2(content_rect.right() - 80.0, content_rect.top() + 58.0);
            let mut just_opened_actions = false;
            let mut just_opened_sort = false;

            let cur = self.current.as_ref().map(|c| c.source.clone()).unwrap_or_default();
            let mut open: Option<(String, String, bool)> = None;
            let mut open_folder_first: Option<PathBuf> = None;
            let mut action_to_run: Option<(String, VideoAction)> = None;
            let mut folder_action_to_run: Option<FolderAction> = None;

            let bottom_nav_h = if has_rail { 0.0 } else { 70.0 };
            let scroll_h = (ui.available_height() - bottom_nav_h).max(160.0);
            ui.allocate_ui_with_layout(vec2(content_w, scroll_h), Layout::top_down(Align::LEFT), |ui| {
                egui::ScrollArea::vertical()
                    .id_salt("mx-home-scroll")
                    .auto_shrink([false, false])
                    .show(ui, |ui| {
                    ui.set_width(content_w);
                    ui.add_space(14.0);
                    // Row 1: Unified Header (Brand or Search on left, frosted Apple toolbar capsule on right)
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = 6.0;
                if !has_rail {
                    let (badge_rect, _) = ui.allocate_exact_size(vec2(26.0, 26.0), Sense::hover());
                    k::paint_brand_badge(ui.painter(), badge_rect);
                    ui.label(RichText::new("GX Player").size(if content_w < 460.0 { 14.5 } else { 16.0 }).family(k::semibold()).color(k::text()));
                } else {
                    let right_icons = if DesktopJamController::is_configured() { 6.0 } else { 5.0 };
                    let right_reserved = right_icons * 40.0 + 16.0;
                    let search_w = (content_w - right_reserved - 8.0).clamp(160.0, 520.0);
                    k::search_field(
                        ui,
                        egui::Id::new("home-rail-search"),
                        &mut self.search,
                        "Search videos, folders, or paths…",
                        search_w,
                    );
                }

                let capsule_slot = ui.painter().add(egui::Shape::Noop);
                let mut capsule_rect: Option<Rect> = None;
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    ui.spacing_mut().item_spacing.x = if content_w < 460.0 { 3.0 } else { 6.0 };
                    let btn_sz = if content_w < 460.0 { 28.0 } else { 34.0 };
                    let set_resp = k::icon_button(ui, Icon::Settings, btn_sz, false, "Settings");
                    capsule_rect = Some(set_resp.rect);
                    if set_resp.clicked() {
                        self.switch_home_view(HomeViewTab::Settings);
                    }
                    let dark = k::is_dark();
                    if k::icon_button(
                        ui,
                        if dark { Icon::Sun } else { Icon::Moon },
                        btn_sz,
                        false,
                        if dark { "Switch to White Theme" } else { "Switch to Black Theme" },
                    )
                    .clicked()
                    {
                        self.s.theme_mode = if dark { ThemeMode::White } else { ThemeMode::Dark };
                        self.show_home_jam_sheet = false;
                        self.s.save();
                    }
                    if DesktopJamController::is_configured() {
                        let jam_resp = k::icon_button(ui, Icon::Groups, btn_sz, self.show_home_jam_sheet || self.jam.snap.active, "Watch Together (GX Jam)");
                        if jam_resp.double_clicked() {
                            self.show_home_jam_sheet = false;
                            self.show_actions_menu = false;
                            self.show_sort_menu = false;
                        } else if jam_resp.clicked() {
                            self.show_home_jam_sheet = !self.show_home_jam_sheet;
                            self.show_actions_menu = false;
                            self.show_sort_menu = false;
                        }
                    }
                    let spin = if self.scan_rx.is_some() && !self.s.reduce_motion {
                        (ui.input(|i| i.time) as f32 * 5.0) % (2.0 * std::f32::consts::PI)
                    } else {
                        -1.0
                    };
                    if k::icon_button_live(ui, Icon::Refresh, btn_sz, self.scan_rx.is_some(), "Rescan device", spin).clicked() {
                        self.rescan();
                    }
                    let tune_resp = k::icon_button(
                        ui,
                        Icon::Tune,
                        btn_sz,
                        self.show_sort_menu || self.drive_filter.is_some() || self.folder_filter.is_some(),
                        "Filter",
                    );
                    tune_anchor = pos2(tune_resp.rect.right(), tune_resp.rect.bottom() + 6.0);
                    if tune_resp.clicked() {
                        self.show_sort_menu = !self.show_sort_menu;
                        if self.show_sort_menu {
                            just_opened_sort = true;
                            self.show_actions_menu = false;
                            self.show_home_jam_sheet = false;
                        }
                    }
                    let plus_resp = k::icon_button(ui, Icon::Plus, btn_sz, self.show_actions_menu, "Open or Create");
                    capsule_rect = capsule_rect.map(|r| r.union(plus_resp.rect));
                    actions_anchor = pos2(plus_resp.rect.right(), plus_resp.rect.bottom() + 6.0);
                    if plus_resp.clicked() {
                        self.show_actions_menu = !self.show_actions_menu;
                        if self.show_actions_menu {
                            just_opened_actions = true;
                            self.show_sort_menu = false;
                            self.show_home_jam_sheet = false;
                        }
                    }
                    if !has_rail {
                        let search_resp = k::icon_button(
                            ui,
                            if self.show_search { Icon::Close } else { Icon::Search },
                            btn_sz,
                            self.show_search,
                            if self.show_search { "Close Search" } else { "Search" },
                        );
                        capsule_rect = capsule_rect.map(|r| r.union(search_resp.rect));
                        if search_resp.clicked() {
                            self.show_search = !self.show_search;
                            if !self.show_search {
                                self.search.clear();
                            }
                        }
                    }
                });
                if let Some(cr) = capsule_rect {
                    let pill = cr.expand2(vec2(6.0, 4.0));
                    let r = pill.height() * 0.5;
                    ui.painter().set(capsule_slot, egui::Shape::rect_filled(pill, r, k::card()));
                }
            });

            if !has_rail && self.show_search {
                ui.add_space(8.0);
                k::search_field(
                    ui,
                    egui::Id::new("home-compact-search"),
                    &mut self.search,
                    "Search videos, folders, or paths…",
                    content_w,
                );
            }

            if self.show_url {
                ui.add_space(8.0);
                self.url_dialog_card(ui);
            }
            if self.show_new_folder {
                ui.add_space(8.0);
                self.new_folder_dialog_card(ui);
            }
            if self.selection_mode || !self.selected_folders.is_empty() || !self.selected_videos.is_empty() {
                ui.add_space(8.0);
                self.selection_action_bar(ui);
            }
            if self.show_selection_properties {
                ui.add_space(8.0);
                self.selection_properties_card(ui);
            }

            // Row 2: Unified Large Title + Segmented Control (Library) / Category Filter Pills
            ui.add_space(crate::gx_tokens::spacing::S8);
            let is_library_root = matches!(self.s.home_view, HomeViewTab::AllVideos | HomeViewTab::Folders)
                && self.folder_filter.is_none();
            if is_library_root {
                let vid_w = if total_videos == 1 { "video" } else { "videos" };
                ui.horizontal(|ui| {
                    ui.vertical(|ui| {
                        ui.label(
                            RichText::new("Library")
                                .size(crate::gx_tokens::typography::LARGE_TITLE.size)
                                .family(k::semibold())
                                .color(k::text()),
                        );
                        let sub = if self.s.home_view == HomeViewTab::Folders {
                            let fld_w = if folders.len() == 1 { "folder" } else { "folders" };
                            format!("{} {fld_w}  ·  {total_videos} {vid_w}", folders.len())
                        } else if let Some(sp) = self.smart_playlist {
                            format!("{}  ·  {total_videos} {vid_w}", sp.label())
                        } else if self.home_category == LibraryCategory::All {
                            format!("{total_videos} {vid_w} indexed")
                        } else {
                            format!("{}  ·  {total_videos} total", self.home_category.label())
                        };
                        ui.label(
                            RichText::new(sub)
                                .size(crate::gx_tokens::typography::FOOTNOTE.size)
                                .color(k::text2()),
                        );
                    });
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        if k::chip_icon(
                            ui,
                            Icon::Tune,
                            "Filter",
                            self.show_sort_menu || self.drive_filter.is_some(),
                            k::text(),
                        )
                        .clicked()
                        {
                            self.show_sort_menu = !self.show_sort_menu;
                            if self.show_sort_menu {
                                just_opened_sort = true;
                                self.show_actions_menu = false;
                                self.show_home_jam_sheet = false;
                            }
                        }
                        if k::chip_icon(
                            ui,
                            Icon::Check,
                            if self.selection_mode { "Done" } else { "Select" },
                            self.selection_mode,
                            k::text(),
                        )
                        .clicked()
                        {
                            if self.selection_mode {
                                self.clear_selection();
                            } else {
                                self.selection_mode = true;
                            }
                        }
                    });
                });
                ui.add_space(crate::gx_tokens::spacing::S8);
                let seg_w = content_w.min(340.0);
                ui.allocate_ui(vec2(seg_w, 34.0), |ui| {
                    let cur_seg = if self.s.home_view == HomeViewTab::Folders {
                        0_usize
                    } else {
                        1_usize
                    };
                    if let Some(next_seg) = k::segmented_tabs_with_icons(
                        ui,
                        egui::Id::new("library-mode-seg"),
                        cur_seg,
                        &[
                            (0_usize, Icon::Folder, "Folders"),
                            (1_usize, Icon::VideoFile, "Videos"),
                        ],
                        32.0,
                    ) {
                        self.switch_home_view(if next_seg == 0 {
                            HomeViewTab::Folders
                        } else {
                            HomeViewTab::AllVideos
                        });
                    }
                });
                if self.s.home_view == HomeViewTab::AllVideos {
                    ui.add_space(crate::gx_tokens::spacing::S8);
                    let watching_n = self
                        .items
                        .iter()
                        .filter(|it| self.s.resume.get(&it.key).copied().unwrap_or(0.0) > 1.0)
                        .count();
                    ui.horizontal_wrapped(|ui| {
                        ui.spacing_mut().item_spacing = vec2(6.0, 6.0);
                        for cat in LibraryCategory::ALL {
                            let lbl = if cat == LibraryCategory::Watching && watching_n > 0 {
                                format!("{} ({watching_n})", cat.label())
                            } else {
                                cat.label().to_string()
                            };
                            let c_icon = match cat {
                                LibraryCategory::All => Icon::VideoFile,
                                LibraryCategory::Watching => Icon::Play,
                                LibraryCategory::Recent => Icon::Flame,
                                LibraryCategory::Favorites => Icon::Star,
                                LibraryCategory::Hd4k => Icon::Sparkles,
                                LibraryCategory::Subtitled => Icon::Subs,
                                LibraryCategory::LongForm => Icon::Clock,
                            };
                            if k::chip_icon(ui, c_icon, &lbl, self.smart_playlist.is_none() && self.home_category == cat, k::pill_fill()).clicked() {
                                self.smart_playlist = None;
                                self.home_category = cat;
                                self.flat_limit = 240;
                                self.show_home_jam_sheet = false;
                            }
                        }
                    });
                    ui.add_space(crate::gx_tokens::spacing::S4);
                    let now_sys = std::time::SystemTime::now();
                    ui.horizontal_wrapped(|ui| {
                        ui.spacing_mut().item_spacing = vec2(6.0, 6.0);
                        for sp in SmartPlaylist::ALL {
                            let n = self.smart_playlist_indices(sp, now_sys).len();
                            let active = self.smart_playlist == Some(sp);
                            if k::chip(ui, &format!("{} ({n})", sp.label()), active).clicked() {
                                self.smart_playlist = if active { None } else { Some(sp) };
                                self.home_category = LibraryCategory::All;
                                self.flat_limit = 240;
                                self.show_home_jam_sheet = false;
                            }
                        }
                    });
                }
            } else {
                let (context_title, context_meta) = match self.s.home_view {
                    HomeViewTab::Explorer => {
                        if let Some(dir) = &self.explorer_dir {
                            let name = dir
                                .file_name()
                                .map(|n| n.to_string_lossy().to_string())
                                .filter(|s| !s.is_empty())
                                .unwrap_or_else(|| {
                                    if self.showcase {
                                        "Media Vault".into()
                                    } else {
                                        media::drive_display_name(dir)
                                    }
                                });
                            let meta = if self.showcase {
                                "Studio Library".to_string()
                            } else {
                                dir.to_string_lossy().to_string()
                            };
                            (name, meta)
                        } else {
                            let loc_w = if drives.len() == 1 { "location" } else { "locations" };
                            let vid_w = if total_videos == 1 { "video" } else { "videos" };
                            ("Home".to_string(), format!("{} {loc_w}  ·  {total_videos} {vid_w}", drives.len()))
                        }
                    }
                    HomeViewTab::Folders => {
                        if let Some(f) = &self.folder_filter {
                            let fname = f
                                .file_name()
                                .map(|n| n.to_string_lossy().to_string())
                                .filter(|s| !s.is_empty())
                                .unwrap_or_else(|| {
                                    if self.showcase {
                                        "Studio Library".into()
                                    } else {
                                        f.display().to_string()
                                    }
                                });
                            let cnt = self.items.iter().filter(|it| &it.folder == f).count();
                            (fname, format!("{cnt} {}", if cnt == 1 { "video" } else { "videos" }))
                        } else {
                            ("Folders".to_string(), String::new())
                        }
                    }
                    HomeViewTab::Recent => ("Recent".to_string(), "Latest additions".to_string()),
                    HomeViewTab::Favorites => {
                        let fav_n = self.items.iter().filter(|it| self.s.favorites.contains(&it.key)).count();
                        ("Favorites".to_string(), format!("{fav_n} starred"))
                    }
                    HomeViewTab::NetworkShares => (
                        "Network shares".to_string(),
                        format!(
                            "{} {} (SMB, WebDAV, DLNA)",
                            self.s.network_servers.len(),
                            if self.s.network_servers.len() == 1 {
                                "server"
                            } else {
                                "servers"
                            }
                        ),
                    ),
                    HomeViewTab::PrivateVault => (
                        "Private folder".to_string(),
                        if self.private_vault_unlocked {
                            format!("{} hidden videos", self.private_vault_entries.len())
                        } else {
                            "Locked with Windows Hello".to_string()
                        },
                    ),
                    HomeViewTab::RecycleBin => (
                        "Recycle Bin".to_string(),
                        format!(
                            "{} item{}  ·  {}",
                            self.recycle_bin_entries.len(),
                            if self.recycle_bin_entries.len() == 1 { "" } else { "s" },
                            k::fmt_size(crate::recycle_bin::total_bin_size(&self.recycle_bin_entries))
                        ),
                    ),
                    HomeViewTab::HiddenStatus => (
                        "Hidden Media & Statuses".to_string(),
                        "Hidden folders and WhatsApp / local status savers".to_string(),
                    ),
                    HomeViewTab::Downloader => (
                        "Link Downloader".to_string(),
                        "Download from Instagram, Pinterest, playlists, or any link".to_string(),
                    ),
                    _ => (String::new(), String::new()),
                };
                if !context_title.is_empty() {
                    ui.horizontal(|ui| {
                        ui.vertical(|ui| {
                            ui.label(
                                RichText::new(context_title)
                                    .size(crate::gx_tokens::typography::LARGE_TITLE.size)
                                    .family(k::semibold())
                                    .color(k::text()),
                            );
                            ui.label(
                                RichText::new(context_meta)
                                    .size(crate::gx_tokens::typography::FOOTNOTE.size)
                                    .color(k::text2()),
                            );
                        });
                        if self.s.home_view == HomeViewTab::Explorer && self.explorer_dir.is_some() {
                            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                if let Some(dir) = self.explorer_dir.clone() {
                                    let root = media::path_drive_root(&dir);
                                    let crumbs = media::explorer_breadcrumbs(&dir);
                                    for (label, path) in crumbs.into_iter().rev().take(3) {
                                        let shown_label = if self.showcase && path == root {
                                            "Media Vault".to_string()
                                        } else {
                                            label
                                        };
                                        if k::chip(ui, &shown_label, path == dir).clicked() {
                                            self.explorer_dir = Some(path);
                                            self.show_home_jam_sheet = false;
                                        }
                                    }
                                    if k::chip(ui, if self.showcase { "Library" } else { "This PC" }, false).clicked() {
                                        self.explorer_dir = None;
                                        self.show_home_jam_sheet = false;
                                    }
                                    if k::chip(ui, "‹ Up", false).clicked() {
                                        self.explorer_dir = if dir == root { None } else { dir.parent().map(Path::to_path_buf) };
                                        self.show_home_jam_sheet = false;
                                    }
                                }
                            });
                        }
                    });
                }
            }

            if self.s.legacy_engine && self.tools.is_none() {
                ui.add_space(8.0);
                k::bento_frame().show(ui, |ui| {
                    ui.label(RichText::new("Legacy FFmpeg engine enabled, but ffmpeg was not found on system PATH.").color(k::text2()));
                });
            }

            if self.jam.pending_invite.is_some() {
                ui.add_space(8.0);
                self.home_pending_invite_banner(ui);
            }

            ui.add_space(10.0);

                    let at_videos_home = self.s.home_view == HomeViewTab::AllVideos
                        && self.home_category == LibraryCategory::All
                        && self.folder_filter.is_none()
                        && self.drive_filter.is_none();
                    let at_explorer_home = self.s.home_view == HomeViewTab::Explorer && self.explorer_dir.is_none();
                    if self.search.is_empty() && (at_videos_home || at_explorer_home) {
                        if let Some(cur_show) = self.current.as_ref() {
                            let c_title = cur_show.title.clone();
                            let c_source = cur_show.source.clone();
                            let c_demo = cur_show.demo;
                            let c_res = cur_show.info.as_ref().and_then(|i| i.resolution_label());
                            let c_pos = self.pos();
                            let c_dur = self.duration();
                            let c_prog = if c_dur > 0.0 { (c_pos / c_dur) as f32 } else { 0.0 };
                            let c_thumb = self.items.iter().find(|it| it.key == c_source).and_then(|it| it.thumb.clone());
                            let show_act = home_current_show_banner(
                                ui,
                                content_w,
                                &c_title,
                                c_demo,
                                self.playing,
                                c_res.as_deref(),
                                c_dur,
                                c_pos,
                                c_prog,
                                c_thumb.as_ref(),
                            );
                            if show_act == CurrentShowAction::Resume {
                                self.in_player = true;
                                self.set_playing(true);
                            } else if show_act == CurrentShowAction::OpenPlayer {
                                self.in_player = true;
                            } else if show_act == CurrentShowAction::ShowUpdate {
                                if self.update_available.is_some() {
                                    self.show_update_dialog = true;
                                } else {
                                    self.show_current_update = true;
                                }
                            }
                            ui.add_space(12.0);
                        } else if let Some(hero_idx) = self.spotlight_item_index() {
                            self.request_item_meta(hero_idx);
                            let it = &self.items[hero_idx];
                            let pos = self.s.resume.get(&it.key).copied().unwrap_or(0.0);
                            let dur = it.info.as_ref().map_or(0.0, |i| i.duration);
                            let progress = if dur > 0.0 && pos > 1.0 { (pos / dur) as f32 } else { 0.0 };
                            let res = it.info.as_ref().and_then(|i| i.resolution_label());
                            let folder_name = it.folder.file_name().map(|n| n.to_string_lossy().to_string()).unwrap_or_default();
                            let action_res = home_spotlight_banner(
                                ui,
                                content_w,
                                &it.name,
                                &folder_name,
                                res.as_deref(),
                                dur,
                                pos,
                                progress,
                                it.thumb.as_ref(),
                            );
                            if action_res == SpotlightAction::Resume {
                                open = Some((it.key.clone(), it.name.clone(), false));
                            } else if action_res == SpotlightAction::Demo {
                                self.open_demo();
                            } else if action_res == SpotlightAction::Stream {
                                self.show_url = true;
                            } else if action_res == SpotlightAction::ShowUpdate {
                                if self.update_available.is_some() {
                                    self.show_update_dialog = true;
                                } else {
                                    self.show_current_update = true;
                                }
                            }
                            ui.add_space(12.0);
                        } else if at_explorer_home {
                            let action_res = if self.scan_rx.is_some() {
                                home_scanning_banner(ui, content_w)
                            } else {
                                home_welcome_banner(ui, content_w)
                            };
                            if action_res == SpotlightAction::Demo {
                                self.open_demo();
                            } else if action_res == SpotlightAction::Stream {
                                self.show_url = true;
                            } else if action_res == SpotlightAction::Resume {
                                self.pick_open_file();
                            } else if action_res == SpotlightAction::ShowUpdate {
                                if self.update_available.is_some() {
                                    self.show_update_dialog = true;
                                } else {
                                    self.show_current_update = true;
                                }
                            }
                            ui.add_space(12.0);
                        }
                    }
                    if self.search.is_empty() && (at_videos_home || at_explorer_home) {
                        let cw: Vec<usize> = (0..self.items.len())
                            .filter(|&i| self.s.resume.get(&self.items[i].key).copied().unwrap_or(0.0) > 1.0)
                            .take(8)
                            .collect();
                        if !cw.is_empty() {
                            k::section_row_colored(ui, "Continue Watching", &format!("{} in progress", cw.len()), None);
                            let gap = 12.0;
                            let cw_cols = grid_cols(content_w, 194.0, gap, 5);
                            let cw_w = ((content_w - gap * (cw_cols - 1) as f32) / cw_cols as f32).clamp(182.0, 240.0).floor();
                            if cw.len() <= cw_cols {
                                ui.horizontal(|ui| {
                                    ui.spacing_mut().item_spacing.x = gap;
                                    for idx in cw {
                                        let (key, name, resp) = {
                                            let it = &self.items[idx];
                                            let pos = self.s.resume.get(&it.key).copied().unwrap_or(0.0);
                                            let dur = it.info.as_ref().map_or(0.0, |i| i.duration);
                                            let progress = if dur > 0.0 && pos > 1.0 { (pos / dur) as f32 } else { 0.0 };
                                            let resp = ui
                                                .push_id(&it.key, |ui| {
                                                    continue_card(ui, cw_w, &it.name, &format!("Resume {}", k::fmt_time(pos)), it.thumb.as_ref(), progress)
                                                })
                                                .inner;
                                            (it.key.clone(), it.name.clone(), resp)
                                        };
                                        if ui.is_rect_visible(resp.rect.expand(160.0)) {
                                            self.request_item_meta(idx);
                                        }
                                        if resp.clicked() {
                                            open = Some((key, name, false));
                                        }
                                    }
                                });
                            } else {
                                egui::ScrollArea::horizontal()
                                    .id_salt("mx-continue-strip")
                                    .max_height(142.0)
                                    .auto_shrink([false, true])
                                    .show(ui, |ui| {
                                        ui.horizontal(|ui| {
                                            ui.spacing_mut().item_spacing.x = gap;
                                            for idx in cw {
                                                let (key, name, resp) = {
                                                    let it = &self.items[idx];
                                                    let pos = self.s.resume.get(&it.key).copied().unwrap_or(0.0);
                                                    let dur = it.info.as_ref().map_or(0.0, |i| i.duration);
                                                    let progress = if dur > 0.0 && pos > 1.0 { (pos / dur) as f32 } else { 0.0 };
                                                    let resp = ui
                                                        .push_id(&it.key, |ui| {
                                                            continue_card(ui, cw_w, &it.name, &format!("Resume {}", k::fmt_time(pos)), it.thumb.as_ref(), progress)
                                                        })
                                                        .inner;
                                                    (it.key.clone(), it.name.clone(), resp)
                                                };
                                                if ui.is_rect_visible(resp.rect.expand(160.0)) {
                                                    self.request_item_meta(idx);
                                                }
                                                if resp.clicked() {
                                                    open = Some((key, name, false));
                                                }
                                            }
                                        });
                                    });
                            }
                            ui.add_space(10.0);
                        }
                    }

                    if self.search.is_empty() && at_explorer_home && !self.items.is_empty() {
                        let now_sys = std::time::SystemTime::now();
                        k::section_row_colored(ui, "Smart Playlists", "4 auto lists", None);
                        ui.horizontal_wrapped(|ui| {
                            ui.spacing_mut().item_spacing = vec2(8.0, 8.0);
                            for sp in SmartPlaylist::ALL {
                                let count = self.smart_playlist_indices(sp, now_sys).len();
                                let label = format!("{} · {} ({count})", sp.label(), sp.subtitle());
                                if k::chip(ui, &label, self.smart_playlist == Some(sp)).clicked() {
                                    self.smart_playlist = Some(sp);
                                    self.home_category = LibraryCategory::All;
                                    self.switch_home_view(HomeViewTab::AllVideos);
                                }
                            }
                        });
                        ui.add_space(10.0);
                    }

                    match self.s.home_view {
                        HomeViewTab::Explorer => {
                            if let Some(dir) = self.explorer_dir.clone() {
                                let (subfolders, direct_videos) = self.explorer_children(&dir);
                                let fname = dir
                                    .file_name()
                                    .map(|n| n.to_string_lossy().to_string())
                                    .filter(|s| !s.is_empty())
                                    .unwrap_or_else(|| {
                                        if self.showcase {
                                            "Media Vault".into()
                                        } else {
                                            media::drive_display_name(&dir)
                                        }
                                    });

                                ui.horizontal(|ui| {
                                    ui.label(RichText::new(&fname).size(18.0).family(k::semibold()).color(k::text()));
                                    ui.label(
                                        RichText::new(format!(
                                            "{} subfolder{}  ·  {} video{}",
                                            subfolders.len(),
                                            if subfolders.len() == 1 { "" } else { "s" },
                                            direct_videos.len(),
                                            if direct_videos.len() == 1 { "" } else { "s" }
                                        ))
                                        .size(12.5)
                                        .color(k::text2()),
                                    );
                                    if !direct_videos.is_empty() || !subfolders.is_empty() {
                                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                            if k::chip(ui, "Play folder", true).clicked() {
                                                open_folder_first = Some(dir.clone());
                                            }
                                            if k::chip_icon(
                                                ui,
                                                Icon::Check,
                                                if self.selection_mode { "Done" } else { "Select" },
                                                self.selection_mode,
                                                k::text(),
                                            )
                                            .clicked()
                                            {
                                                if self.selection_mode {
                                                    self.clear_selection();
                                                } else {
                                                    self.selection_mode = true;
                                                }
                                            }
                                        });
                                    }
                                });
                                ui.add_space(8.0);

                                if subfolders.is_empty() && direct_videos.is_empty() {
                                    k::empty_state_card(
                                        ui,
                                        Icon::Folder,
                                        "Nothing Here",
                                        "No videos or subfolders match here. Clear search or go Up.",
                                    );
                                } else {
                                    let view_mode = self.s.view_mode();
                                    let grid = view_mode.is_card_layout();
                                    let folders_first = self.s.home_folders_first;
                                    let mut next_sub: Option<PathBuf> = None;

                                    if folders_first && !subfolders.is_empty() {
                                        render_subfolders_block(
                                            ui,
                                            &subfolders,
                                            grid,
                                            content_w,
                                            self.showcase,
                                            self.selection_mode,
                                            &self.selected_folders,
                                            &mut next_sub,
                                            &mut folder_action_to_run,
                                        );
                                    }

                                    if !direct_videos.is_empty() {
                                        k::section(ui, &format!("VIDEOS ({})", direct_videos.len()));
                                        self.render_video_indices(ui, &direct_videos, view_mode, content_w, &cur, &mut open, &mut action_to_run);
                                        ui.add_space(8.0);
                                    }

                                    if !folders_first && !subfolders.is_empty() {
                                        render_subfolders_block(
                                            ui,
                                            &subfolders,
                                            grid,
                                            content_w,
                                            self.showcase,
                                            self.selection_mode,
                                            &self.selected_folders,
                                            &mut next_sub,
                                            &mut folder_action_to_run,
                                        );
                                    }
                                    if let Some(p) = next_sub {
                                        if self.selection_mode {
                                            self.toggle_folder_selected(&p);
                                        } else {
                                            self.explorer_dir = Some(p);
                                        }
                                    }
                                }
                            } else {
                                if self.search.is_empty() && !self.items.is_empty() {
                                    let mut recent_idx: Vec<usize> = (0..self.items.len()).collect();
                                    recent_idx.sort_by(|&a, &b| {
                                        self.items[b]
                                            .modified
                                            .cmp(&self.items[a].modified)
                                            .then_with(|| media::natural_cmp(&self.items[a].key, &self.items[b].key))
                                    });
                                    recent_idx.truncate(10);
                                    k::section_row_colored(ui, "Recently Added", &format!("{} latest", recent_idx.len()), None);
                                    let recent_cols = grid_cols(content_w, 194.0, 12.0, 5);
                                    let card_w = ((content_w - 12.0 * (recent_cols - 1) as f32) / recent_cols as f32)
                                        .clamp(182.0, 240.0)
                                        .floor();
                                    egui::ScrollArea::horizontal()
                                        .id_salt("mx-recent-strip")
                                        .max_height(142.0)
                                        .auto_shrink([false, true])
                                        .show(ui, |ui| {
                                            ui.horizontal(|ui| {
                                                ui.spacing_mut().item_spacing.x = 12.0;
                                                for idx in recent_idx {
                                                    let (key, name, resp) = {
                                                        let it = &self.items[idx];
                                                        let dur = it.info.as_ref().map_or(0.0, |i| i.duration);
                                                        let meta = if dur > 0.0 {
                                                            format!("{}  ·  {}", k::fmt_time(dur), k::fmt_size(it.size))
                                                        } else {
                                                            k::fmt_size(it.size)
                                                        };
                                                        let progress = self.s.resume.get(&it.key).map_or(0.0, |p| if dur > 0.0 { (p / dur) as f32 } else { 0.0 });
                                                        let resp = ui
                                                            .push_id(&it.key, |ui| {
                                                                continue_card(ui, card_w, &it.name, &meta, it.thumb.as_ref(), progress)
                                                            })
                                                            .inner;
                                                        (it.key.clone(), it.name.clone(), resp)
                                                    };
                                                    if ui.is_rect_visible(resp.rect.expand(160.0)) {
                                                        self.request_item_meta(idx);
                                                    }
                                                    if resp.clicked() {
                                                        open = Some((key, name, false));
                                                    }
                                                }
                                            });
                                        });
                                    ui.add_space(10.0);
                                }

                                if self.search.is_empty() {
                                    let fav_idx: Vec<usize> = (0..self.items.len())
                                        .filter(|&i| self.s.favorites.contains(&self.items[i].key))
                                        .take(10)
                                        .collect();
                                    if !fav_idx.is_empty() {
                                        k::section_row_colored(ui, "Favorites", &format!("{} starred", fav_idx.len()), None);
                                        let fav_cols = phase3_grid_cols(content_w);
                                        let card_w = ((content_w - 12.0 * (fav_cols - 1) as f32) / fav_cols as f32)
                                            .clamp(182.0, crate::gx_tokens::size::CAROUSEL_CARD_WIDTH.max(240.0))
                                            .floor();
                                        egui::ScrollArea::horizontal()
                                            .id_salt("mx-favorites-strip")
                                            .max_height(142.0)
                                            .auto_shrink([false, true])
                                            .show(ui, |ui| {
                                                ui.horizontal(|ui| {
                                                    ui.spacing_mut().item_spacing.x = 12.0;
                                                    for idx in fav_idx {
                                                        let (key, name, resp) = {
                                                            let it = &self.items[idx];
                                                            let dur = it.info.as_ref().map_or(0.0, |i| i.duration);
                                                            let meta = if dur > 0.0 {
                                                                format!("{}  ·  {}", k::fmt_time(dur), k::fmt_size(it.size))
                                                            } else {
                                                                k::fmt_size(it.size)
                                                            };
                                                            let progress = self.s.resume.get(&it.key).map_or(0.0, |p| if dur > 0.0 { (p / dur) as f32 } else { 0.0 });
                                                            let resp = ui
                                                                .push_id(("fav", &it.key), |ui| {
                                                                    continue_card(ui, card_w, &it.name, &meta, it.thumb.as_ref(), progress)
                                                                })
                                                                .inner;
                                                            (it.key.clone(), it.name.clone(), resp)
                                                        };
                                                        if ui.is_rect_visible(resp.rect.expand(160.0)) {
                                                            self.request_item_meta(idx);
                                                        }
                                                        if resp.clicked() {
                                                            open = Some((key, name, false));
                                                        }
                                                    }
                                                });
                                            });
                                        ui.add_space(10.0);
                                    }
                                }

                                k::section(ui, &format!("STORAGE ({})", drives.len()));
                                if drives.is_empty() {
                                    k::bento_frame().show(ui, |ui| {
                                        let msg = if self.scan_rx.is_some() {
                                            "Scanning device drives and folders for videos…"
                                        } else {
                                            "No local drives indexed yet. Click + to add a folder or turn on All Drives."
                                        };
                                        ui.label(RichText::new(msg).color(k::text2()));
                                    });
                                } else {
                                    let gap = 12.0;
                                    let cols = grid_cols(content_w, 240.0, gap, 4);
                                    let card_w = ((content_w - gap * (cols - 1) as f32) / cols as f32).floor();
                                    for chunk in drives.chunks(cols) {
                                        ui.horizontal(|ui| {
                                            ui.spacing_mut().item_spacing.x = gap;
                                            for d in chunk {
                                                let share = if total_videos > 0 && d.video_count > 0 {
                                                    (d.video_count as f32 / total_videos as f32).clamp(0.04, 1.0)
                                                } else {
                                                    0.0
                                                };
                                                let meta = format!(
                                                    "{} folder{}  ·  {} video{}  ·  {}",
                                                    d.folder_count,
                                                    if d.folder_count == 1 { "" } else { "s" },
                                                    d.video_count,
                                                    if d.video_count == 1 { "" } else { "s" },
                                                    k::fmt_size(d.total_size)
                                                );
                                                let clicked = ui
                                                    .push_id(&d.root, |ui| {
                                                        drive_card(ui, card_w, &d.short_tag, &d.label, &meta, share, d.has_new).clicked()
                                                    })
                                                    .inner;
                                                if clicked {
                                                    self.explorer_dir = Some(d.root.clone());
                                                }
                                            }
                                        });
                                        ui.add_space(10.0);
                                    }
                                }

                                if self.search.is_empty() {
                                    ui.add_space(6.0);
                                    k::section(ui, "OPEN MEDIA  ·  EXTERNAL & STREAMS");
                                    let stream_sub = if self.s.recent_streams.is_empty() {
                                        "Play MP4, HLS, or DASH URL".to_string()
                                    } else {
                                        format!("{} recent stream(s)", self.s.recent_streams.len())
                                    };
                                    if content_w >= 640.0 {
                                        let half_w = ((content_w - 12.0) * 0.5).floor();
                                        ui.horizontal(|ui| {
                                            ui.spacing_mut().item_spacing.x = 12.0;
                                            ui.allocate_ui(vec2(half_w, 82.0), |ui| {
                                                k::bento_frame().show(ui, |ui| {
                                                    ui.set_width((half_w - 32.0).max(140.0));
                                                    if k::settings_nav_row_colored(ui, Icon::Folder, k::accent(), "Open Local File", "Pick any video from PC or drive").clicked() {
                                                        self.pick_open_file();
                                                    }
                                                });
                                            });
                                            ui.allocate_ui(vec2(half_w, 82.0), |ui| {
                                                k::bento_frame().show(ui, |ui| {
                                                    ui.set_width((half_w - 32.0).max(140.0));
                                                    if k::settings_nav_row_colored(ui, Icon::Link, k::text(), "Network Stream", &stream_sub).clicked() {
                                                        self.show_url = true;
                                                    }
                                                });
                                            });
                                        });
                                    } else {
                                        k::bento_frame().show(ui, |ui| {
                                            if k::settings_nav_row_colored(ui, Icon::Folder, k::text(), "Open Local File", "Pick any video from PC or drive").clicked() {
                                                self.pick_open_file();
                                            }
                                            k::bento_divider(ui);
                                            if k::settings_nav_row_colored(ui, Icon::Link, k::text(), "Network Stream", &stream_sub).clicked() {
                                                self.show_url = true;
                                            }
                                        });
                                    }
                                }

                                let quick = self.quick_access_dirs();
                                if !quick.is_empty() && self.search.is_empty() {
                                    ui.add_space(8.0);
                                    k::section(ui, "QUICK LIBRARY FOLDERS");
                                    let gap = 12.0;
                                    let cols = grid_cols(content_w, 220.0, gap, 4);
                                    let card_w = ((content_w - gap * (cols - 1) as f32) / cols as f32).floor();
                                    for chunk in quick.chunks(cols) {
                                        ui.horizontal(|ui| {
                                            ui.spacing_mut().item_spacing.x = gap;
                                            for (name, path, count) in chunk {
                                                let meta = format!("{count} video{}", if *count == 1 { "" } else { "s" });
                                                let pstr = if self.showcase {
                                                    "Studio Library".to_string()
                                                } else {
                                                    path.to_string_lossy().to_string()
                                                };
                                                if folder_grid_card(ui, card_w, name, &meta, &pstr, false).clicked() {
                                                    self.explorer_dir = Some(path.clone());
                                                }
                                            }
                                        });
                                        ui.add_space(10.0);
                                    }
                                }

                                if !self.search.is_empty() {
                                    let list: Vec<usize> = self.visible_items().into_iter().take(60).collect();
                                    if !list.is_empty() {
                                        ui.add_space(8.0);
                                        k::section(ui, &format!("MATCHING VIDEOS ({})", list.len()));
                                        let view_mode = self.s.view_mode();
                                        self.render_video_indices(ui, &list, view_mode, content_w, &cur, &mut open, &mut action_to_run);
                                    }
                                    self.render_transcript_search_hits(ui);
                                }
                            }
                        }

                        HomeViewTab::Folders => {
                            if self.folder_filter.is_none() {
                                ui.horizontal_wrapped(|ui| {
                                    ui.spacing_mut().item_spacing = vec2(6.0, 6.0);
                                    let all_lbl = if self.showcase {
                                        format!("All Media ({total_videos})")
                                    } else {
                                        format!("All Drives ({total_videos})")
                                    };
                                    if k::chip(ui, &all_lbl, self.drive_filter.is_none()).clicked() {
                                        self.drive_filter = None;
                                        self.flat_limit = 240;
                                    }
                                    for d in &drives {
                                        let chip_lbl = if self.showcase {
                                            format!("{} ({})", d.label, d.video_count)
                                        } else {
                                            format!("{} ({})", d.short_tag, d.video_count)
                                        };
                                        if k::chip(ui, &chip_lbl, self.drive_filter.as_ref() == Some(&d.root)).clicked() {
                                            self.drive_filter = Some(d.root.clone());
                                            self.flat_limit = 240;
                                        }
                                    }
                                    if k::chip(ui, "+ New Folder", self.show_new_folder).clicked() {
                                        self.show_new_folder = !self.show_new_folder;
                                    }
                                    if k::chip_icon(
                                        ui,
                                        Icon::Check,
                                        if self.selection_mode { "Done" } else { "Select" },
                                        self.selection_mode,
                                        k::text(),
                                    )
                                    .clicked()
                                    {
                                        if self.selection_mode {
                                            self.clear_selection();
                                        } else {
                                            self.selection_mode = true;
                                        }
                                    }
                                    if self.selection_mode && !folders.is_empty() && k::chip(ui, "Select All", false).clicked() {
                                        for f in &folders {
                                            self.selected_folders.insert(f.path.clone());
                                        }
                                    }
                                });
                                ui.add_space(8.0);

                                let q = self.search.to_lowercase();
                                let visible_folders: Vec<&FolderSummary> = folders
                                    .iter()
                                    .filter(|f| {
                                        q.is_empty()
                                            || f.name.to_lowercase().contains(&q)
                                            || f.path.to_string_lossy().to_lowercase().contains(&q)
                                    })
                                    .collect();
                                let total_f = visible_folders.len();
                                let slice: Vec<&FolderSummary> = visible_folders.into_iter().take(self.flat_limit).collect();

                                if self.s.view_mode().is_card_layout() {
                                    let gap = crate::gx_tokens::spacing::S12;
                                    let cols = phase3_grid_cols(content_w);
                                    let card_w = ((content_w - gap * (cols - 1) as f32) / cols as f32).floor();
                                    for chunk in slice.chunks(cols) {
                                        ui.horizontal(|ui| {
                                            ui.spacing_mut().item_spacing.x = gap;
                                            for f in chunk {
                                                let meta = format!("{} video{}  ·  {}", f.count, if f.count == 1 { "" } else { "s" }, k::fmt_size(f.total_size));
                                                let path_hint = if self.showcase {
                                                    "Studio Library".to_string()
                                                } else {
                                                    f.path.to_string_lossy().to_string()
                                                };
                                                let is_sel = self.selected_folders.contains(&f.path);
                                                let resp = ui
                                                    .push_id(&f.path, |ui| {
                                                        folder_grid_card_selectable(
                                                            ui,
                                                            card_w,
                                                            &f.name,
                                                            &meta,
                                                            &path_hint,
                                                            f.has_new,
                                                            is_sel,
                                                            self.selection_mode,
                                                        )
                                                    })
                                                    .inner;
                                                attach_folder_context_menu(
                                                    &resp,
                                                    &f.path,
                                                    is_sel,
                                                    Self::folder_has_nomedia(&f.path),
                                                    &mut folder_action_to_run,
                                                );
                                                if resp.clicked() {
                                                    if self.selection_mode {
                                                        self.toggle_folder_selected(&f.path);
                                                    } else {
                                                        self.folder_filter = Some(f.path.clone());
                                                    }
                                                }
                                            }
                                        });
                                        ui.add_space(10.0);
                                    }
                                } else {
                                    for f in slice {
                                        let meta = format!("{} video{}  ·  {}", f.count, if f.count == 1 { "" } else { "s" }, k::fmt_size(f.total_size));
                                        let sub_path = if self.showcase {
                                            "Studio Library".to_string()
                                        } else {
                                            f.path.to_string_lossy().to_string()
                                        };
                                        let is_sel = self.selected_folders.contains(&f.path);
                                        let resp = ui
                                            .push_id(&f.path, |ui| {
                                                folder_list_row_selectable(
                                                    ui,
                                                    &f.name,
                                                    &sub_path,
                                                    &meta,
                                                    f.has_new,
                                                    is_sel,
                                                    self.selection_mode,
                                                )
                                            })
                                            .inner;
                                        attach_folder_context_menu(
                                            &resp,
                                            &f.path,
                                            is_sel,
                                            Self::folder_has_nomedia(&f.path),
                                            &mut folder_action_to_run,
                                        );
                                        if resp.clicked() {
                                            if self.selection_mode {
                                                self.toggle_folder_selected(&f.path);
                                            } else {
                                                self.folder_filter = Some(f.path.clone());
                                            }
                                        }
                                        ui.add_space(6.0);
                                    }
                                }
                                if total_f > self.flat_limit {
                                    ui.add_space(6.0);
                                    if k::chip(ui, &format!("Show more folders ({} remaining)", total_f - self.flat_limit), false).clicked() {
                                        self.flat_limit += 240;
                                    }
                                }
                            } else if let Some(f) = self.folder_filter.clone() {
                                let fname = f.file_name().map(|n| n.to_string_lossy().to_string()).filter(|s| !s.is_empty()).unwrap_or_else(|| f.display().to_string());
                                ui.horizontal(|ui| {
                                    if k::chip(ui, "‹ Folders", false).clicked() {
                                        self.folder_filter = None;
                                    }
                                    if k::chip(ui, "Open in Explore", false).clicked() {
                                        self.go_explorer_dir(Some(f.clone()));
                                    }
                                    ui.add_space(6.0);
                                    ui.label(RichText::new(&fname).size(18.0).family(k::semibold()).color(k::text()));
                                });
                                ui.add_space(8.0);
                                let list: Vec<usize> = self.visible_items().into_iter().take(self.flat_limit).collect();
                                let view_mode = self.s.view_mode();
                                self.render_video_indices(ui, &list, view_mode, content_w, &cur, &mut open, &mut action_to_run);
                            }
                        }

                        HomeViewTab::AllVideos => {
                            let mut list = self.visible_items();
                            let now_sys = std::time::SystemTime::now();
                            if let Some(sp) = self.smart_playlist {
                                list.retain(|&i| self.item_matches_smart_playlist(&self.items[i], sp, now_sys));
                                if sp == SmartPlaylist::AddedThisWeek {
                                    list.sort_by(|&a, &b| {
                                        self.items[b]
                                            .modified
                                            .cmp(&self.items[a].modified)
                                            .then_with(|| media::natural_cmp(&self.items[a].key, &self.items[b].key))
                                    });
                                }
                            } else {
                                match self.home_category {
                                    LibraryCategory::All => {}
                                    LibraryCategory::Watching => {
                                        list.retain(|&i| self.s.resume.get(&self.items[i].key).copied().unwrap_or(0.0) > 1.0);
                                    }
                                    LibraryCategory::Recent => {
                                        list.sort_by(|&a, &b| {
                                            self.items[b]
                                                .modified
                                                .cmp(&self.items[a].modified)
                                                .then_with(|| media::natural_cmp(&self.items[a].key, &self.items[b].key))
                                        });
                                        list.truncate(24);
                                    }
                                    LibraryCategory::Favorites => {
                                        list.retain(|&i| self.s.favorites.contains(&self.items[i].key));
                                    }
                                    LibraryCategory::Hd4k => {
                                        list.retain(|&i| {
                                            self.items[i].info.as_ref().is_some_and(|inf| inf.height >= 720 || inf.width >= 1280)
                                        });
                                    }
                                    LibraryCategory::Subtitled => {
                                        list.retain(|&i| {
                                            self.items[i].has_subs || self.items[i].info.as_ref().is_some_and(|inf| !inf.subtitles.is_empty())
                                        });
                                    }
                                    LibraryCategory::LongForm => {
                                        list.retain(|&i| self.items[i].info.as_ref().is_some_and(|inf| inf.duration >= 600.0));
                                    }
                                }
                            }
                            let total_l = list.len();
                            if list.is_empty() && self.scan_rx.is_none() {
                                ui.add_space(12.0);
                                let (empty_icon, empty_title, empty_sub) = match self.home_category {
                                    LibraryCategory::Favorites => (Icon::StarOutline, "No Favorites Yet", "Star any video or right-click to keep it pinned here."),
                                    LibraryCategory::Watching => (Icon::Clock, "Nothing In Progress", "Videos you start watching will appear here with saved progress."),
                                    _ => (Icon::Search, "No Matching Videos", "Try clearing your search, switching categories, or adding a folder."),
                                };
                                k::empty_state_card(ui, empty_icon, empty_title, empty_sub);
                            } else {
                                let total_bytes: u64 = list.iter().map(|&i| self.items[i].size).sum();
                                let sec_title = if let Some(sp) = self.smart_playlist {
                                    sp.label().to_uppercase()
                                } else if self.home_category == LibraryCategory::All {
                                    "ALL VIDEOS".to_string()
                                } else {
                                    self.home_category.label().to_uppercase()
                                };
                                k::section(ui, &format!("{sec_title}  ·  {total_l}  ·  {}", k::fmt_size(total_bytes)));
                                let capped: Vec<usize> = list.into_iter().take(self.flat_limit).collect();
                                let view_mode = self.s.view_mode();
                                self.render_video_indices(ui, &capped, view_mode, content_w, &cur, &mut open, &mut action_to_run);
                                if total_l > self.flat_limit {
                                    ui.add_space(8.0);
                                    if k::chip(ui, &format!("Show more videos ({} remaining)", total_l - self.flat_limit), false).clicked() {
                                        self.flat_limit += 240;
                                    }
                                }
                            }
                            if !self.search.is_empty() {
                                self.render_transcript_search_hits(ui);
                            }
                        }

                        HomeViewTab::Recent => {
                            let mut indices: Vec<usize> = (0..self.items.len()).collect();
                            indices.sort_by(|&a, &b| {
                                self.items[b]
                                    .modified
                                    .cmp(&self.items[a].modified)
                                    .then_with(|| media::natural_cmp(&self.items[a].key, &self.items[b].key))
                            });
                            let q = self.search.to_lowercase();
                            if !q.is_empty() {
                                indices.retain(|&i| self.items[i].name.to_lowercase().contains(&q));
                            }
                            indices.truncate(60);
                            if indices.is_empty() {
                                k::empty_state_card(ui, Icon::Clock, "No Recent Videos", "Videos you add or modify will appear here.");
                            } else {
                                let view_mode = self.s.view_mode();
                                self.render_video_indices(ui, &indices, view_mode, content_w, &cur, &mut open, &mut action_to_run);
                            }
                        }

                        HomeViewTab::Favorites => {
                            let q = self.search.to_lowercase();
                            let favs: Vec<usize> = (0..self.items.len())
                                .filter(|&i| {
                                    self.s.favorites.contains(&self.items[i].key)
                                        && (q.is_empty() || self.items[i].name.to_lowercase().contains(&q))
                                })
                                .collect();
                            if favs.is_empty() {
                                k::empty_state_card(
                                    ui,
                                    Icon::StarOutline,
                                    "No Favorites Yet",
                                    "Click the star icon or right-click any video to add it to Favorites.",
                                );
                            } else {
                                let view_mode = self.s.view_mode();
                                self.render_video_indices(ui, &favs, view_mode, content_w, &cur, &mut open, &mut action_to_run);
                            }
                        }

                        HomeViewTab::NetworkShares => {
                            self.render_network_shares_view(ui);
                        }

                        HomeViewTab::PrivateVault => {
                            self.render_private_vault_view(ui);
                        }

                        HomeViewTab::RecycleBin => {
                            self.render_recycle_bin_view(ui);
                        }

                        HomeViewTab::Downloader => {
                            self.render_downloader_view(ui);
                        }

                        HomeViewTab::HiddenStatus => {
                            self.render_hidden_status_view(ui);
                        }

                        HomeViewTab::WatchTogether | HomeViewTab::Settings => {}
                    }
                });
            });

            self.quick_actions_panel(ui, actions_anchor, just_opened_actions);
            self.advanced_sort_panel(ui, tune_anchor, just_opened_sort);
            self.home_jam_modal_ui(ui.ctx());
            self.home_floating_bottom_nav(ui.ctx(), has_rail, avail, content_w);

            if let Some(f) = open_folder_first {
                if let Some(first) = self.items.iter().find(|it| it.folder == f || it.path.starts_with(&f)) {
                    open = Some((first.key.clone(), first.name.clone(), false));
                }
            }
            if let Some((key, act)) = action_to_run {
                match act {
                    VideoAction::Play => {
                        if let Some(it) = self.items.iter().find(|i| i.key == key) {
                            open = Some((it.key.clone(), it.name.clone(), false));
                        }
                    }
                    VideoAction::PlayStart => {
                        if let Some(it) = self.items.iter().find(|i| i.key == key) {
                            open = Some((it.key.clone(), it.name.clone(), true));
                        }
                    }
                    VideoAction::ToggleFav => {
                        let added = self.s.toggle_favorite(&key);
                        self.toast(if added { "Added to Favorites".into() } else { "Removed from Favorites".into() });
                    }
                    VideoAction::ToggleSelect => {
                        self.toggle_video_selected(&key);
                    }
                    VideoAction::MoveToPrivate => {
                        self.move_video_to_private_vault(&key, ui.ctx());
                    }
                    VideoAction::MoveToRecycleBin => {
                        self.move_video_to_recycle_bin(&key, None);
                    }
                    VideoAction::CopyPath => {
                        if self.showcase {
                            self.toast("Link copied".into());
                        } else {
                            ui.ctx().copy_text(key);
                            self.toast("Path copied to clipboard".into());
                        }
                    }
                    VideoAction::Reveal => {
                        let p = PathBuf::from(&key);
                        if let Some(parent) = p.parent() {
                            self.go_explorer_dir(Some(parent.to_path_buf()));
                        }
                    }
                }
            }
            if let Some(fa) = folder_action_to_run {
                match fa {
                    FolderAction::ToggleSelect(p) => {
                        self.selection_mode = true;
                        self.toggle_folder_selected(&p);
                    }
                    FolderAction::Play(p) => {
                        if let Some(first) = self.items.iter().find(|it| {
                            !self.is_folder_excluded(&it.folder)
                                && (it.folder == p || it.path.starts_with(&p))
                        }) {
                            open = Some((first.key.clone(), first.name.clone(), false));
                        }
                    }
                    FolderAction::ToggleNomedia(p) => {
                        let marker = p.join(".nomedia");
                        if marker.exists() {
                            if std::fs::remove_file(&marker).is_ok() {
                                self.rescan();
                                self.toast("Folder unhidden".into());
                            }
                        } else if p.is_dir() && std::fs::write(&marker, b"").is_ok() {
                            self.rescan();
                            self.toast("Folder hidden with .nomedia".into());
                        }
                    }
                    FolderAction::MoveToPrivate(p) => {
                        self.selected_folders.clear();
                        self.selected_videos.clear();
                        self.selected_folders.insert(p);
                        self.move_selected_to_private_vault(ui.ctx());
                    }
                    FolderAction::MoveToRecycleBin(p) => {
                        self.selected_folders.clear();
                        self.selected_videos.clear();
                        self.selected_folders.insert(p);
                        self.move_selected_to_recycle_bin();
                    }
                    FolderAction::Exclude(p) => {
                        if !self.s.excluded_folders.contains(&p) {
                            self.s.excluded_folders.push(p.clone());
                            self.s.save();
                            if self
                                .folder_filter
                                .as_ref()
                                .is_some_and(|cur| cur == &p || cur.starts_with(&p))
                            {
                                self.folder_filter = None;
                            }
                            if self
                                .explorer_dir
                                .as_ref()
                                .is_some_and(|cur| cur == &p || cur.starts_with(&p))
                            {
                                self.explorer_dir = None;
                            }
                            self.toast("Folder excluded from library".into());
                        }
                    }
                    FolderAction::Properties(p) => {
                        self.selection_mode = true;
                        self.selected_folders.insert(p);
                        self.show_selection_properties = true;
                    }
                }
            }
            if let Some((src, name, from_start)) = open {
                if from_start {
                    self.s.resume.remove(&src);
                }
                if src == demo::SOURCE {
                    self.open_demo();
                } else {
                    self.open_media(src, name);
                }
            }
        });
    }

    fn render_transcript_search_hits(&mut self, ui: &mut Ui) {
        let hits = self.transcript_index.search(&self.search, 12);
        if hits.is_empty() {
            return;
        }
        ui.add_space(crate::gx_tokens::spacing::S12);
        k::section(ui, &format!("TRANSCRIPT MATCHES ({})", hits.len()));
        for hit in hits {
            k::bento_frame().show(ui, |ui| {
                ui.horizontal(|ui| {
                    if k::chip(ui, &k::fmt_time(hit.timestamp_s), true).clicked() {
                        self.pending_open_seek_s = Some(hit.timestamp_s);
                        self.open_media(hit.video_path.clone(), hit.video_title.clone());
                    }
                    ui.vertical(|ui| {
                        ui.label(
                            RichText::new(&hit.video_title)
                                .size(crate::gx_tokens::typography::SUBHEAD.size)
                                .family(k::semibold())
                                .color(k::text()),
                        );
                        ui.label(
                            RichText::new(&hit.snippet)
                                .size(crate::gx_tokens::typography::FOOTNOTE.size)
                                .color(k::text2()),
                        );
                    });
                });
            });
            ui.add_space(crate::gx_tokens::spacing::S6);
        }
    }

    fn render_private_vault_view(&mut self, ui: &mut Ui) {
        if !self.private_vault_unlocked {
            k::bento_frame().show(ui, |ui| {
                ui.vertical_centered(|ui| {
                    ui.add_space(crate::gx_tokens::spacing::S12);
                    let (r, _) = ui.allocate_exact_size(vec2(32.0, 32.0), Sense::hover());
                    k::paint_icon(ui.painter(), Icon::Lock, r, k::text());
                    ui.add_space(crate::gx_tokens::spacing::S8);
                    ui.label(
                        RichText::new("Private folder is locked")
                            .size(crate::gx_tokens::typography::TITLE.size)
                            .family(k::semibold())
                            .color(k::text()),
                    );
                    ui.label(
                        RichText::new("Verify with Windows Hello to view hidden videos and encrypted thumbnails.")
                            .size(crate::gx_tokens::typography::FOOTNOTE.size)
                            .color(k::text2()),
                    );
                    if let Some(err) = &self.private_vault_error {
                        ui.add_space(crate::gx_tokens::spacing::S6);
                        ui.label(
                            RichText::new(err)
                                .size(crate::gx_tokens::typography::FOOTNOTE.size)
                                .color(k::sys_red()),
                        );
                    }
                    ui.add_space(crate::gx_tokens::spacing::S12);
                    let lbl = if self.private_vault_checking {
                        "Waiting for Windows Hello…"
                    } else {
                        "Unlock with Windows Hello"
                    };
                    if k::chip(ui, lbl, true).clicked() {
                        self.request_unlock_private_vault(ui.ctx());
                    }
                    ui.add_space(crate::gx_tokens::spacing::S12);
                });
            });
            return;
        }

        ui.horizontal(|ui| {
            ui.spacing_mut().item_spacing.x = crate::gx_tokens::spacing::S8;
            if k::chip_fixed_icon(ui, Some(Icon::Lock), "Lock", 110.0, false, k::text()).clicked() {
                self.lock_private_vault();
            }
            if k::chip_fixed_icon(ui, Some(Icon::Refresh), "Refresh", 116.0, false, k::text())
                .clicked()
            {
                self.refresh_private_vault_index(ui.ctx());
            }
        });
        ui.add_space(crate::gx_tokens::spacing::S12);

        let vault_dir = crate::private_vault::default_vault_dir();
        let entries = self.private_vault_entries.clone();
        if entries.is_empty() {
            k::empty_state_card(
                ui,
                Icon::Lock,
                "No hidden videos",
                "Right-click any local video in your Library and choose Move to Private folder.",
            );
            return;
        }

        for entry in entries {
            k::bento_frame().show(ui, |ui| {
                ui.horizontal(|ui| {
                    if let Some(tex) = self.private_vault_thumbs.get(&entry.id) {
                        ui.image((tex.id(), vec2(88.0, 50.0)));
                    } else {
                        let (r, _) = ui.allocate_exact_size(vec2(32.0, 32.0), Sense::hover());
                        k::paint_icon(ui.painter(), Icon::VideoFile, r, k::text2());
                    }
                    ui.vertical(|ui| {
                        ui.label(
                            RichText::new(&entry.title)
                                .size(crate::gx_tokens::typography::HEADLINE.size)
                                .family(k::semibold())
                                .color(k::text()),
                        );
                        ui.label(
                            RichText::new(format!(
                                "{}  ·  {}",
                                k::fmt_size(entry.size_bytes),
                                k::fmt_time(entry.duration_s)
                            ))
                            .size(crate::gx_tokens::typography::FOOTNOTE.size)
                            .color(k::text2()),
                        );
                    });
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        if k::chip(ui, "Delete", false).clicked() {
                            let _ = crate::private_vault::delete_entry_from_vault(
                                &vault_dir, &entry.id,
                            );
                            self.refresh_private_vault_index(ui.ctx());
                        }
                        if k::chip(ui, "Restore", false).clicked()
                            && crate::private_vault::restore_entry_from_vault(&vault_dir, &entry.id)
                                .is_ok()
                        {
                            self.refresh_private_vault_index(ui.ctx());
                            self.rescan();
                            self.toast("Restored to library".into());
                        }
                        if k::chip(ui, "Play", true).clicked() {
                            let path = crate::private_vault::media_path(&vault_dir, &entry);
                            self.open_media(
                                path.to_string_lossy().to_string(),
                                entry.title.clone(),
                            );
                        }
                    });
                });
            });
            ui.add_space(crate::gx_tokens::spacing::S8);
        }
    }

    fn render_hidden_status_view(&mut self, ui: &mut Ui) {
        ui.horizontal_wrapped(|ui| {
            ui.spacing_mut().item_spacing = vec2(8.0, 6.0);
            if k::chip_fixed_icon(
                ui,
                Some(Icon::Refresh),
                if self.hidden_status_scanning {
                    "Scanning…"
                } else {
                    "Scan Now"
                },
                124.0,
                self.hidden_status_scanning,
                k::text(),
            )
            .clicked()
            {
                self.refresh_hidden_and_statuses(ui.ctx());
            }
            if k::chip_fixed_icon(
                ui,
                Some(Icon::FolderPlus),
                "Add Status Folder",
                156.0,
                false,
                k::text(),
            )
            .clicked()
            {
                if let Some(dir) = rfd::FileDialog::new().pick_folder() {
                    if !self.s.custom_status_folders.contains(&dir) {
                        self.s.custom_status_folders.push(dir);
                        self.s.save();
                    }
                    self.refresh_hidden_and_statuses(ui.ctx());
                }
            }
            if !self.status_items.is_empty()
                && k::chip_icon(
                    ui,
                    Icon::Download,
                    "Save All Statuses",
                    true,
                    k::pill_text(),
                )
                .clicked()
            {
                self.save_all_statuses();
            }
        });
        ui.add_space(crate::gx_tokens::spacing::S10);

        k::section(ui, &format!("STATUS SAVER ({})", self.status_items.len()));
        if self.status_items.is_empty() {
            k::bento_frame().show(ui, |ui| {
                ui.label(
                    RichText::new("No WhatsApp or local .Statuses media discovered yet.")
                        .size(13.0)
                        .family(k::semibold())
                        .color(k::text()),
                );
                ui.label(
                    RichText::new("Click 'Add Status Folder' to pick a .Statuses or WhatsApp media folder to save video and image statuses.")
                        .size(11.5)
                        .color(k::text2()),
                );
            });
        } else {
            let mut save_idx: Option<usize> = None;
            let mut play_item: Option<(String, String)> = None;
            for (idx, st) in self.status_items.iter().enumerate() {
                k::bento_frame().show(ui, |ui| {
                    ui.horizontal(|ui| {
                        let (r, _) = ui.allocate_exact_size(vec2(28.0, 28.0), Sense::hover());
                        k::paint_icon(
                            ui.painter(),
                            if st.is_video {
                                Icon::VideoFile
                            } else {
                                Icon::Camera
                            },
                            r,
                            k::text2(),
                        );
                        ui.vertical(|ui| {
                            ui.label(
                                RichText::new(&st.name)
                                    .size(13.5)
                                    .family(k::semibold())
                                    .color(k::text()),
                            );
                            ui.label(
                                RichText::new(format!(
                                    "{} · {} · {}",
                                    st.source_label,
                                    if st.is_video { "Video" } else { "Image" },
                                    k::fmt_size(st.size_bytes)
                                ))
                                .size(11.5)
                                .color(k::text2()),
                            );
                        });
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            if st.already_saved {
                                ui.label(RichText::new("Saved").size(12.0).color(k::text3()));
                            } else if k::chip(ui, "Save", true).clicked() {
                                save_idx = Some(idx);
                            }
                            if st.is_video && k::chip(ui, "Play", false).clicked() {
                                play_item =
                                    Some((st.path.to_string_lossy().to_string(), st.name.clone()));
                            }
                        });
                    });
                });
                ui.add_space(6.0);
            }
            if let Some(i) = save_idx {
                self.save_status_item(i);
            }
            if let Some((p, t)) = play_item {
                self.open_media(p, t);
            }
        }

        ui.add_space(crate::gx_tokens::spacing::S12);
        k::section(
            ui,
            &format!("HIDDEN MEDIA ({})", self.hidden_media_items.len()),
        );
        if self.hidden_media_items.is_empty() {
            k::empty_state_card(
                ui,
                Icon::Eye,
                "No Hidden Media Found",
                "Hidden videos inside .nomedia folders, dot-folders, or OS-hidden directories will appear here.",
            );
            return;
        }

        let hidden_clone = self.hidden_media_items.clone();
        for item in hidden_clone {
            k::bento_frame().show(ui, |ui| {
                ui.horizontal(|ui| {
                    let (r, _) = ui.allocate_exact_size(vec2(28.0, 28.0), Sense::hover());
                    k::paint_icon(ui.painter(), Icon::Eye, r, k::text2());
                    ui.vertical(|ui| {
                        ui.label(
                            RichText::new(&item.name)
                                .size(13.5)
                                .family(k::semibold())
                                .color(k::text()),
                        );
                        ui.label(
                            RichText::new(format!(
                                "{} · {} · {}",
                                item.reason,
                                k::fmt_size(item.size_bytes),
                                item.folder.display()
                            ))
                            .size(11.5)
                            .color(k::text2()),
                        );
                    });
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        let p_str = item.path.to_string_lossy().to_string();
                        if k::chip(ui, "Recycle Bin", false).clicked() {
                            self.move_video_to_recycle_bin(&p_str, Some("Hidden Media"));
                            self.refresh_hidden_and_statuses(ui.ctx());
                        }
                        if k::chip(ui, "Private", false).clicked() {
                            self.move_video_to_private_vault(&p_str, ui.ctx());
                            self.refresh_hidden_and_statuses(ui.ctx());
                        }
                        if k::chip(ui, "Unhide", false).clicked() {
                            match crate::hidden_status::unhide_item(&item) {
                                Ok(msg) => {
                                    self.toast(msg);
                                    self.rescan();
                                    self.refresh_hidden_and_statuses(ui.ctx());
                                }
                                Err(e) => self.toast(e),
                            }
                        }
                        if k::chip(ui, "Play", true).clicked() {
                            self.open_media(p_str, item.name.clone());
                        }
                    });
                });
            });
            ui.add_space(6.0);
        }
    }

    fn render_downloader_view(&mut self, ui: &mut Ui) {
        use crate::link_downloader::{
            classify_url, default_downloads_dir, is_probable_playlist_url, looks_like_http_url,
            DownloadQuality, DownloadStatus,
        };

        let out_dir = self
            .s
            .download_dir
            .clone()
            .unwrap_or_else(default_downloads_dir);

        k::bento_frame().show(ui, |ui| {
            ui.horizontal(|ui| {
                ui.label(
                    RichText::new("Paste Video or Playlist Link")
                        .size(crate::gx_tokens::typography::HEADLINE.size)
                        .family(k::semibold())
                        .color(k::text()),
                );
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    let eng_badge = if self.yt_dlp_available {
                        "yt-dlp + Native"
                    } else {
                        "Native + FFmpeg"
                    };
                    ui.label(
                        RichText::new(eng_badge)
                            .size(crate::gx_tokens::typography::CAPTION.size)
                            .color(k::text3()),
                    );
                });
            });
            ui.add_space(4.0);
            ui.label(
                RichText::new("Supports Instagram, Pinterest, YouTube, TikTok, X, Reddit, HLS (.m3u8), DASH (.mpd), M3U/PLS playlists, and direct MP4/MKV links.")
                    .size(crate::gx_tokens::typography::FOOTNOTE.size)
                    .color(k::text2()),
            );
            ui.add_space(8.0);

            let w = ui.available_width();
            k::text_input_box(
                ui,
                &mut self.downloader_url_input,
                "https://www.instagram.com/reel/... or pinterest.com/pin/... or .m3u8",
                w,
            );
            ui.add_space(8.0);

            if looks_like_http_url(&self.downloader_url_input) {
                let kind = classify_url(&self.downloader_url_input);
                let is_pl = is_probable_playlist_url(&self.downloader_url_input);
                ui.horizontal_wrapped(|ui| {
                    ui.spacing_mut().item_spacing = vec2(8.0, 6.0);
                    ui.label(
                        RichText::new(format!("Detected: {}", kind.label()))
                            .size(12.0)
                            .family(k::semibold())
                            .color(k::text()),
                    );
                    if is_pl {
                        ui.label(
                            RichText::new("· Playlist link detected")
                                .size(12.0)
                                .color(k::text2()),
                        );
                    }
                });
                ui.add_space(6.0);
            }

            ui.horizontal_wrapped(|ui| {
                ui.spacing_mut().item_spacing = vec2(6.0, 6.0);
                ui.label(RichText::new("Quality:").size(12.0).color(k::text2()));
                for q in DownloadQuality::ALL {
                    if k::chip(ui, q.label(), self.downloader_quality == q).clicked() {
                        self.downloader_quality = q;
                    }
                }
            });
            ui.add_space(8.0);

            ui.horizontal_wrapped(|ui| {
                ui.spacing_mut().item_spacing = vec2(8.0, 6.0);
                let valid = looks_like_http_url(&self.downloader_url_input);
                let inspect_lbl = if self.downloader_inspecting {
                    "Detecting…"
                } else {
                    "Detect Links / Playlist"
                };
                if k::chip_icon(ui, Icon::Search, inspect_lbl, false, k::text()).clicked() && valid && !self.downloader_inspecting {
                    let u = self.downloader_url_input.clone();
                    self.inspect_link_or_playlist(&u, ui.ctx());
                }
                if k::chip_icon(ui, Icon::Download, "Download", true, k::pill_text()).clicked() && valid {
                    let u = self.downloader_url_input.clone();
                    self.enqueue_link_download(&u, "", self.downloader_quality, ui.ctx());
                }
                if k::chip_icon(ui, Icon::Play, "Stream Now", false, k::text()).clicked() && valid {
                    let u = self.downloader_url_input.trim().to_string();
                    let title = u.rsplit('/').next().unwrap_or("Stream").to_string();
                    self.open_media(u, title);
                }
                if k::chip_icon(ui, Icon::Folder, "Output Folder", false, k::text()).clicked() {
                    if let Some(dir) = rfd::FileDialog::new().pick_folder() {
                        self.s.download_dir = Some(dir);
                        self.s.save();
                    }
                }
            });

            ui.add_space(4.0);
            ui.label(
                RichText::new(format!("Saving to: {}", out_dir.display()))
                    .size(11.0)
                    .color(k::text3()),
            );

            if let Some(err) = &self.downloader_error {
                ui.add_space(6.0);
                ui.label(RichText::new(err).size(12.0).color(k::sys_red()));
            }
        });

        // Detected Playlist / Extracted Video Candidates Card
        if let Some(mut info) = self.detected_playlist.take() {
            ui.add_space(crate::gx_tokens::spacing::S10);
            let mut keep_card = true;
            let mut play_url: Option<(String, String)> = None;
            let mut download_items: Vec<(String, String)> = Vec::new();
            k::bento_frame().show(ui, |ui| {
                ui.horizontal(|ui| {
                    ui.vertical(|ui| {
                        ui.label(
                            RichText::new(if info.is_playlist {
                                format!(
                                    "Detected Playlist ({} items) · {}",
                                    info.entries.len(),
                                    info.platform.label()
                                )
                            } else {
                                format!("Detected Media · {}", info.platform.label())
                            })
                            .size(14.5)
                            .family(k::semibold())
                            .color(k::text()),
                        );
                        ui.label(RichText::new(&info.title).size(12.5).color(k::text2()));
                        if let Some(note) = &info.note {
                            ui.label(RichText::new(note).size(11.0).color(k::text3()));
                        }
                    });
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        if k::chip(ui, "Dismiss", false).clicked() {
                            keep_card = false;
                        }
                    });
                });
                ui.add_space(8.0);
                ui.horizontal_wrapped(|ui| {
                    ui.spacing_mut().item_spacing = vec2(8.0, 6.0);
                    if k::chip(ui, "Select All", false).clicked() {
                        for e in &mut info.entries {
                            e.selected = true;
                        }
                    }
                    if k::chip(ui, "Select None", false).clicked() {
                        for e in &mut info.entries {
                            e.selected = false;
                        }
                    }
                    let sel_count = info.entries.iter().filter(|e| e.selected).count();
                    if sel_count > 0
                        && k::chip_icon(
                            ui,
                            Icon::Download,
                            &format!("Download Selected ({sel_count})"),
                            true,
                            k::pill_text(),
                        )
                        .clicked()
                    {
                        for e in info.entries.iter().filter(|e| e.selected) {
                            download_items.push((e.url.clone(), e.title.clone()));
                        }
                    }
                    if let Some(first) = info.entries.iter().find(|e| e.selected) {
                        if k::chip_icon(ui, Icon::Play, "Play Selected", false, k::text()).clicked()
                        {
                            play_url = Some((first.url.clone(), first.title.clone()));
                        }
                    }
                });
                ui.add_space(6.0);
                for (idx, entry) in info.entries.iter_mut().enumerate().take(40) {
                    ui.horizontal(|ui| {
                        ui.checkbox(&mut entry.selected, "");
                        ui.vertical(|ui| {
                            ui.label(
                                RichText::new(format!("{}. {}", idx + 1, entry.title))
                                    .size(12.5)
                                    .color(k::text()),
                            );
                            let mut meta_parts = Vec::new();
                            if let Some(q) = &entry.quality_label {
                                meta_parts.push(q.clone());
                            }
                            if let Some(d) = entry.duration_s {
                                meta_parts.push(k::fmt_time(d));
                            }
                            if !meta_parts.is_empty() {
                                ui.label(
                                    RichText::new(meta_parts.join(" · "))
                                        .size(11.0)
                                        .color(k::text3()),
                                );
                            }
                        });
                    });
                }
            });
            if keep_card {
                self.detected_playlist = Some(info);
            }
            for (u, t) in download_items {
                self.enqueue_link_download(&u, &t, self.downloader_quality, ui.ctx());
            }
            if let Some((u, t)) = play_url {
                self.open_media(u, t);
            }
        }

        ui.add_space(crate::gx_tokens::spacing::S12);
        k::section(
            ui,
            &format!("DOWNLOAD QUEUE ({})", self.download_jobs.len()),
        );
        if self.download_jobs.is_empty() {
            k::empty_state_card(
                ui,
                Icon::Download,
                "No Downloads Yet",
                "Paste any Instagram, Pinterest, playlist, or direct video link above to detect and download.",
            );
            return;
        }

        let mut remove_id: Option<String> = None;
        let mut play_path: Option<(String, String)> = None;
        let mut reveal_dir: Option<PathBuf> = None;
        for job in &self.download_jobs {
            k::bento_frame().show(ui, |ui| {
                ui.horizontal(|ui| {
                    let (r, _) = ui.allocate_exact_size(vec2(30.0, 30.0), Sense::hover());
                    k::paint_icon(ui.painter(), Icon::Download, r, k::text2());
                    ui.vertical(|ui| {
                        ui.label(
                            RichText::new(&job.title)
                                .size(13.5)
                                .family(k::semibold())
                                .color(k::text()),
                        );
                        ui.label(
                            RichText::new(format!(
                                "{} · {} · {}",
                                job.platform.label(),
                                job.quality.label(),
                                job.speed_text
                            ))
                            .size(11.5)
                            .color(match &job.status {
                                DownloadStatus::Failed(_) => k::sys_red(),
                                _ => k::text2(),
                            }),
                        );
                        if matches!(
                            job.status,
                            DownloadStatus::Downloading | DownloadStatus::Resolving
                        ) {
                            ui.add_space(4.0);
                            let bar = egui::ProgressBar::new(job.progress.clamp(0.0, 1.0))
                                .desired_width(240.0);
                            ui.add(bar);
                        }
                    });
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        match &job.status {
                            DownloadStatus::Completed => {
                                if let Some(p) = &job.output_path {
                                    if k::chip(ui, "Play", true).clicked() {
                                        play_path = Some((
                                            p.to_string_lossy().to_string(),
                                            job.title.clone(),
                                        ));
                                    }
                                    if let Some(parent) = p.parent() {
                                        if k::chip(ui, "Folder", false).clicked() {
                                            reveal_dir = Some(parent.to_path_buf());
                                        }
                                    }
                                }
                            }
                            DownloadStatus::Queued
                            | DownloadStatus::Resolving
                            | DownloadStatus::Downloading => {
                                if k::chip(ui, "Cancel", false).clicked() {
                                    job.cancel.store(true, std::sync::atomic::Ordering::Relaxed);
                                }
                            }
                            DownloadStatus::Failed(_) | DownloadStatus::Cancelled => {
                                if k::chip(ui, "Remove", false).clicked() {
                                    remove_id = Some(job.id.clone());
                                }
                            }
                        }
                    });
                });
            });
            ui.add_space(6.0);
        }
        if let Some(id) = remove_id {
            self.download_jobs.retain(|j| j.id != id);
        }
        if let Some((p, t)) = play_path {
            self.open_media(p, t);
        }
        if let Some(dir) = reveal_dir {
            self.go_explorer_dir(Some(dir));
        }
    }

    fn render_recycle_bin_view(&mut self, ui: &mut Ui) {
        let entries = self.recycle_bin_entries.clone();
        ui.horizontal_wrapped(|ui| {
            ui.spacing_mut().item_spacing = vec2(8.0, 6.0);
            if k::chip_fixed_icon(ui, Some(Icon::Refresh), "Refresh", 110.0, false, k::text())
                .clicked()
            {
                self.refresh_recycle_bin();
            }
            if !entries.is_empty()
                && k::chip_fixed_icon(
                    ui,
                    Some(Icon::Trash),
                    "Empty Bin",
                    124.0,
                    false,
                    k::sys_red(),
                )
                .clicked()
            {
                self.empty_recycle_bin();
            }
            let status_txt = if self.s.recycle_bin_enabled {
                format!(
                    "Auto-clean after {} days",
                    self.s.recycle_bin_retention_days
                )
            } else {
                "Soft-delete disabled (deletes permanently)".to_string()
            };
            ui.label(
                RichText::new(status_txt)
                    .size(crate::gx_tokens::typography::FOOTNOTE.size)
                    .color(k::text3()),
            );
        });
        ui.add_space(crate::gx_tokens::spacing::S10);

        if entries.is_empty() {
            k::empty_state_card(
                ui,
                Icon::Trash,
                "Recycle Bin is Empty",
                "Right-click any video or select folders and choose Move to Recycle Bin for safe recovery.",
            );
            return;
        }

        let now_ms = crate::recycle_bin::now_millis();
        for entry in entries {
            k::bento_frame().show(ui, |ui| {
                ui.horizontal(|ui| {
                    let (r, _) = ui.allocate_exact_size(vec2(32.0, 32.0), Sense::hover());
                    k::paint_icon(ui.painter(), Icon::VideoFile, r, k::text2());
                    ui.vertical(|ui| {
                        ui.label(
                            RichText::new(&entry.title)
                                .size(crate::gx_tokens::typography::HEADLINE.size)
                                .family(k::semibold())
                                .color(k::text()),
                        );
                        let age =
                            crate::recycle_bin::format_deleted_age(entry.deleted_at_ms, now_ms);
                        let dur = if entry.duration_s > 0.0 {
                            format!("{}  ·  ", k::fmt_time(entry.duration_s))
                        } else {
                            String::new()
                        };
                        let batch = entry
                            .batch_label
                            .as_deref()
                            .map(|b| format!("  ·  From {b}"))
                            .unwrap_or_default();
                        ui.label(
                            RichText::new(format!(
                                "{dur}{}  ·  Deleted {age}{batch}",
                                k::fmt_size(entry.size_bytes),
                            ))
                            .size(crate::gx_tokens::typography::FOOTNOTE.size)
                            .color(k::text2()),
                        );
                        ui.label(
                            RichText::new(&entry.original_parent)
                                .size(crate::gx_tokens::typography::CAPTION.size)
                                .color(k::text3()),
                        );
                    });
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        if k::chip(ui, "Delete Forever", false).clicked() {
                            self.delete_recycle_bin_forever(&entry.id);
                        }
                        if k::chip(ui, "Restore", true).clicked() {
                            self.restore_recycle_bin_entry(&entry.id);
                        }
                    });
                });
            });
            ui.add_space(crate::gx_tokens::spacing::S8);
        }
    }

    fn render_network_shares_view(&mut self, ui: &mut Ui) {
        use crate::network_shares::{
            delete_credential, new_server_id, store_credential, NetworkProtocol,
            NetworkServerConfig,
        };

        ui.horizontal(|ui| {
            ui.spacing_mut().item_spacing.x = crate::gx_tokens::spacing::S8;
            if k::chip_fixed_icon(
                ui,
                Some(Icon::Plus),
                "Add server",
                132.0,
                self.net_shares.show_add_modal,
                k::text(),
            )
            .clicked()
            {
                self.net_shares.show_add_modal = !self.net_shares.show_add_modal;
                self.net_shares.form_error = None;
                if self.net_shares.show_add_modal && self.net_shares.form_port.is_empty() {
                    self.net_shares.form_port = self
                        .net_shares
                        .form_protocol
                        .default_port(self.net_shares.form_use_tls)
                        .to_string();
                }
                if self.net_shares.show_add_modal {
                    self.start_net_discovery(ui.ctx());
                }
            }
            if k::chip_fixed_icon(
                ui,
                Some(Icon::Refresh),
                if self.net_shares.discovering {
                    "Scanning LAN…"
                } else {
                    "Discover LAN"
                },
                148.0,
                self.net_shares.discovering,
                k::text(),
            )
            .clicked()
            {
                self.net_shares.show_add_modal = true;
                self.start_net_discovery(ui.ctx());
            }
            if self.net_shares.active_server_id.is_some()
                && k::chip(ui, "All servers", false).clicked()
            {
                self.net_shares.active_server_id = None;
                self.net_shares.nav_stack.clear();
                self.net_shares.entries.clear();
                self.net_shares.browse_error = None;
            }
        });
        ui.add_space(crate::gx_tokens::spacing::S12);

        if self.net_shares.show_add_modal {
            k::bento_frame().show(ui, |ui| {
                ui.horizontal(|ui| {
                    ui.label(
                        RichText::new("Add network server")
                            .size(crate::gx_tokens::typography::HEADLINE.size)
                            .family(k::semibold())
                            .color(k::text()),
                    );
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        if k::chip(ui, "Close", false).clicked() {
                            self.net_shares.show_add_modal = false;
                            self.net_shares.form_password.clear();
                        }
                    });
                });
                ui.add_space(crate::gx_tokens::spacing::S8);

                if !self.net_shares.discovered.is_empty() || self.net_shares.discovering {
                    k::section(ui, "DISCOVERED ON THIS NETWORK");
                    if self.net_shares.discovering {
                        ui.label(
                            RichText::new("Scanning for SMB, WebDAV, and DLNA servers…")
                                .size(crate::gx_tokens::typography::FOOTNOTE.size)
                                .color(k::text2()),
                        );
                    }
                    let found_list = self.net_shares.discovered.clone();
                    for srv in found_list {
                        ui.horizontal(|ui| {
                            ui.label(
                                RichText::new(format!("{} · {}", srv.protocol.label(), srv.name))
                                    .size(crate::gx_tokens::typography::SUBHEAD.size)
                                    .color(k::text()),
                            );
                            ui.label(
                                RichText::new(format!("{}:{}", srv.host, srv.port))
                                    .size(crate::gx_tokens::typography::FOOTNOTE.size)
                                    .color(k::text2()),
                            );
                            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                if k::chip(ui, "Use", false).clicked() {
                                    self.net_shares.form_protocol = srv.protocol;
                                    self.net_shares.form_name = srv.name;
                                    self.net_shares.form_host = srv.host;
                                    self.net_shares.form_port = srv.port.to_string();
                                    self.net_shares.form_share = srv.share;
                                    self.net_shares.form_use_tls = srv.use_tls;
                                    self.net_shares.form_error = None;
                                }
                            });
                        });
                    }
                    ui.add_space(crate::gx_tokens::spacing::S8);
                }

                k::section(ui, "PROTOCOL");
                ui.horizontal(|ui| {
                    ui.spacing_mut().item_spacing.x = crate::gx_tokens::spacing::S8;
                    for proto in NetworkProtocol::ALL {
                        let active = self.net_shares.form_protocol == proto;
                        if k::chip(ui, proto.label(), active).clicked() {
                            self.net_shares.form_protocol = proto;
                            self.net_shares.form_port =
                                proto.default_port(self.net_shares.form_use_tls).to_string();
                        }
                    }
                });
                ui.add_space(crate::gx_tokens::spacing::S8);

                let field_w = (ui.available_width() - 16.0).min(460.0);
                ui.horizontal(|ui| {
                    ui.label(
                        RichText::new("Name")
                            .size(crate::gx_tokens::typography::FOOTNOTE.size)
                            .color(k::text2()),
                    );
                    ui.add_space(8.0);
                    k::text_input_box(
                        ui,
                        &mut self.net_shares.form_name,
                        "Living Room NAS",
                        field_w * 0.65,
                    );
                });
                ui.horizontal(|ui| {
                    ui.label(
                        RichText::new("Host / URL")
                            .size(crate::gx_tokens::typography::FOOTNOTE.size)
                            .color(k::text2()),
                    );
                    ui.add_space(8.0);
                    k::text_input_box(
                        ui,
                        &mut self.net_shares.form_host,
                        "192.168.1.50 or nas.local",
                        field_w * 0.55,
                    );
                    k::text_input_box(ui, &mut self.net_shares.form_port, "Port", 72.0);
                });
                let share_hint = match self.net_shares.form_protocol {
                    NetworkProtocol::Smb => "Share name (e.g. Media)",
                    NetworkProtocol::WebDav => "Base path (e.g. /webdav)",
                    NetworkProtocol::Dlna => "ContentDirectory Control URL",
                };
                ui.horizontal(|ui| {
                    ui.label(
                        RichText::new("Share / Path")
                            .size(crate::gx_tokens::typography::FOOTNOTE.size)
                            .color(k::text2()),
                    );
                    ui.add_space(8.0);
                    k::text_input_box(
                        ui,
                        &mut self.net_shares.form_share,
                        share_hint,
                        field_w * 0.65,
                    );
                });
                if self.net_shares.form_protocol == NetworkProtocol::WebDav {
                    ui.checkbox(&mut self.net_shares.form_use_tls, "Use HTTPS (TLS)");
                }
                if self.net_shares.form_protocol != NetworkProtocol::Dlna {
                    ui.horizontal(|ui| {
                        ui.label(
                            RichText::new("Username")
                                .size(crate::gx_tokens::typography::FOOTNOTE.size)
                                .color(k::text2()),
                        );
                        ui.add_space(8.0);
                        k::text_input_box(
                            ui,
                            &mut self.net_shares.form_username,
                            "Optional username",
                            field_w * 0.5,
                        );
                    });
                    ui.horizontal(|ui| {
                        ui.label(
                            RichText::new("Password")
                                .size(crate::gx_tokens::typography::FOOTNOTE.size)
                                .color(k::text2()),
                        );
                        ui.add_space(8.0);
                        ui.add_sized(
                            [field_w * 0.5, 32.0],
                            egui::TextEdit::singleline(&mut self.net_shares.form_password)
                                .password(true)
                                .hint_text("Stored in Windows Credential Manager"),
                        );
                    });
                }
                if let Some(err) = &self.net_shares.form_error {
                    ui.label(
                        RichText::new(err)
                            .size(crate::gx_tokens::typography::FOOTNOTE.size)
                            .color(k::sys_red()),
                    );
                }
                ui.add_space(crate::gx_tokens::spacing::S8);
                if k::chip(ui, "Save server", true).clicked() {
                    let host = self.net_shares.form_host.trim().to_string();
                    if host.is_empty() {
                        self.net_shares.form_error =
                            Some("Enter a server host or IP address.".into());
                    } else {
                        let proto = self.net_shares.form_protocol;
                        let use_tls = self.net_shares.form_use_tls;
                        let port = self
                            .net_shares
                            .form_port
                            .trim()
                            .parse::<u16>()
                            .unwrap_or_else(|_| proto.default_port(use_tls));
                        let name = if self.net_shares.form_name.trim().is_empty() {
                            host.clone()
                        } else {
                            self.net_shares.form_name.trim().to_string()
                        };
                        let id = new_server_id();
                        let user = self.net_shares.form_username.trim().to_string();
                        let pass = self.net_shares.form_password.clone();
                        let cred_res = if !user.is_empty() || !pass.is_empty() {
                            store_credential(&id, &user, &pass)
                        } else {
                            Ok(())
                        };
                        match cred_res {
                            Ok(()) => {
                                let cfg = NetworkServerConfig {
                                    id,
                                    name,
                                    protocol: proto,
                                    host,
                                    port,
                                    share: self.net_shares.form_share.trim().to_string(),
                                    use_tls,
                                    username: user,
                                };
                                self.s.network_servers.push(cfg);
                                self.s.save();
                                self.net_shares.form_password.clear();
                                self.net_shares.form_name.clear();
                                self.net_shares.form_host.clear();
                                self.net_shares.form_share.clear();
                                self.net_shares.form_username.clear();
                                self.net_shares.show_add_modal = false;
                                self.toast("Server saved securely".into());
                            }
                            Err(e) => {
                                self.net_shares.form_error = Some(e);
                            }
                        }
                    }
                }
            });
            ui.add_space(crate::gx_tokens::spacing::S12);
        }

        let active_server = self
            .net_shares
            .active_server_id
            .as_ref()
            .and_then(|id| self.s.network_servers.iter().find(|s| &s.id == id))
            .cloned();

        if let Some(srv) = active_server {
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = crate::gx_tokens::spacing::S8;
                if self.net_shares.nav_stack.len() > 1 && k::chip(ui, "Up", false).clicked() {
                    self.net_shares.nav_stack.pop();
                    if let Some((lbl, path)) = self.net_shares.nav_stack.last().cloned() {
                        self.net_shares.nav_stack.pop();
                        self.open_net_server_path(srv.clone(), lbl, path, false, ui.ctx());
                    }
                }
                let trail: Vec<String> = self
                    .net_shares
                    .nav_stack
                    .iter()
                    .map(|(l, _)| l.clone())
                    .collect();
                ui.label(
                    RichText::new(trail.join("  /  "))
                        .size(crate::gx_tokens::typography::SUBHEAD.size)
                        .family(k::semibold())
                        .color(k::text()),
                );
            });
            ui.add_space(crate::gx_tokens::spacing::S8);

            if self.net_shares.browsing {
                ui.label(
                    RichText::new("Loading remote folder…")
                        .size(crate::gx_tokens::typography::BODY.size)
                        .color(k::text2()),
                );
                return;
            }
            if let Some(err) = &self.net_shares.browse_error {
                k::empty_state_card(ui, Icon::Link, "Could not connect to server", err);
                return;
            }
            let entries = self.net_shares.entries.clone();
            if entries.is_empty() {
                k::empty_state_card(
                    ui,
                    Icon::Folder,
                    "No playable videos found",
                    "This folder has no supported video files or subfolders.",
                );
                return;
            }
            for entry in entries {
                k::bento_frame().show(ui, |ui| {
                    ui.horizontal(|ui| {
                        let icon = if entry.is_dir {
                            Icon::Folder
                        } else {
                            Icon::VideoFile
                        };
                        let (r, _) = ui.allocate_exact_size(vec2(20.0, 20.0), Sense::hover());
                        k::paint_icon(ui.painter(), icon, r, k::text2());
                        ui.label(
                            RichText::new(&entry.name)
                                .size(crate::gx_tokens::typography::BODY.size)
                                .color(k::text()),
                        );
                        if !entry.is_dir && entry.size_bytes > 0 {
                            ui.label(
                                RichText::new(k::fmt_size(entry.size_bytes))
                                    .size(crate::gx_tokens::typography::FOOTNOTE.size)
                                    .color(k::text2()),
                            );
                        }
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            let btn_lbl = if entry.is_dir { "Open" } else { "Stream" };
                            if k::chip(ui, btn_lbl, !entry.is_dir).clicked() {
                                if entry.is_dir {
                                    self.open_net_server_path(
                                        srv.clone(),
                                        entry.name.clone(),
                                        entry.path_or_id.clone(),
                                        false,
                                        ui.ctx(),
                                    );
                                } else {
                                    self.open_media_with_headers(
                                        entry.stream_url.clone(),
                                        entry.name.clone(),
                                        entry.http_headers.clone(),
                                    );
                                }
                            }
                        });
                    });
                });
                ui.add_space(crate::gx_tokens::spacing::S8);
            }
            return;
        }

        let servers = self.s.network_servers.clone();
        if servers.is_empty() && !self.net_shares.show_add_modal {
            k::empty_state_card(
                ui,
                Icon::Link,
                "No network servers saved",
                "Click Add server to connect to SMB (v2/v3), WebDAV, or DLNA/UPnP shares on your network.",
            );
            return;
        }
        for srv in servers {
            k::bento_frame().show(ui, |ui| {
                ui.horizontal(|ui| {
                    ui.vertical(|ui| {
                        ui.label(
                            RichText::new(format!("{}  ·  {}", srv.name, srv.protocol.label()))
                                .size(crate::gx_tokens::typography::HEADLINE.size)
                                .family(k::semibold())
                                .color(k::text()),
                        );
                        ui.label(
                            RichText::new(srv.display_address())
                                .size(crate::gx_tokens::typography::FOOTNOTE.size)
                                .color(k::text2()),
                        );
                    });
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        if k::chip(ui, "Remove", false).clicked() {
                            delete_credential(&srv.id);
                            self.s.network_servers.retain(|s| s.id != srv.id);
                            self.s.save();
                        }
                        if k::chip(ui, "Browse", true).clicked() {
                            self.open_net_server_path(
                                srv.clone(),
                                srv.name.clone(),
                                String::new(),
                                true,
                                ui.ctx(),
                            );
                        }
                    });
                });
            });
            ui.add_space(crate::gx_tokens::spacing::S8);
        }
    }

    #[allow(clippy::too_many_arguments)]
    fn render_video_indices(
        &mut self,
        ui: &mut Ui,
        indices: &[usize],
        view_mode: VideoViewMode,
        content_w: f32,
        cur: &str,
        open: &mut Option<(String, String, bool)>,
        action_to_run: &mut Option<(String, VideoAction)>,
    ) {
        let display_mode = self.s.home_display_mode;
        let is_clean = display_mode == VideoDisplayMode::Clean;
        let gap_y = if display_mode == VideoDisplayMode::Compact {
            2.0
        } else {
            4.0
        };
        match view_mode {
            VideoViewMode::Grid => {
                let gap = if display_mode == VideoDisplayMode::Compact {
                    9.0
                } else {
                    crate::gx_tokens::spacing::S12
                };
                let cols = phase3_grid_cols(content_w);
                let card_w = ((content_w - gap * (cols - 1) as f32) / cols as f32).floor();
                for chunk in indices.chunks(cols) {
                    ui.horizontal(|ui| {
                        ui.spacing_mut().item_spacing.x = gap;
                        for &idx in chunk {
                            let (key, name, is_fav, resp, fav_clicked) = {
                                let it = &self.items[idx];
                                let dur = it.info.as_ref().map_or(0.0, |i| i.duration);
                                let ext_tag = it
                                    .path
                                    .extension()
                                    .map(|e| e.to_string_lossy().to_uppercase())
                                    .unwrap_or_default();
                                let meta = if is_clean {
                                    String::new()
                                } else if dur > 0.0 {
                                    format!(
                                        "{}  ·  {}  ·  {}",
                                        k::fmt_time(dur),
                                        k::fmt_size(it.size),
                                        ext_tag
                                    )
                                } else {
                                    format!("{}  ·  {}", k::fmt_size(it.size), ext_tag)
                                };
                                let res = if is_clean {
                                    None
                                } else {
                                    it.info.as_ref().and_then(|i| i.resolution_label())
                                };
                                let cc = !is_clean
                                    && (it.has_subs
                                        || it
                                            .info
                                            .as_ref()
                                            .is_some_and(|i| !i.subtitles.is_empty()));
                                let progress = if is_clean {
                                    0.0
                                } else {
                                    self.s.resume.get(&it.key).map_or(0.0, |p| {
                                        if dur > 0.0 {
                                            (p / dur) as f32
                                        } else {
                                            0.0
                                        }
                                    })
                                };
                                let is_fav = self.s.favorites.contains(&it.key);
                                let (resp, fav_clicked) = ui
                                    .push_id(&it.key, |ui| {
                                        video_grid_card(
                                            ui,
                                            card_w,
                                            &it.name,
                                            &meta,
                                            res.as_deref(),
                                            cc,
                                            is_fav,
                                            it.thumb.as_ref(),
                                            progress,
                                            it.key == cur || self.selected_videos.contains(&it.key),
                                        )
                                    })
                                    .inner;
                                (it.key.clone(), it.name.clone(), is_fav, resp, fav_clicked)
                            };
                            if ui.is_rect_visible(resp.rect.expand(160.0)) {
                                self.request_item_meta(idx);
                            }
                            if fav_clicked {
                                *action_to_run = Some((key.clone(), VideoAction::ToggleFav));
                            } else if resp.clicked() {
                                if self.selection_mode {
                                    *action_to_run = Some((key.clone(), VideoAction::ToggleSelect));
                                } else {
                                    *open = Some((key.clone(), name, false));
                                }
                            }
                            attach_video_context_menu(&resp, &key, is_fav, action_to_run);
                        }
                    });
                    ui.add_space(if display_mode == VideoDisplayMode::Compact {
                        7.0
                    } else {
                        10.0
                    });
                }
            }

            VideoViewMode::Flex => {
                // Editorial Flex Mosaic: wide hero showcase + responsive adaptive pairs/trios
                let gap = 12.0;
                let group_size = if content_w >= 860.0 { 3 } else { 2 };
                for (g_idx, group) in indices.chunks(group_size).enumerate() {
                    if content_w >= 860.0 && group.len() >= 2 {
                        let hero_w = if group.len() == 3 {
                            ((content_w - gap * 2.0) * 0.44).floor()
                        } else {
                            ((content_w - gap) * 0.56).floor()
                        };
                        let tile_w = if group.len() == 3 {
                            ((content_w - hero_w - gap * 2.0) * 0.5).floor()
                        } else {
                            (content_w - hero_w - gap).floor()
                        };
                        ui.horizontal(|ui| {
                            ui.spacing_mut().item_spacing.x = gap;
                            let items_ordered: Vec<usize> = if g_idx % 2 == 1 && group.len() == 3 {
                                vec![group[1], group[2], group[0]]
                            } else {
                                group.to_vec()
                            };
                            for (pos_in_row, &idx) in items_ordered.iter().enumerate() {
                                let is_hero = (g_idx % 2 == 0 && pos_in_row == 0)
                                    || (g_idx % 2 == 1 && pos_in_row == items_ordered.len() - 1);
                                let w = if is_hero { hero_w } else { tile_w };
                                let (key, name, is_fav, resp, fav_clicked) = {
                                    let it = &self.items[idx];
                                    let dur = it.info.as_ref().map_or(0.0, |i| i.duration);
                                    let ext_tag = it
                                        .path
                                        .extension()
                                        .map(|e| e.to_string_lossy().to_uppercase())
                                        .unwrap_or_default();
                                    let folder_name = it
                                        .folder
                                        .file_name()
                                        .map(|n| n.to_string_lossy().to_string())
                                        .unwrap_or_default();
                                    let meta = if is_hero {
                                        if dur > 0.0 {
                                            format!(
                                                "{}  ·  {}  ·  {}  ·  {}",
                                                folder_name,
                                                k::fmt_time(dur),
                                                k::fmt_size(it.size),
                                                ext_tag
                                            )
                                        } else {
                                            format!(
                                                "{}  ·  {}  ·  {}",
                                                folder_name,
                                                k::fmt_size(it.size),
                                                ext_tag
                                            )
                                        }
                                    } else if dur > 0.0 {
                                        format!(
                                            "{}  ·  {}  ·  {}",
                                            k::fmt_time(dur),
                                            k::fmt_size(it.size),
                                            ext_tag
                                        )
                                    } else {
                                        format!("{}  ·  {}", k::fmt_size(it.size), ext_tag)
                                    };
                                    let res = it.info.as_ref().and_then(|i| i.resolution_label());
                                    let cc = it.has_subs
                                        || it
                                            .info
                                            .as_ref()
                                            .is_some_and(|i| !i.subtitles.is_empty());
                                    let progress = self.s.resume.get(&it.key).map_or(0.0, |p| {
                                        if dur > 0.0 {
                                            (p / dur) as f32
                                        } else {
                                            0.0
                                        }
                                    });
                                    let is_fav = self.s.favorites.contains(&it.key);
                                    let (resp, fav_clicked) = ui
                                        .push_id(&it.key, |ui| {
                                            video_flex_card(
                                                ui,
                                                w,
                                                168.0,
                                                &it.name,
                                                &meta,
                                                res.as_deref(),
                                                cc,
                                                is_fav,
                                                it.thumb.as_ref(),
                                                progress,
                                                it.key == cur
                                                    || self.selected_videos.contains(&it.key),
                                            )
                                        })
                                        .inner;
                                    (it.key.clone(), it.name.clone(), is_fav, resp, fav_clicked)
                                };
                                if ui.is_rect_visible(resp.rect.expand(160.0)) {
                                    self.request_item_meta(idx);
                                }
                                if fav_clicked {
                                    *action_to_run = Some((key.clone(), VideoAction::ToggleFav));
                                } else if resp.clicked() {
                                    if self.selection_mode {
                                        *action_to_run =
                                            Some((key.clone(), VideoAction::ToggleSelect));
                                    } else {
                                        *open = Some((key.clone(), name, false));
                                    }
                                }
                                attach_video_context_menu(&resp, &key, is_fav, action_to_run);
                            }
                        });
                    } else {
                        let hero_idx = group[0];
                        let (key, name, is_fav, resp, fav_clicked) = {
                            let it = &self.items[hero_idx];
                            let dur = it.info.as_ref().map_or(0.0, |i| i.duration);
                            let ext_tag = it
                                .path
                                .extension()
                                .map(|e| e.to_string_lossy().to_uppercase())
                                .unwrap_or_default();
                            let folder_name = it
                                .folder
                                .file_name()
                                .map(|n| n.to_string_lossy().to_string())
                                .unwrap_or_default();
                            let meta = format!(
                                "{}  ·  {}  ·  {}",
                                folder_name,
                                k::fmt_size(it.size),
                                ext_tag
                            );
                            let res = it.info.as_ref().and_then(|i| i.resolution_label());
                            let cc = it.has_subs
                                || it.info.as_ref().is_some_and(|i| !i.subtitles.is_empty());
                            let progress = self.s.resume.get(&it.key).map_or(0.0, |p| {
                                if dur > 0.0 {
                                    (p / dur) as f32
                                } else {
                                    0.0
                                }
                            });
                            let is_fav = self.s.favorites.contains(&it.key);
                            let (resp, fav_clicked) = ui
                                .push_id(&it.key, |ui| {
                                    video_flex_card(
                                        ui,
                                        content_w,
                                        172.0,
                                        &it.name,
                                        &meta,
                                        res.as_deref(),
                                        cc,
                                        is_fav,
                                        it.thumb.as_ref(),
                                        progress,
                                        it.key == cur,
                                    )
                                })
                                .inner;
                            (it.key.clone(), it.name.clone(), is_fav, resp, fav_clicked)
                        };
                        if ui.is_rect_visible(resp.rect.expand(160.0)) {
                            self.request_item_meta(hero_idx);
                        }
                        if fav_clicked {
                            *action_to_run = Some((key.clone(), VideoAction::ToggleFav));
                        } else if resp.clicked() {
                            if self.selection_mode {
                                *action_to_run = Some((key.clone(), VideoAction::ToggleSelect));
                            } else {
                                *open = Some((key.clone(), name, false));
                            }
                        }
                        attach_video_context_menu(&resp, &key, is_fav, action_to_run);
                        if group.len() > 1 {
                            ui.add_space(10.0);
                            let idx = group[1];
                            let (key, name, is_fav, resp, fav_clicked) = {
                                let it = &self.items[idx];
                                let dur = it.info.as_ref().map_or(0.0, |i| i.duration);
                                let ext_tag = it
                                    .path
                                    .extension()
                                    .map(|e| e.to_string_lossy().to_uppercase())
                                    .unwrap_or_default();
                                let meta = if dur > 0.0 {
                                    format!(
                                        "{}  ·  {}  ·  {}",
                                        k::fmt_time(dur),
                                        k::fmt_size(it.size),
                                        ext_tag
                                    )
                                } else {
                                    format!("{}  ·  {}", k::fmt_size(it.size), ext_tag)
                                };
                                let res = it.info.as_ref().and_then(|i| i.resolution_label());
                                let cc = it.has_subs
                                    || it.info.as_ref().is_some_and(|i| !i.subtitles.is_empty());
                                let progress = self.s.resume.get(&it.key).map_or(0.0, |p| {
                                    if dur > 0.0 {
                                        (p / dur) as f32
                                    } else {
                                        0.0
                                    }
                                });
                                let is_fav = self.s.favorites.contains(&it.key);
                                let (resp, fav_clicked) = ui
                                    .push_id(&it.key, |ui| {
                                        video_grid_card(
                                            ui,
                                            content_w,
                                            &it.name,
                                            &meta,
                                            res.as_deref(),
                                            cc,
                                            is_fav,
                                            it.thumb.as_ref(),
                                            progress,
                                            it.key == cur || self.selected_videos.contains(&it.key),
                                        )
                                    })
                                    .inner;
                                (it.key.clone(), it.name.clone(), is_fav, resp, fav_clicked)
                            };
                            if ui.is_rect_visible(resp.rect.expand(160.0)) {
                                self.request_item_meta(idx);
                            }
                            if fav_clicked {
                                *action_to_run = Some((key.clone(), VideoAction::ToggleFav));
                            } else if resp.clicked() {
                                if self.selection_mode {
                                    *action_to_run = Some((key.clone(), VideoAction::ToggleSelect));
                                } else {
                                    *open = Some((key.clone(), name, false));
                                }
                            }
                            attach_video_context_menu(&resp, &key, is_fav, action_to_run);
                        }
                    }
                    ui.add_space(10.0);
                }
            }

            VideoViewMode::Details => {
                egui::Frame::new()
                    .fill(k::card())
                    .stroke(Stroke::NONE)
                    .corner_radius(18.0)
                    .inner_margin(egui::Margin::symmetric(0, 6))
                    .shadow(k::card_shadow())
                    .show(ui, |ui| {
                        let table_w = content_w;
                        video_details_header(ui, table_w);
                        for &idx in indices {
                            let (key, name, is_fav, resp, fav_clicked) = {
                                let it = &self.items[idx];
                                let dur = it.info.as_ref().map_or(0.0, |i| i.duration);
                                let ext_tag = it
                                    .path
                                    .extension()
                                    .map(|e| e.to_string_lossy().to_uppercase())
                                    .unwrap_or_else(|| "VIDEO".into());
                                let folder_name = it
                                    .folder
                                    .file_name()
                                    .map(|n| n.to_string_lossy().to_string())
                                    .unwrap_or_else(|| it.folder.to_string_lossy().to_string());
                                let res_str = it.info.as_ref().map_or_else(
                                    || "—".into(),
                                    |i| {
                                        if i.width > 0 && i.height > 0 {
                                            format!("{}×{}", i.width, i.height)
                                        } else {
                                            i.resolution_label().unwrap_or_else(|| "—".into())
                                        }
                                    },
                                );
                                let dur_str = if dur > 0.0 {
                                    k::fmt_time(dur)
                                } else {
                                    "—".into()
                                };
                                let size_str = k::fmt_size(it.size);
                                let mod_str = fmt_modified_age(it.modified);
                                let cc = it.has_subs
                                    || it.info.as_ref().is_some_and(|i| !i.subtitles.is_empty());
                                let progress = self.s.resume.get(&it.key).map_or(0.0, |p| {
                                    if dur > 0.0 {
                                        (p / dur) as f32
                                    } else {
                                        0.0
                                    }
                                });
                                let is_fav = self.s.favorites.contains(&it.key);
                                let (resp, fav_clicked) = ui
                                    .push_id(&it.key, |ui| {
                                        video_details_row(
                                            ui,
                                            table_w,
                                            &it.name,
                                            &folder_name,
                                            &res_str,
                                            &dur_str,
                                            &size_str,
                                            &ext_tag,
                                            &mod_str,
                                            cc,
                                            is_fav,
                                            it.thumb.as_ref(),
                                            progress,
                                            it.key == cur || self.selected_videos.contains(&it.key),
                                        )
                                    })
                                    .inner;
                                (it.key.clone(), it.name.clone(), is_fav, resp, fav_clicked)
                            };
                            if ui.is_rect_visible(resp.rect.expand(160.0)) {
                                self.request_item_meta(idx);
                            }
                            if fav_clicked {
                                *action_to_run = Some((key.clone(), VideoAction::ToggleFav));
                            } else if resp.clicked() {
                                if self.selection_mode {
                                    *action_to_run = Some((key.clone(), VideoAction::ToggleSelect));
                                } else {
                                    *open = Some((key.clone(), name, false));
                                }
                            }
                            attach_video_context_menu(&resp, &key, is_fav, action_to_run);
                        }
                    });
            }

            VideoViewMode::List => {
                for &idx in indices {
                    let (key, name, is_fav, resp, fav_clicked) = {
                        let it = &self.items[idx];
                        let dur = it.info.as_ref().map_or(0.0, |i| i.duration);
                        let ext_tag = it
                            .path
                            .extension()
                            .map(|e| e.to_string_lossy().to_uppercase())
                            .unwrap_or_default();
                        let meta = if is_clean {
                            String::new()
                        } else if dur > 0.0 {
                            format!(
                                "{}  ·  {}  ·  {}",
                                k::fmt_time(dur),
                                k::fmt_size(it.size),
                                ext_tag
                            )
                        } else {
                            format!("{}  ·  {}", k::fmt_size(it.size), ext_tag)
                        };
                        let res = if is_clean {
                            None
                        } else {
                            it.info.as_ref().and_then(|i| i.resolution_label())
                        };
                        let cc = !is_clean
                            && (it.has_subs
                                || it.info.as_ref().is_some_and(|i| !i.subtitles.is_empty()));
                        let progress = if is_clean {
                            0.0
                        } else {
                            self.s.resume.get(&it.key).map_or(0.0, |p| {
                                if dur > 0.0 {
                                    (p / dur) as f32
                                } else {
                                    0.0
                                }
                            })
                        };
                        let is_fav = self.s.favorites.contains(&it.key);
                        let (resp, fav_clicked) = ui
                            .push_id(&it.key, |ui| {
                                media_row_fav(
                                    ui,
                                    &it.name,
                                    &meta,
                                    res.as_deref(),
                                    cc,
                                    is_fav,
                                    it.thumb.as_ref(),
                                    progress,
                                    it.key == cur,
                                )
                            })
                            .inner;
                        (it.key.clone(), it.name.clone(), is_fav, resp, fav_clicked)
                    };
                    if ui.is_rect_visible(resp.rect.expand(160.0)) {
                        self.request_item_meta(idx);
                    }
                    if fav_clicked {
                        *action_to_run = Some((key.clone(), VideoAction::ToggleFav));
                    } else if resp.clicked() {
                        if self.selection_mode {
                            *action_to_run = Some((key.clone(), VideoAction::ToggleSelect));
                        } else {
                            *open = Some((key.clone(), name, false));
                        }
                    }
                    attach_video_context_menu(&resp, &key, is_fav, action_to_run);
                    ui.add_space(gap_y);
                }
            }
        }
    }

    fn home_settings_workspace(&mut self, ui: &mut Ui, content_w: f32, has_rail: bool) {
        let mut save = false;
        let dark = k::is_dark();

        let w = content_w.min(720.0);
        let pad_settings = ((content_w - w) * 0.5).max(0.0);
        egui::ScrollArea::vertical()
            .id_salt("home-settings-scroll")
            .auto_shrink([false, false])
            .show(ui, |ui| {
                ui.set_width(content_w);
                ui.add_space(14.0);
                // Top navigation bar matching Android SettingsScreen
                ui.horizontal(|ui| {
                    let back_lbl = if self.settings_page != SettingsPage::Overview {
                        "Settings"
                    } else {
                        "Library"
                    };
                    if k::pill_button(ui, Some(Icon::Back), back_lbl, false).clicked() {
                        if self.settings_page != SettingsPage::Overview {
                            self.settings_page = SettingsPage::Overview;
                        } else {
                            self.switch_home_view(HomeViewTab::Explorer);
                        }
                    }
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        let theme_icon = if dark { Icon::Sun } else { Icon::Moon };
                        let theme_lbl = if dark { "White" } else { "Black" };
                        if k::pill_button(ui, Some(theme_icon), theme_lbl, false).clicked() {
                            self.s.theme_mode = if dark {
                                ThemeMode::White
                            } else {
                                ThemeMode::Dark
                            };
                            save = true;
                        }
                    });
                });
                ui.add_space(10.0);

                ui.horizontal(|ui| {
                    if pad_settings > 0.5 {
                        ui.add_space(pad_settings);
                    }
                    ui.vertical(|ui| {
                        ui.set_width(w);
                        if self.settings_page == SettingsPage::Overview {
                            k::two_tone_heading(ui, "Settings.", "Preferences & playback.", 26.0);
                        } else {
                            let heading = self.settings_page.title();
                            ui.label(
                                RichText::new(heading)
                                    .size(24.0)
                                    .family(k::semibold())
                                    .color(k::text()),
                            );
                        }
                        ui.add_space(10.0);

                        match self.settings_page {
                            SettingsPage::Overview => self.settings_overview_ui(ui),
                            SettingsPage::Appearance => save |= self.settings_appearance_page(ui),
                            SettingsPage::Playback => save |= self.settings_playback_page(ui),
                            SettingsPage::AudioSubs => save |= self.settings_audio_subs_page(ui),
                            SettingsPage::Gestures => save |= self.settings_gestures_page(ui),
                            SettingsPage::Storage => save |= self.settings_storage_page(ui),
                            SettingsPage::Privacy => save |= self.settings_privacy_page(ui),
                            SettingsPage::About => self.settings_about_page(ui),
                        }
                        ui.add_space(if has_rail { 24.0 } else { 84.0 });
                    });
                });
            });

        if save {
            self.s.save();
        }
    }

    fn settings_overview_ui(&mut self, ui: &mut Ui) {
        let active_gestures = m::GESTURES
            .iter()
            .filter(|(bit, _, _)| self.s.gestures & bit != 0)
            .count();
        let stereo_label = if self.s.mono_audio {
            "Mono"
        } else if self.s.reverse_stereo {
            "Reverse L/R"
        } else {
            "Stereo"
        };
        let sub_sp = (m::SUB_BASE_SP * self.s.sub_scale).round();
        let dec_label = if self.s.hw_decode { "HW" } else { "SW" };
        let drives_n = self.drive_summaries().len();

        k::bento_frame().show(ui, |ui| {
            ui.horizontal(|ui| {
                let (badge_r, _) = ui.allocate_exact_size(vec2(40.0, 40.0), Sense::hover());
                k::paint_brand_badge(ui.painter(), badge_r);
                ui.add_space(6.0);
                ui.vertical(|ui| {
                    ui.label(
                        RichText::new(format!(
                            "GX Player v{}  ·  {} Theme",
                            update::CURRENT_VERSION,
                            self.s.theme_mode.label()
                        ))
                        .size(14.5)
                        .family(k::semibold())
                        .color(k::text()),
                    );
                    ui.label(
                        RichText::new(format!(
                            "{} videos  ·  {} location(s)  ·  {dec_label} decode",
                            self.items.len(),
                            drives_n
                        ))
                        .size(12.0)
                        .color(k::text2()),
                    );
                });
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    ui.spacing_mut().item_spacing.x = 6.0;
                    if k::chip(ui, self.s.view_mode().label(), false).clicked() {
                        self.settings_page = SettingsPage::Appearance;
                    }
                    if k::chip_icon(ui, Icon::Sparkles, "Show Update", false, k::text()).clicked() {
                        if self.update_available.is_some() {
                            self.show_update_dialog = true;
                        } else {
                            self.show_current_update = true;
                        }
                    }
                });
            });
        });
        ui.add_space(12.0);

        ui.label(
            RichText::new("PREFERENCES")
                .size(11.5)
                .monospace()
                .color(k::text3()),
        );
        ui.add_space(6.0);
        k::bento_frame().show(ui, |ui| {
            if k::settings_nav_row_colored(
                ui,
                Icon::Palette,
                k::text(),
                "Appearance",
                &format!(
                    "{}  ·  {} view",
                    self.s.theme_mode.label(),
                    self.s.view_mode().label()
                ),
            )
            .clicked()
            {
                self.settings_page = SettingsPage::Appearance;
            }
            k::bento_divider(ui);
            if k::settings_nav_row_colored(
                ui,
                Icon::Play,
                k::text(),
                "Playback & Decoder",
                &format!(
                    "{dec_label}  ·  {:.0}s seek  ·  {:.2}×",
                    self.s.seek_step, self.s.fast_speed
                ),
            )
            .clicked()
            {
                self.settings_page = SettingsPage::Playback;
            }
            k::bento_divider(ui);
            if k::settings_nav_row_colored(
                ui,
                Icon::Eq,
                k::text(),
                "Audio & Subtitles",
                &format!("{stereo_label}  ·  {sub_sp:.0} sp captions"),
            )
            .clicked()
            {
                self.settings_page = SettingsPage::AudioSubs;
            }
            k::bento_divider(ui);
            if k::settings_nav_row_colored(
                ui,
                Icon::Tune,
                k::text(),
                "Gestures",
                &format!("{active_gestures} of {} enabled", m::GESTURES.len()),
            )
            .clicked()
            {
                self.settings_page = SettingsPage::Gestures;
            }
        });

        ui.add_space(14.0);
        ui.label(
            RichText::new("LIBRARY & PRIVACY")
                .size(11.5)
                .monospace()
                .color(k::text3()),
        );
        ui.add_space(6.0);
        k::bento_frame().show(ui, |ui| {
            if k::settings_nav_row_colored(
                ui,
                Icon::Folder,
                k::text(),
                "Library & Storage",
                &format!("{} videos  ·  {} location(s)", self.items.len(), drives_n),
            )
            .clicked()
            {
                self.settings_page = SettingsPage::Storage;
            }
            k::bento_divider(ui);
            let wt_sub = match (
                self.s.jam_relay_only,
                self.s.jam_tight_sync,
                self.s.jam_pause_on_buffer,
            ) {
                (true, _, _) => "Relay only (IP hidden)".to_string(),
                (false, true, false) => "Direct LAN/UDP · Tight sync · Free play".to_string(),
                (false, true, true) => "Direct LAN/UDP · Tight sync".to_string(),
                (false, false, false) => "Direct LAN/UDP · Free play".to_string(),
                (false, false, true) => "Direct LAN/UDP + Relay".to_string(),
            };
            if k::settings_nav_row_colored(ui, Icon::Shield, k::text(), "Watch Together", &wt_sub)
                .clicked()
            {
                self.settings_page = SettingsPage::Privacy;
            }
        });

        ui.add_space(14.0);
        ui.label(
            RichText::new("APP")
                .size(11.5)
                .monospace()
                .color(k::text3()),
        );
        ui.add_space(6.0);
        k::bento_frame().show(ui, |ui| {
            #[cfg(windows)]
            {
                ui.horizontal(|ui| {
                    let (tile_r, _) = ui.allocate_exact_size(vec2(34.0, 34.0), Sense::hover());
                    k::paint_icon_tile(ui.painter(), tile_r, 9.0, Icon::VideoFile, k::text());
                    ui.add_space(6.0);
                    let st = self.win_assoc_status.clone();
                    ui.vertical(|ui| {
                        ui.label(RichText::new("Explorer Open With & Default").size(14.5).family(k::semibold()).color(k::text()));
                        let summary = if st.total_formats == 0 {
                            "Add GX Player to Explorer Open With & set default icons".to_string()
                        } else if st.active_icon_formats == st.total_formats {
                            format!("Default player & icons active for all {} video formats", st.total_formats)
                        } else if st.registered && st.user_choice_locked > 0 {
                            format!(
                                "In Open With · {} default · {} format(s) can be switched in Default Apps",
                                st.active_icon_formats, st.user_choice_locked
                            )
                        } else if st.registered {
                            format!("In Open With · {} of {} video formats active", st.active_icon_formats, st.total_formats)
                        } else {
                            format!("Register Open With & video icons for {} formats", st.total_formats)
                        };
                        ui.label(RichText::new(summary).size(12.0).color(k::text2()));
                        if let Some(note) = &self.win_assoc_note {
                            ui.label(RichText::new(note).size(11.0).color(k::text3()));
                        }
                    });
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        ui.spacing_mut().item_spacing.x = 6.0;
                        let needs_default = st.user_choice_locked > 0 || !st.registered;
                        if k::pill_button(ui, Some(Icon::Play), "Set as Default", needs_default).clicked() {
                            match crate::win_assoc::apply_video_icons() {
                                Ok(new_st) => {
                                    self.win_assoc_status = new_st;
                                    match crate::win_assoc::open_default_apps_settings() {
                                        Ok(()) => {
                                            let msg = "Opened Windows Default Apps — click 'Set default' for GX Player.".to_string();
                                            self.win_assoc_note = Some(msg.clone());
                                            self.toast(msg);
                                        }
                                        Err(err) => {
                                            self.win_assoc_note = Some(err.clone());
                                            self.toast(err);
                                        }
                                    }
                                }
                                Err(err) => {
                                    self.win_assoc_note = Some(err.clone());
                                    self.toast(err);
                                }
                            }
                        }
                        let apply_lbl = if st.registered { "Refresh" } else { "Apply Icons" };
                        if k::chip(ui, apply_lbl, false).clicked() {
                            match crate::win_assoc::apply_video_icons() {
                                Ok(new_st) => {
                                    self.win_assoc_status = new_st.clone();
                                    let msg = if new_st.user_choice_locked > 0 {
                                        format!(
                                            "Added to Open With ({} active). Click Set as Default for {} locked formats.",
                                            new_st.active_icon_formats, new_st.user_choice_locked
                                        )
                                    } else {
                                        format!("Applied Open With & GX Player icons to {} video formats.", new_st.total_formats)
                                    };
                                    self.win_assoc_note = Some(msg.clone());
                                    self.toast(msg);
                                }
                                Err(err) => {
                                    self.win_assoc_note = Some(err.clone());
                                    self.toast(err);
                                }
                            }
                        }
                        if st.registered && k::chip(ui, "Reset", false).clicked() {
                            match crate::win_assoc::remove_video_icons() {
                                Ok(new_st) => {
                                    self.win_assoc_status = new_st;
                                    let msg = "Removed GX Player Open With & icon registrations.".to_string();
                                    self.win_assoc_note = Some(msg.clone());
                                    self.toast(msg);
                                }
                                Err(err) => {
                                    self.win_assoc_note = Some(err.clone());
                                    self.toast(err);
                                }
                            }
                        }
                    });
                });
                ui.add_space(6.0);
                k::bento_divider(ui);
            }
            ui.horizontal(|ui| {
                let (tile_r, _) = ui.allocate_exact_size(vec2(34.0, 34.0), Sense::hover());
                k::paint_icon_tile(ui.painter(), tile_r, 9.0, Icon::Download, k::text());
                ui.add_space(6.0);
                ui.vertical(|ui| {
                    ui.label(RichText::new("Software Update").size(14.5).family(k::semibold()).color(k::text()));
                    let status = self
                        .update_status
                        .clone()
                        .unwrap_or_else(|| format!("Current: v{}  ·  {}", update::CURRENT_VERSION, self.current_release.release_title));
                    ui.label(RichText::new(status).size(12.0).color(k::text2()));
                    if let Some(first_note) = self.current_release.release_notes.lines().next() {
                        ui.label(RichText::new(k::ellipsize(first_note.trim(), 52)).size(11.0).color(k::text3()));
                    }
                });
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    ui.spacing_mut().item_spacing.x = 6.0;
                    if let Some(info) = &self.update_available {
                        let lbl = format!("Install v{}", info.version_name);
                        if k::pill_button(ui, Some(Icon::Download), &lbl, true).clicked() {
                            self.show_update_dialog = true;
                        }
                        if k::chip(ui, "Current", false).clicked() {
                            self.show_current_update = true;
                        }
                    } else {
                        let lbl = if self.update_checking { "Checking…" } else { "Check" };
                        if k::pill_button(ui, Some(Icon::Refresh), lbl, !self.update_checking).clicked() && !self.update_checking {
                            self.check_for_updates(true);
                        }
                        if k::chip(ui, "Show Update", false).clicked() {
                            self.show_current_update = true;
                        }
                    }
                });
            });
            ui.add_space(6.0);
            k::bento_divider(ui);
            if k::settings_nav_row_colored(
                ui,
                Icon::Info,
                k::text(),
                "About GX Player",
                &format!("v{}  ·  Windows x64", update::CURRENT_VERSION),
            )
            .clicked()
            {
                self.settings_page = SettingsPage::About;
            }
        });
    }

    fn settings_appearance_page(&mut self, ui: &mut Ui) -> bool {
        let mut save = false;
        ui.label(
            RichText::new("THEME & LAYOUT")
                .size(11.5)
                .monospace()
                .color(k::text3()),
        );
        ui.add_space(6.0);
        k::bento_frame().show(ui, |ui| {
            let w = ui.available_width();
            ui.label(RichText::new("Theme").size(13.0).color(k::text2()));
            ui.add_space(6.0);
            let mode_w = ((w - 16.0) / 3.0).floor();
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = 8.0;
                for mode in ThemeMode::ALL {
                    let m_ic = match mode {
                        ThemeMode::System => Icon::Sparkles,
                        ThemeMode::White => Icon::Sun,
                        ThemeMode::Dark => Icon::Moon,
                    };
                    if k::chip_fixed_icon(
                        ui,
                        Some(m_ic),
                        mode.label(),
                        mode_w,
                        self.s.theme_mode == mode,
                        k::pill_fill(),
                    )
                    .clicked()
                    {
                        self.s.theme_mode = mode;
                        save = true;
                    }
                }
            });
            ui.add_space(10.0);
            ui.label(RichText::new("Library Layout").size(13.0).color(k::text2()));
            ui.add_space(6.0);
            let lay_w = ((w - 8.0) * 0.5).floor();
            let cur_vm = self.s.view_mode();
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = 8.0;
                for vm in [VideoViewMode::List, VideoViewMode::Grid] {
                    let vm_ic = match vm {
                        VideoViewMode::List => Icon::List,
                        VideoViewMode::Grid | VideoViewMode::Details | VideoViewMode::Flex => {
                            Icon::Grid
                        }
                    };
                    if k::chip_fixed_icon(
                        ui,
                        Some(vm_ic),
                        vm.label(),
                        lay_w,
                        cur_vm == vm,
                        k::accent(),
                    )
                    .clicked()
                    {
                        self.s.set_view_mode(vm);
                        save = true;
                    }
                }
            });
            ui.add_space(10.0);
            ui.label(
                RichText::new("Display Density")
                    .size(13.0)
                    .color(k::text2()),
            );
            ui.add_space(6.0);
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = 8.0;
                for dm in VideoDisplayMode::ALL {
                    if k::chip_fixed(ui, dm.label(), mode_w, self.s.home_display_mode == dm)
                        .clicked()
                    {
                        self.s.home_display_mode = dm;
                        save = true;
                    }
                }
            });
        });

        ui.add_space(12.0);
        ui.label(
            RichText::new("VISUAL COMFORT")
                .size(11.5)
                .monospace()
                .color(k::text3()),
        );
        ui.add_space(6.0);
        k::bento_frame().show(ui, |ui| {
            save |= k::switch_colored(
                ui,
                &mut self.s.ambient_light,
                "Ambient Edge Lighting",
                Some(Icon::Sparkles),
                k::text(),
            )
            .changed();
            save |= k::switch_colored(
                ui,
                &mut self.s.seek_preview,
                "Timeline Hover Thumbnails",
                Some(Icon::VideoFile),
                k::text(),
            )
            .changed();
            save |= k::switch_colored(
                ui,
                &mut self.s.hq_scaling,
                "High-Quality Lanczos Scaling",
                Some(Icon::Zoom),
                k::text(),
            )
            .changed();
            save |= k::switch_colored(
                ui,
                &mut self.s.reduce_motion,
                "Reduce Motion",
                Some(Icon::Eye),
                k::text(),
            )
            .changed();
            if k::switch_colored(
                ui,
                &mut self.s.reduce_transparency,
                "Reduce Transparency",
                Some(Icon::Eye),
                k::text(),
            )
            .changed()
            {
                k::set_reduce_transparency(ui.ctx(), self.s.reduce_transparency);
                save = true;
            }
            let mut use_legacy = self.s.legacy_engine;
            if k::switch_colored(
                ui,
                &mut use_legacy,
                "Use legacy FFmpeg engine",
                Some(Icon::Tune),
                k::text(),
            )
            .changed()
            {
                self.set_legacy_engine(ui.ctx(), use_legacy);
                save = true;
            }
            save |= k::switch_colored(
                ui,
                &mut self.s.night_filter_enabled,
                "Night Eye-Comfort Filter",
                Some(Icon::Sun),
                k::text(),
            )
            .changed();
            if self.s.night_filter_enabled {
                ui.add_space(6.0);
                let mut pct = (self.s.night_filter_strength * 100.0).round() as f64;
                let lbl = format!("{pct:.0}%");
                if k::gravit_slider_row(
                    ui,
                    egui::Id::new("set-night-warmth"),
                    "Filter Warmth",
                    &lbl,
                    &mut pct,
                    5.0..=65.0,
                    1.0,
                )
                .changed()
                {
                    self.s.night_filter_strength = (pct as f32 / 100.0).clamp(0.05, 0.65);
                    save = true;
                }
            }
        });
        save
    }

    fn settings_playback_page(&mut self, ui: &mut Ui) -> bool {
        let mut save = false;
        ui.label(
            RichText::new("CONTROLS & TIMING")
                .size(11.5)
                .monospace()
                .color(k::text3()),
        );
        ui.add_space(6.0);
        k::bento_frame().show(ui, |ui| {
            ui.horizontal_wrapped(|ui| {
                ui.label(
                    RichText::new("HDR Output")
                        .size(13.5)
                        .family(k::semibold())
                        .color(k::text()),
                );
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    ui.spacing_mut().item_spacing.x = 6.0;
                    for mode in crate::hdr::HdrMode::ALL {
                        let active = self.s.hdr_mode == mode;
                        if k::chip(ui, mode.label(), active).clicked() {
                            self.s.hdr_mode = mode;
                            self.apply_live_video_transform();
                            save = true;
                        }
                    }
                });
            });
            ui.add_space(6.0);
            k::bento_divider(ui);
            ui.add_space(6.0);
            let step_lbl = format!("{:.0} s", self.s.seek_step);
            if k::gravit_slider_row(
                ui,
                egui::Id::new("set-seek-step"),
                "Double-Tap Seek Step",
                &step_lbl,
                &mut self.s.seek_step,
                1.0..=60.0,
                1.0,
            )
            .changed()
            {
                save = true;
            }
            k::bento_divider(ui);
            ui.add_space(6.0);
            let fast_lbl = format!("{:.2}×", self.s.fast_speed);
            if k::gravit_slider_row(
                ui,
                egui::Id::new("set-fast-speed"),
                "Hold-for-Fast Speed",
                &fast_lbl,
                &mut self.s.fast_speed,
                1.25..=m::SPEED_MAX,
                0.25,
            )
            .changed()
            {
                save = true;
            }
            k::bento_divider(ui);
            ui.add_space(6.0);
            let mut idx = self.s.auto_hide_index as f64;
            let hide_lbl = format!(
                "{:.1} s",
                m::auto_hide_ms(self.s.auto_hide_index) as f64 / 1000.0
            );
            if k::gravit_slider_row(
                ui,
                egui::Id::new("set-auto-hide"),
                "Controls Auto-Hide",
                &hide_lbl,
                &mut idx,
                0.0..=m::AUTO_HIDE_MAX_INDEX as f64,
                1.0,
            )
            .changed()
            {
                self.s.auto_hide_index = idx as u32;
                save = true;
            }
        });

        ui.add_space(12.0);
        ui.label(
            RichText::new("BEHAVIOR")
                .size(11.5)
                .monospace()
                .color(k::text3()),
        );
        ui.add_space(6.0);
        k::bento_frame().show(ui, |ui| {
            let w = ui.available_width();
            ui.label(RichText::new("Loop Mode").size(13.0).color(k::text2()));
            ui.add_space(6.0);
            let loop_w = ((w - 16.0) / 3.0).floor();
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = 8.0;
                for l in [LoopMode::Off, LoopMode::One, LoopMode::All] {
                    if k::chip_fixed(ui, l.label(), loop_w, self.s.loop_mode == l).clicked() {
                        self.s.loop_mode = l;
                        save = true;
                    }
                }
            });
            ui.add_space(6.0);
            save |= k::switch(ui, &mut self.s.resume_enabled, "Resume Playback Position").changed();
            save |= k::switch(
                ui,
                &mut self.s.continue_other_device,
                "Continue on Another Device (E2EE)",
            )
            .changed();
            ui.label(
                RichText::new("Syncs resume positions across paired devices through the E2EE mailbox, keyed only by file fingerprint.")
                    .size(11.5)
                    .color(k::text2()),
            );
            save |= k::switch(ui, &mut self.s.shuffle, "Shuffle Playlist").changed();
            save |= k::switch(ui, &mut self.s.show_remaining_time, "Show Remaining Time").changed();
            save |= k::switch(
                ui,
                &mut self.s.sleep_finish_current,
                "Finish Video Before Sleep",
            )
            .changed();
        });

        ui.add_space(12.0);
        ui.label(
            RichText::new("DECODER & NETWORK")
                .size(11.5)
                .monospace()
                .color(k::text3()),
        );
        ui.add_space(6.0);
        k::bento_frame().show(ui, |ui| {
            let w = ui.available_width();
            let hw_w = ((w - 8.0) * 0.5).floor();
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = 8.0;
                for (hw, name) in [(false, "Software (SW)"), (true, "Hardware (HW)")] {
                    if k::chip_fixed(ui, name, hw_w, self.s.hw_decode == hw).clicked()
                        && self.s.hw_decode != hw
                    {
                        self.s.hw_decode = hw;
                        save = true;
                    }
                }
            });
            ui.add_space(10.0);
            ui.label(
                RichText::new("HTTP User-Agent")
                    .size(12.5)
                    .color(k::text2()),
            );
            ui.add_space(6.0);
            let ua_resp = k::text_input_box(
                ui,
                &mut self.s.http_user_agent,
                "GXPlayer/1.0.4 (Windows)",
                ui.available_width(),
            );
            if ua_resp.lost_focus() {
                if self.s.http_user_agent.trim().is_empty() {
                    self.s.http_user_agent = crate::settings::default_user_agent();
                }
                save = true;
            }
        });
        ui.add_space(12.0);
        ui.label(
            RichText::new("OPTIONAL GESTURES")
                .size(11.5)
                .monospace()
                .color(k::text3()),
        );
        ui.add_space(6.0);
        k::bento_frame().show(ui, |ui| {
            let mut speed_on = self.s.gestures & m::bits::SPEED_DRAG != 0;
            if k::switch_colored(
                ui,
                &mut speed_on,
                "Two-finger speed swipe",
                Some(Icon::Speed),
                k::text(),
            )
            .changed()
            {
                if speed_on {
                    self.s.gestures |= m::bits::SPEED_DRAG;
                } else {
                    self.s.gestures &= !m::bits::SPEED_DRAG;
                }
                save = true;
            }
            let mut sub_pinch = self.s.gestures & m::bits::SUBTITLE_ZOOM != 0;
            if k::switch_colored(
                ui,
                &mut sub_pinch,
                "Subtitle pinch / resize",
                Some(Icon::Subs),
                k::text(),
            )
            .changed()
            {
                if sub_pinch {
                    self.s.gestures |= m::bits::SUBTITLE_ZOOM;
                } else {
                    self.s.gestures &= !m::bits::SUBTITLE_ZOOM;
                }
                save = true;
            }
        });
        save
    }

    fn settings_audio_subs_page(&mut self, ui: &mut Ui) -> bool {
        let mut save = false;
        ui.label(
            RichText::new("AUDIO")
                .size(11.5)
                .monospace()
                .color(k::text3()),
        );
        ui.add_space(6.0);
        k::bento_frame().show(ui, |ui| {
            let w = ui.available_width();
            let mut vol = self.s.volume_pct as f64;
            let vol_lbl = format!("{vol:.0}%");
            if k::gravit_slider_row(
                ui,
                egui::Id::new("set-vol-pct"),
                "Default Volume / Boost",
                &vol_lbl,
                &mut vol,
                0.0..=m::VOLUME_MAX_PERCENT as f64,
                1.0,
            )
            .changed()
            {
                self.s.volume_pct = vol as f32;
                save = true;
            }
            save |= k::switch(ui, &mut self.s.eq_enabled, "Equalizer Enabled").changed();
            ui.add_space(6.0);
            ui.label(RichText::new("Stereo Routing").size(13.0).color(k::text2()));
            ui.add_space(6.0);
            let st_w = ((w - 16.0) / 3.0).floor();
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = 8.0;
                let stereo = !self.s.mono_audio && !self.s.reverse_stereo;
                if k::chip_fixed(ui, "Stereo", st_w, stereo).clicked() {
                    self.s.mono_audio = false;
                    self.s.reverse_stereo = false;
                    save = true;
                }
                if k::chip_fixed(ui, "Mono", st_w, self.s.mono_audio).clicked() {
                    self.s.mono_audio = true;
                    self.s.reverse_stereo = false;
                    save = true;
                }
                if k::chip_fixed(
                    ui,
                    "Reverse L/R",
                    st_w,
                    self.s.reverse_stereo && !self.s.mono_audio,
                )
                .clicked()
                {
                    self.s.mono_audio = false;
                    self.s.reverse_stereo = true;
                    save = true;
                }
            });
            ui.add_space(8.0);
            ui.label(
                RichText::new("Default Reverb Room")
                    .size(13.0)
                    .color(k::text2()),
            );
            ui.add_space(6.0);
            ui.horizontal_wrapped(|ui| {
                ui.spacing_mut().item_spacing = vec2(6.0, 6.0);
                for (idx, name) in m::REVERB_PRESETS.iter().enumerate() {
                    if k::chip(ui, name, self.s.reverb_preset as usize == idx).clicked() {
                        self.s.reverb_preset = idx as u8;
                        save = true;
                    }
                }
            });
            ui.add_space(6.0);
            save |= k::switch(ui, &mut self.s.night_mode, "Night Audio Compression").changed();
            save |= k::switch(ui, &mut self.s.dialogue_boost, "Dialogue Presence Boost").changed();
            save |= k::switch(ui, &mut self.s.spatial_audio, "Spatial Soundstage").changed();
            save |= k::switch(ui, &mut self.s.normalize_audio, "Loudness Normalization").changed();
            save |= k::switch(ui, &mut self.s.audio_fade_in, "Fade Sound In on Start").changed();
        });

        ui.add_space(12.0);
        ui.label(
            RichText::new("SUBTITLES")
                .size(11.5)
                .monospace()
                .color(k::text3()),
        );
        ui.add_space(6.0);
        k::bento_frame().show(ui, |ui| {
            let w = ui.available_width();
            let mut sc = self.s.sub_scale as f64;
            let sc_lbl = format!("{:.0} sp", (m::SUB_BASE_SP as f64 * sc).round());
            if k::gravit_slider_row(
                ui,
                egui::Id::new("set-sub-scale"),
                "Text Size",
                &sc_lbl,
                &mut sc,
                m::SUB_SCALE_MIN as f64..=m::SUB_SCALE_MAX as f64,
                0.05,
            )
            .changed()
            {
                self.s.sub_scale = sc as f32;
                save = true;
            }
            k::bento_divider(ui);
            ui.add_space(6.0);
            let mut bot = self.s.sub_bottom as f64;
            let bot_lbl = format!("{bot:.0} pt");
            if k::gravit_slider_row(
                ui,
                egui::Id::new("set-sub-bot"),
                "Bottom Padding",
                &bot_lbl,
                &mut bot,
                -40.0..=300.0,
                2.0,
            )
            .changed()
            {
                self.s.sub_bottom = bot as f32;
                save = true;
            }
            k::bento_divider(ui);
            ui.add_space(6.0);
            let mut brd = self.s.sub_border as f64;
            let brd_lbl = format!(
                "{:.0}%",
                (brd / m::subtitle_border(100.0) as f64 * 100.0).clamp(0.0, 100.0)
            );
            if k::gravit_slider_row(
                ui,
                egui::Id::new("set-sub-border"),
                "Text Shadow",
                &brd_lbl,
                &mut brd,
                m::subtitle_border(0.0) as f64..=m::subtitle_border(100.0) as f64,
                0.05,
            )
            .changed()
            {
                self.s.sub_border = brd as f32;
                save = true;
            }
            ui.add_space(6.0);
            ui.horizontal(|ui| {
                ui.label(RichText::new("Text Color").size(13.5).color(k::text()));
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    for (c, name) in [
                        ([29, 29, 31], "Charcoal"),
                        ([161, 161, 166], "Ash Gray"),
                        ([229, 229, 234], "Silver"),
                        ([255, 255, 255], "Pure White"),
                    ] {
                        let (r, resp) = ui.allocate_exact_size(vec2(26.0, 26.0), Sense::click());
                        if !k::is_dark() {
                            ui.painter().circle_filled(
                                r.center() + vec2(0.0, 0.8),
                                10.6,
                                Color32::from_black_alpha(26),
                            );
                        }
                        ui.painter().circle_filled(
                            r.center(),
                            10.5,
                            Color32::from_rgb(c[0], c[1], c[2]),
                        );
                        if self.s.sub_color == c {
                            ui.painter().circle_stroke(
                                r.center(),
                                13.0,
                                Stroke::new(1.8_f32, k::accent()),
                            );
                        }
                        if resp.on_hover_text(name).clicked() {
                            self.s.sub_color = c;
                            save = true;
                        }
                    }
                });
            });
            ui.add_space(6.0);
            let al_w = ((w - 16.0) / 3.0).floor();
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = 8.0;
                for (v, name) in [(1u8, "Left"), (3, "Center"), (5, "Right")] {
                    if k::chip_fixed(ui, name, al_w, self.s.sub_alignment == v).clicked() {
                        self.s.sub_alignment = v;
                        save = true;
                    }
                }
            });
            ui.add_space(6.0);
            save |= k::switch(ui, &mut self.s.sub_background, "Background Plate").changed();
            save |= k::switch(ui, &mut self.s.sub_fade_out, "Smooth Fade-Out").changed();
            ui.add_space(6.0);
            ui.label(
                RichText::new("Offline AI Subtitles (whisper.cpp)")
                    .size(13.5)
                    .color(k::text()),
            );
            let m_w = ((w - 16.0) / 3.0).floor();
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = 8.0;
                for m in crate::whisper_subtitles::WhisperModelSize::ALL {
                    let lbl = m.picker_label();
                    if k::chip_fixed(ui, &lbl, m_w, self.s.whisper_model == m).clicked() {
                        self.s.whisper_model = m;
                        save = true;
                    }
                }
            });
            save |= k::switch(
                ui,
                &mut self.s.whisper_translate_english,
                "Translate AI subtitles to English",
            )
            .changed();
        });
        save
    }

    fn settings_gestures_page(&mut self, ui: &mut Ui) -> bool {
        let mut save = false;
        let groups: [(&str, &[u32]); 3] = [
            (
                "NAVIGATION & TOUCH",
                &[
                    m::bits::SEEK,
                    m::bits::BRIGHTNESS,
                    m::bits::VOLUME,
                    m::bits::DOUBLE_TAP_SEEK,
                    m::bits::DOUBLE_TAP_PLAY,
                ],
            ),
            (
                "SPEED & ZOOM",
                &[
                    m::bits::LONG_PRESS_FAST,
                    m::bits::SPEED_DRAG,
                    m::bits::ZOOM_AND_PAN,
                    m::bits::PINCH_ZOOM,
                    m::bits::PAN,
                    m::bits::DOUBLE_TAP_ZOOM,
                ],
            ),
            (
                "SUBTITLE GESTURES",
                &[
                    m::bits::SUBTITLE_SCROLL,
                    m::bits::SUBTITLE_ZOOM,
                    m::bits::SUBTITLE_MOVE,
                ],
            ),
        ];

        for (title, bits_list) in groups {
            ui.label(
                RichText::new(title)
                    .size(11.5)
                    .monospace()
                    .color(k::text3()),
            );
            ui.add_space(6.0);
            k::bento_frame().show(ui, |ui| {
                for &bit in bits_list {
                    if let Some((_, name, how)) = m::GESTURES.iter().find(|(b, _, _)| *b == bit) {
                        let mut on = self.s.gestures & bit != 0;
                        if k::switch(ui, &mut on, name).on_hover_text(*how).changed() {
                            if on {
                                self.s.gestures |= bit;
                            } else {
                                self.s.gestures &= !bit;
                            }
                            save = true;
                        }
                    }
                }
            });
            ui.add_space(10.0);
        }

        if k::pill_button(
            ui,
            None,
            "Restore Default Gestures",
            self.s.gestures == m::DEFAULT_GESTURES,
        )
        .clicked()
        {
            self.s.gestures = m::DEFAULT_GESTURES;
            save = true;
        }
        save
    }

    fn settings_storage_page(&mut self, ui: &mut Ui) -> bool {
        let mut save = false;
        ui.label(
            RichText::new("BROWSING")
                .size(11.5)
                .monospace()
                .color(k::text3()),
        );
        ui.add_space(6.0);
        k::bento_frame().show(ui, |ui| {
            save |= k::switch(ui, &mut self.s.home_folders_first, "Show Folders First").changed();
            if k::switch(
                ui,
                &mut self.s.show_hidden,
                "Show Hidden Media & Dot-Folders",
            )
            .changed()
            {
                save = true;
                self.rescan();
            }
            let mut all_drives = !self.s.scan_custom_only;
            if k::switch(ui, &mut all_drives, "Scan All Mounted Drives").changed() {
                self.s.scan_custom_only = !all_drives;
                save = true;
                self.rescan();
            }
        });

        k::bento_frame().show(ui, |ui| {
            save |= k::switch(
                ui,
                &mut self.s.recycle_bin_enabled,
                "Move Deleted Videos to Recycle Bin (30-day recovery)",
            )
            .changed();
            k::bento_divider(ui);
            ui.horizontal(|ui| {
                ui.vertical(|ui| {
                    ui.label(
                        RichText::new("Recycle Bin")
                            .size(13.5)
                            .family(k::semibold())
                            .color(k::text()),
                    );
                    ui.label(
                        RichText::new(format!(
                            "{} item(s) · {} recoverable",
                            self.recycle_bin_entries.len(),
                            k::fmt_size(crate::recycle_bin::total_bin_size(
                                &self.recycle_bin_entries
                            ))
                        ))
                        .size(11.5)
                        .color(k::text3()),
                    );
                });
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    if k::chip(ui, "Open Recycle Bin", false).clicked() {
                        self.refresh_recycle_bin();
                        self.switch_home_view(HomeViewTab::RecycleBin);
                    }
                });
            });
        });

        if !self.s.excluded_folders.is_empty() {
            ui.add_space(8.0);
            k::bento_frame().show(ui, |ui| {
                ui.label(
                    RichText::new("Excluded Folders")
                        .size(13.5)
                        .family(k::semibold())
                        .color(k::text()),
                );
                let mut unexclude: Option<PathBuf> = None;
                for ex in &self.s.excluded_folders {
                    ui.horizontal(|ui| {
                        ui.label(
                            RichText::new(ex.display().to_string())
                                .size(11.5)
                                .color(k::text2()),
                        );
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            if k::chip(ui, "Restore", false).clicked() {
                                unexclude = Some(ex.clone());
                            }
                        });
                    });
                }
                if let Some(p) = unexclude {
                    self.s.excluded_folders.retain(|x| x != &p);
                    save = true;
                }
            });
        }

        k::bento_frame().show(ui, |ui| {
            ui.horizontal(|ui| {
                ui.vertical(|ui| {
                    ui.label(
                        RichText::new("Private folder")
                            .size(13.5)
                            .family(k::semibold())
                            .color(k::text()),
                    );
                    ui.label(
                        RichText::new(
                            "Hidden videos stored privately with encrypted thumbnails behind Windows Hello",
                        )
                        .size(11.5)
                        .color(k::text3()),
                    );
                });
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    if k::chip(ui, "Open Private folder", true).clicked() {
                        self.switch_home_view(HomeViewTab::PrivateVault);
                        self.request_unlock_private_vault(ui.ctx());
                    }
                });
            });
        });

        ui.add_space(12.0);
        let drives = self.drive_summaries();
        ui.label(
            RichText::new(format!("{} VIDEOS INDEXED", self.items.len()))
                .size(11.5)
                .monospace()
                .color(k::text3()),
        );
        ui.add_space(6.0);
        k::bento_frame().show(ui, |ui| {
            for d in &drives {
                ui.horizontal(|ui| {
                    ui.label(
                        RichText::new(&d.label)
                            .size(13.5)
                            .family(k::semibold())
                            .color(k::text()),
                    );
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        ui.label(
                            RichText::new(format!(
                                "{} videos  ·  {}",
                                d.video_count,
                                k::fmt_size(d.total_size)
                            ))
                            .size(12.0)
                            .monospace()
                            .color(k::text2()),
                        );
                    });
                });
                ui.add_space(6.0);
            }
            if !drives.is_empty() {
                k::bento_divider(ui);
                ui.add_space(6.0);
            }
            ui.horizontal(|ui| {
                ui.vertical(|ui| {
                    ui.label(RichText::new("Recent Streams").size(13.5).color(k::text()));
                    ui.label(
                        RichText::new(format!("{} saved", self.s.recent_streams.len()))
                            .size(12.0)
                            .color(k::text2()),
                    );
                });
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    if !self.s.recent_streams.is_empty() && k::chip(ui, "Clear", false).clicked() {
                        self.s.recent_streams.clear();
                        save = true;
                    }
                });
            });
        });

        ui.add_space(12.0);
        if k::pill_button(ui, Some(Icon::Refresh), "Rescan Device Storage", true).clicked() {
            self.rescan();
            self.toast("Rescanning device storage…".into());
        }
        save
    }

    fn settings_privacy_page(&mut self, ui: &mut Ui) -> bool {
        let mut save = self.watch_together_settings_cards(ui);
        if DesktopJamController::is_configured() {
            ui.add_space(12.0);
            ui.horizontal_wrapped(|ui| {
                ui.spacing_mut().item_spacing = vec2(8.0, 6.0);
                if k::pill_button(ui, Some(Icon::Groups), "Open Watch Together Page", true)
                    .clicked()
                {
                    self.s.home_view = HomeViewTab::WatchTogether;
                    self.show_home_jam_sheet = false;
                    save = true;
                }
                if k::pill_button(ui, Some(Icon::Link), "Open Quick Popup", false).clicked() {
                    self.show_home_jam_sheet = true;
                }
            });
        }
        save
    }

    fn settings_about_page(&mut self, ui: &mut Ui) {
        ui.label(
            RichText::new("GX PLAYER")
                .size(11.5)
                .monospace()
                .color(k::text3()),
        );
        ui.add_space(6.0);
        k::bento_frame().show(ui, |ui| {
            let rows = [
                (
                    "Version",
                    format!("v{} (Windows x64)", update::CURRENT_VERSION),
                ),
                (
                    "Media Engine",
                    "libmpv 2.x + Hardware Decode (FFmpeg legacy optional)".into(),
                ),
                (
                    "Audio DSP",
                    "5-Band EQ · Bass · Spatial · Reverb · 200% Gain".into(),
                ),
                (
                    "Subtitles",
                    "SRT, VTT, ASS/SSA, SUB, SMI, MPL2, TMPlayer".into(),
                ),
                (
                    "OTA Channel",
                    format!(
                        "GitHub Releases ({}/{})",
                        update::GITHUB_OWNER,
                        update::GITHUB_REPO
                    ),
                ),
            ];
            egui::Grid::new("about-grid")
                .num_columns(2)
                .spacing([20.0, 10.0])
                .show(ui, |ui| {
                    for (label, value) in rows {
                        ui.label(RichText::new(label).size(13.0).color(k::text2()));
                        ui.label(RichText::new(value).size(13.0).monospace().color(k::text()));
                        ui.end_row();
                    }
                });
        });
    }

    pub(crate) fn home_update_modal_ui(&mut self, ctx: &egui::Context) {
        let showing_ota = self.show_update_dialog && self.update_available.is_some();
        let showing_current = !showing_ota && self.show_current_update;
        if !showing_ota && !showing_current {
            if self.show_update_dialog && self.update_available.is_none() {
                self.show_update_dialog = false;
            }
            return;
        }
        let info = if showing_ota {
            self.update_available.clone().unwrap()
        } else {
            self.current_release.clone()
        };
        let dismiss_blocked = showing_ota && (self.update_downloading || info.mandatory);
        if !dismiss_blocked && ctx.input(|i| i.key_pressed(egui::Key::Escape)) {
            self.show_update_dialog = false;
            self.show_current_update = false;
            return;
        }
        let scr = ctx.content_rect();
        let modal_w = (scr.width() - 28.0).clamp(290.0, 468.0);
        let modal_h = (scr.height() - 40.0).clamp(310.0, 404.0);
        egui::Window::new("Software Update")
            .title_bar(false)
            .collapsible(false)
            .resizable(false)
            .order(egui::Order::Foreground)
            .anchor(Align2::CENTER_CENTER, vec2(0.0, 0.0))
            .fixed_size(vec2(modal_w, modal_h))
            .frame(
                egui::Frame::new()
                    .fill(k::sheet())
                    .stroke(Stroke::NONE)
                    .corner_radius(18.0)
                    .inner_margin(egui::Margin::same(20))
                    .shadow(k::soft_shadow()),
            )
            .show(ctx, |ui| {
                let eyebrow = if showing_current {
                    "GX PLAYER  ·  CURRENT UPDATE"
                } else if info.mandatory {
                    "GX PLAYER  ·  MANDATORY UPDATE"
                } else {
                    "GX PLAYER  ·  UPDATE AVAILABLE"
                };
                ui.horizontal(|ui| {
                    let (tile_r, _) = ui.allocate_exact_size(vec2(40.0, 40.0), Sense::hover());
                    k::paint_icon_tile(
                        ui.painter(),
                        tile_r,
                        10.0,
                        if showing_current {
                            Icon::Sparkles
                        } else {
                            Icon::Download
                        },
                        k::text(),
                    );
                    ui.add_space(6.0);
                    ui.vertical(|ui| {
                        ui.label(
                            RichText::new(eyebrow)
                                .size(10.5)
                                .monospace()
                                .color(k::text3()),
                        );
                        ui.label(
                            RichText::new(&info.release_title)
                                .size(19.0)
                                .family(k::semibold())
                                .color(k::text()),
                        );
                    });
                });
                ui.add_space(6.0);
                let mut meta = if showing_current {
                    format!("Installed v{}  ·  Windows Desktop", update::CURRENT_VERSION)
                } else {
                    format!(
                        "Version {} (from v{})",
                        info.version_name,
                        update::CURRENT_VERSION
                    )
                };
                if !info.published_at.is_empty() {
                    let date_short = info
                        .published_at
                        .split('T')
                        .next()
                        .unwrap_or(&info.published_at);
                    meta.push_str(&format!("  ·  {date_short}"));
                }
                if info.exe_size > 0 && showing_ota {
                    meta.push_str(&format!(
                        "  ·  {:.1} MB",
                        info.exe_size as f64 / (1024.0 * 1024.0)
                    ));
                }
                ui.label(RichText::new(meta).size(12.0).monospace().color(k::text2()));
                ui.add_space(10.0);
                k::bento_frame().show(ui, |ui| {
                    ui.horizontal(|ui| {
                        ui.label(
                            RichText::new("What's new")
                                .size(13.5)
                                .family(k::semibold())
                                .color(k::text()),
                        );
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            if let Some(status) = &self.update_status {
                                ui.label(
                                    RichText::new(status)
                                        .size(11.0)
                                        .monospace()
                                        .color(k::text3()),
                                );
                            }
                        });
                    });
                    ui.add_space(6.0);
                    egui::ScrollArea::vertical()
                        .id_salt("ota-notes")
                        .max_height(132.0)
                        .show(ui, |ui| {
                            ui.label(
                                RichText::new(&info.release_notes)
                                    .size(13.0)
                                    .color(k::text2()),
                            );
                        });
                });
                ui.add_space(12.0);
                if showing_ota && self.update_downloading {
                    let (bar, _) =
                        ui.allocate_exact_size(vec2(ui.available_width(), 6.0), Sense::hover());
                    ui.painter().rect_filled(bar, 3.0, k::track_neutral());
                    let filled = Rect::from_min_size(
                        bar.min,
                        vec2(
                            bar.width() * self.update_progress.clamp(0.0, 1.0),
                            bar.height(),
                        ),
                    );
                    ui.painter().rect_filled(filled, 3.0, k::pill_fill());
                    ui.add_space(6.0);
                    ui.horizontal(|ui| {
                        let status_lbl = if self.update_progress >= 0.99 {
                            "Preparing installer…"
                        } else {
                            "Downloading update…"
                        };
                        ui.label(RichText::new(status_lbl).size(12.0).color(k::text2()));
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            ui.label(
                                RichText::new(format!("{:.0}%", self.update_progress * 100.0))
                                    .size(12.0)
                                    .monospace()
                                    .color(k::text2()),
                            );
                        });
                    });
                } else if showing_current {
                    ui.horizontal_wrapped(|ui| {
                        ui.spacing_mut().item_spacing = vec2(8.0, 6.0);
                        let chk_lbl = if self.update_checking {
                            "Checking…"
                        } else {
                            "Check for Updates"
                        };
                        if k::chip_icon(ui, Icon::Refresh, chk_lbl, false, k::text()).clicked()
                            && !self.update_checking
                        {
                            self.check_for_updates(true);
                        }
                        let page = format!(
                            "https://github.com/{}/{}/releases/tag/v{}",
                            update::GITHUB_OWNER,
                            update::GITHUB_REPO,
                            info.version_name
                        );
                        if k::chip(ui, "Release Page", false).clicked() {
                            let _ = update::open_release_in_browser(&page);
                        }
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            if k::pill_button(ui, None, "Done", true).clicked() {
                                self.show_current_update = false;
                            }
                        });
                    });
                } else {
                    if let Some(err) = &self.update_error {
                        ui.label(RichText::new(err).size(12.0).color(k::text()));
                        ui.add_space(6.0);
                    }
                    ui.horizontal_wrapped(|ui| {
                        ui.spacing_mut().item_spacing = vec2(8.0, 6.0);
                        let cta = if self.update_error.is_some() && info.has_direct_exe {
                            "Retry Update"
                        } else if info.has_direct_exe {
                            "Update & Relaunch"
                        } else {
                            "Open GitHub Release"
                        };
                        if k::pill_button(ui, None, cta, true).clicked() {
                            self.start_update_download();
                        }
                        if info.has_direct_exe && (self.update_error.is_some() || !dismiss_blocked)
                        {
                            let page = format!(
                                "https://github.com/{}/{}/releases/tag/v{}",
                                update::GITHUB_OWNER,
                                update::GITHUB_REPO,
                                info.version_name
                            );
                            if k::chip(ui, "Download in Browser", false).clicked() {
                                let _ = update::open_release_in_browser(&page);
                            }
                        }
                        if !dismiss_blocked {
                            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                if k::chip(ui, "Not now", false).clicked() {
                                    self.show_update_dialog = false;
                                }
                            });
                        }
                    });
                }
            });
    }
}

impl PlayerApp {
    fn spotlight_item_index(&self) -> Option<usize> {
        if self.items.is_empty() {
            return None;
        }
        (0..self.items.len())
            .find(|&i| {
                self.s
                    .resume
                    .get(&self.items[i].key)
                    .copied()
                    .unwrap_or(0.0)
                    > 1.0
            })
            .or_else(|| {
                (0..self.items.len()).max_by(|&a, &b| {
                    self.items[a]
                        .modified
                        .cmp(&self.items[b].modified)
                        .then_with(|| media::natural_cmp(&self.items[b].key, &self.items[a].key))
                })
            })
    }
}

#[derive(Clone, Copy, PartialEq, Eq)]
enum CurrentShowAction {
    None,
    Resume,
    OpenPlayer,
    ShowUpdate,
}

#[derive(Clone, Copy, PartialEq, Eq)]
enum SpotlightAction {
    None,
    Resume,
    Stream,
    Demo,
    ShowUpdate,
}

fn res_badge_colors(_label: &str) -> (Color32, Color32) {
    (k::card_hi(), k::text())
}

#[allow(clippy::too_many_arguments)]
fn home_current_show_banner(
    ui: &mut Ui,
    content_w: f32,
    title: &str,
    is_demo: bool,
    playing: bool,
    res: Option<&str>,
    dur: f64,
    pos: f64,
    progress: f32,
    thumb: Option<&TextureHandle>,
) -> CurrentShowAction {
    let mut act = CurrentShowAction::None;
    let compact = content_w < 640.0;
    let pad_x = if compact { 14 } else { 22 };
    let pad_y = if compact { 14 } else { 18 };
    let inner_w = (content_w - pad_x as f32 * 2.0).max(200.0);
    let stage_w = if compact {
        116.0
    } else {
        (inner_w * 0.42).clamp(240.0, 320.0)
    };
    let stage_h = if compact {
        68.0
    } else {
        (stage_w * 9.0 / 16.0).clamp(136.0, 180.0)
    };
    egui::Frame::new()
        .fill(k::card())
        .stroke(Stroke::NONE)
        .corner_radius(16.0)
        .inner_margin(egui::Margin::symmetric(pad_x, pad_y))
        .shadow(k::card_shadow())
        .show(ui, |ui| {
            ui.set_width(inner_w);
            let paint_stage = |ui: &mut Ui| {
                let (th_rect, th_resp) =
                    ui.allocate_exact_size(vec2(stage_w, stage_h), Sense::click());
                k::paint_rounded_thumb(ui, th_rect, 12.0, thumb, if compact { 20.0 } else { 32.0 });
                let p = ui.painter();
                if thumb.is_some() && progress > 0.0 {
                    let scrim = Rect::from_min_max(
                        pos2(th_rect.left(), th_rect.bottom() - 28.0),
                        th_rect.max,
                    );
                    k::paint_vertical_scrim(p, scrim, false, 140);
                }
                let hov = k::spring_bool(
                    ui.ctx(),
                    th_resp.id.with("cshov"),
                    th_resp.hovered(),
                    0.14,
                    1.0,
                    false,
                );
                let play_r = if compact { 15.0 } else { 20.0 } + 2.0 * hov;
                p.circle_filled(
                    th_rect.center(),
                    play_r,
                    Color32::from_black_alpha((165.0 + 45.0 * hov) as u8),
                );
                k::paint_icon(
                    p,
                    Icon::Play,
                    Rect::from_center_size(
                        th_rect.center() + vec2(1.0, 0.0),
                        vec2(
                            if compact { 11.0 } else { 15.0 },
                            if compact { 11.0 } else { 15.0 },
                        ),
                    ),
                    Color32::WHITE,
                );
                if progress > 0.0 {
                    let track = Rect::from_min_size(
                        pos2(th_rect.left() + 8.0, th_rect.bottom() - 8.0),
                        vec2((th_rect.width() - 16.0).max(20.0), 3.0),
                    );
                    p.rect_filled(track, 1.5, Color32::from_black_alpha(145));
                    let fill = Rect::from_min_size(
                        track.min,
                        vec2(track.width() * progress.clamp(0.05, 1.0), 3.0),
                    );
                    p.rect_filled(fill, 1.5, Color32::WHITE);
                }
                th_resp.clicked()
            };

            let left_w = (inner_w - stage_w - if compact { 14.0 } else { 24.0 }).max(160.0);
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = if compact { 14.0 } else { 24.0 };
                if compact && paint_stage(ui) {
                    act = CurrentShowAction::Resume;
                }
                ui.allocate_ui_with_layout(
                    vec2(left_w, if compact { stage_h } else { stage_h.max(138.0) }),
                    Layout::top_down(Align::LEFT),
                    |ui| {
                        ui.horizontal(|ui| {
                            ui.spacing_mut().item_spacing.x = 6.0;
                            let state = if playing {
                                "PLAYING"
                            } else if is_demo {
                                "DEMO REEL"
                            } else {
                                "PAUSED"
                            };
                            ui.label(
                                RichText::new(format!("CURRENT SHOW  ·  {state}"))
                                    .size(10.5)
                                    .family(k::semibold())
                                    .color(k::text3()),
                            );
                            if let Some(r_lbl) = res {
                                let (bg, fg) = res_badge_colors(r_lbl);
                                let (br, _) =
                                    ui.allocate_exact_size(vec2(46.0, 18.0), Sense::hover());
                                k::paint_badge_pill(
                                    ui.painter(),
                                    br.left_center(),
                                    Align2::LEFT_CENTER,
                                    r_lbl,
                                    bg,
                                    fg,
                                    None,
                                );
                            }
                        });
                        ui.add_space(if compact { 2.0 } else { 6.0 });
                        let max_chars =
                            (left_w / if compact { 8.4 } else { 11.2 }).max(16.0) as usize;
                        ui.label(
                            RichText::new(k::ellipsize(title, max_chars))
                                .size(if compact { 16.5 } else { 23.0 })
                                .family(k::semibold())
                                .color(k::text()),
                        );
                        ui.add_space(2.0);
                        let meta = if dur > 0.0 {
                            let left = (dur - pos).max(0.0);
                            format!(
                                "{} / {}  ·  {} remaining",
                                k::fmt_time(pos),
                                k::fmt_time(dur),
                                k::fmt_time(left)
                            )
                        } else {
                            "Ready in Cinema Player".to_string()
                        };
                        ui.label(RichText::new(meta).size(12.5).color(k::text2()));
                        ui.add_space(if compact { 8.0 } else { 14.0 });
                        ui.horizontal_wrapped(|ui| {
                            ui.spacing_mut().item_spacing = vec2(10.0, 6.0);
                            if k::pill_button(ui, Some(Icon::Play), "Resume Show", true).clicked() {
                                act = CurrentShowAction::Resume;
                            }
                            if !compact
                                && k::pill_button(ui, Some(Icon::Fullscreen), "Open Player", false)
                                    .clicked()
                            {
                                act = CurrentShowAction::OpenPlayer;
                            }
                        });
                    },
                );
                if !compact && paint_stage(ui) {
                    act = CurrentShowAction::Resume;
                }
            });
        });
    act
}

#[allow(clippy::too_many_arguments)]
fn home_spotlight_banner(
    ui: &mut Ui,
    content_w: f32,
    title: &str,
    folder_name: &str,
    res: Option<&str>,
    dur: f64,
    pos: f64,
    progress: f32,
    thumb: Option<&TextureHandle>,
) -> SpotlightAction {
    let mut act = SpotlightAction::None;
    let compact = content_w < 640.0;
    let pad_x = if compact { 14 } else { 22 };
    let pad_y = if compact { 14 } else { 18 };
    let inner_w = (content_w - pad_x as f32 * 2.0).max(200.0);
    let stage_w = if compact {
        116.0
    } else {
        (inner_w * 0.42).clamp(240.0, 320.0)
    };
    let stage_h = if compact {
        68.0
    } else {
        (stage_w * 9.0 / 16.0).clamp(136.0, 180.0)
    };
    egui::Frame::new()
        .fill(k::card())
        .stroke(Stroke::NONE)
        .corner_radius(16.0)
        .inner_margin(egui::Margin::symmetric(pad_x, pad_y))
        .shadow(k::card_shadow())
        .show(ui, |ui| {
            ui.set_width(inner_w);
            let paint_stage = |ui: &mut Ui| {
                let (th_rect, th_resp) =
                    ui.allocate_exact_size(vec2(stage_w, stage_h), Sense::click());
                k::paint_rounded_thumb(ui, th_rect, 12.0, thumb, if compact { 20.0 } else { 32.0 });
                let p = ui.painter();
                if thumb.is_some() && progress > 0.0 {
                    let scrim = Rect::from_min_max(
                        pos2(th_rect.left(), th_rect.bottom() - 28.0),
                        th_rect.max,
                    );
                    k::paint_vertical_scrim(p, scrim, false, 140);
                }
                let hov = k::spring_bool(
                    ui.ctx(),
                    th_resp.id.with("sphov"),
                    th_resp.hovered(),
                    0.14,
                    1.0,
                    false,
                );
                let play_r = if compact { 15.0 } else { 20.0 } + 2.0 * hov;
                p.circle_filled(
                    th_rect.center(),
                    play_r,
                    Color32::from_black_alpha((165.0 + 45.0 * hov) as u8),
                );
                k::paint_icon(
                    p,
                    Icon::Play,
                    Rect::from_center_size(
                        th_rect.center() + vec2(1.0, 0.0),
                        vec2(
                            if compact { 11.0 } else { 15.0 },
                            if compact { 11.0 } else { 15.0 },
                        ),
                    ),
                    Color32::WHITE,
                );
                if progress > 0.0 {
                    let track = Rect::from_min_size(
                        pos2(th_rect.left() + 8.0, th_rect.bottom() - 8.0),
                        vec2((th_rect.width() - 16.0).max(20.0), 3.0),
                    );
                    p.rect_filled(track, 1.5, Color32::from_black_alpha(145));
                    let fill = Rect::from_min_size(
                        track.min,
                        vec2(track.width() * progress.clamp(0.05, 1.0), 3.0),
                    );
                    p.rect_filled(fill, 1.5, Color32::WHITE);
                }
                th_resp.clicked()
            };

            let left_w = (inner_w - stage_w - if compact { 14.0 } else { 24.0 }).max(160.0);
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = if compact { 14.0 } else { 24.0 };
                if compact && paint_stage(ui) {
                    act = SpotlightAction::Resume;
                }
                ui.allocate_ui_with_layout(
                    vec2(left_w, if compact { stage_h } else { stage_h.max(138.0) }),
                    Layout::top_down(Align::LEFT),
                    |ui| {
                        ui.horizontal(|ui| {
                            ui.spacing_mut().item_spacing.x = 6.0;
                            let eyebrow = if progress > 0.0 {
                                "CONTINUE WATCHING"
                            } else {
                                "FEATURED IN LIBRARY"
                            };
                            ui.label(
                                RichText::new(eyebrow)
                                    .size(10.5)
                                    .family(k::semibold())
                                    .color(k::text3()),
                            );
                            if let Some(r_lbl) = res {
                                let (bg, fg) = res_badge_colors(r_lbl);
                                let (br, _) =
                                    ui.allocate_exact_size(vec2(46.0, 18.0), Sense::hover());
                                k::paint_badge_pill(
                                    ui.painter(),
                                    br.left_center(),
                                    Align2::LEFT_CENTER,
                                    r_lbl,
                                    bg,
                                    fg,
                                    None,
                                );
                            }
                        });
                        ui.add_space(if compact { 2.0 } else { 6.0 });
                        let max_chars =
                            (left_w / if compact { 8.4 } else { 11.2 }).max(16.0) as usize;
                        ui.label(
                            RichText::new(k::ellipsize(title, max_chars))
                                .size(if compact { 16.0 } else { 23.0 })
                                .family(k::semibold())
                                .color(k::text()),
                        );
                        ui.add_space(2.0);
                        let meta = if progress > 0.0 && dur > 0.0 {
                            let left = (dur - pos).max(0.0);
                            format!(
                                "{} / {}  ·  {} left  ·  {}",
                                k::fmt_time(pos),
                                k::fmt_time(dur),
                                k::fmt_time(left),
                                folder_name
                            )
                        } else if dur > 0.0 {
                            format!("{}  ·  {}", k::fmt_time(dur), folder_name)
                        } else {
                            folder_name.to_string()
                        };
                        ui.label(RichText::new(meta).size(12.5).color(k::text2()));
                        ui.add_space(if compact { 8.0 } else { 14.0 });
                        ui.horizontal_wrapped(|ui| {
                            ui.spacing_mut().item_spacing = vec2(10.0, 6.0);
                            let cta_lbl = if progress > 0.0 { "Resume" } else { "Play Now" };
                            if k::pill_button(ui, Some(Icon::Play), cta_lbl, true).clicked() {
                                act = SpotlightAction::Resume;
                            }
                            if !compact
                                && k::pill_button(ui, Some(Icon::Sparkles), "Demo Reel", false)
                                    .clicked()
                            {
                                act = SpotlightAction::Demo;
                            }
                            if !compact
                                && k::pill_button(ui, Some(Icon::Link), "Stream URL", false)
                                    .clicked()
                            {
                                act = SpotlightAction::Stream;
                            }
                        });
                    },
                );
                if !compact && paint_stage(ui) {
                    act = SpotlightAction::Resume;
                }
            });
        });
    act
}

fn home_scanning_banner(ui: &mut Ui, content_w: f32) -> SpotlightAction {
    let mut act = SpotlightAction::None;
    egui::Frame::new()
        .fill(k::card())
        .stroke(Stroke::NONE)
        .corner_radius(16.0)
        .inner_margin(egui::Margin::symmetric(22, 18))
        .shadow(k::card_shadow())
        .show(ui, |ui| {
            ui.set_width((content_w - 44.0).max(200.0));
            ui.horizontal(|ui| {
                let (badge_r, _) = ui.allocate_exact_size(vec2(52.0, 52.0), Sense::hover());
                k::paint_brand_badge(ui.painter(), badge_r);
                ui.add_space(16.0);
                ui.vertical(|ui| {
                    ui.label(RichText::new("GX PLAYER  ·  SCANNING").size(10.5).family(k::semibold()).color(k::text3()));
                    ui.add_space(2.0);
                    ui.label(RichText::new("Indexing your drives & folders…").size(22.0).family(k::semibold()).color(k::text()));
                    ui.label(RichText::new("Discovering local videos across mounted drives. You can also open a file, demo, or stream immediately.").size(12.5).color(k::text2()));
                    ui.add_space(12.0);
                    ui.horizontal_wrapped(|ui| {
                        ui.spacing_mut().item_spacing = vec2(10.0, 6.0);
                        if k::pill_button(ui, Some(Icon::Folder), "Open File", true).clicked() {
                            act = SpotlightAction::Resume;
                        }
                        if k::pill_button(ui, Some(Icon::Sparkles), "Demo Reel", false).clicked() {
                            act = SpotlightAction::Demo;
                        }
                        if k::pill_button(ui, Some(Icon::Link), "Stream URL", false).clicked() {
                            act = SpotlightAction::Stream;
                        }
                    });
                });
            });
        });
    act
}

fn home_welcome_banner(ui: &mut Ui, content_w: f32) -> SpotlightAction {
    let mut act = SpotlightAction::None;
    egui::Frame::new()
        .fill(k::card())
        .stroke(Stroke::NONE)
        .corner_radius(16.0)
        .inner_margin(egui::Margin::symmetric(22, 18))
        .shadow(k::card_shadow())
        .show(ui, |ui| {
            ui.set_width((content_w - 44.0).max(200.0));
            ui.horizontal(|ui| {
                let (badge_r, _) = ui.allocate_exact_size(vec2(52.0, 52.0), Sense::hover());
                k::paint_brand_badge(ui.painter(), badge_r);
                ui.add_space(16.0);
                ui.vertical(|ui| {
                    ui.label(RichText::new("GX PLAYER").size(10.5).family(k::semibold()).color(k::text3()));
                    ui.add_space(2.0);
                    ui.label(RichText::new("Drop videos here or start watching").size(22.0).family(k::semibold()).color(k::text()));
                    ui.label(RichText::new("Supports local folders, 4K HDR playback, 5-band EQ, subtitles, and Watch Together.").size(12.5).color(k::text2()));
                    ui.add_space(12.0);
                    ui.horizontal_wrapped(|ui| {
                        ui.spacing_mut().item_spacing = vec2(10.0, 6.0);
                        if k::pill_button(ui, Some(Icon::Folder), "Open File", true).clicked() {
                            act = SpotlightAction::Resume;
                        }
                        if k::pill_button(ui, Some(Icon::Sparkles), "Demo Reel", false).clicked() {
                            act = SpotlightAction::Demo;
                        }
                        if k::pill_button(ui, Some(Icon::Link), "Stream URL", false).clicked() {
                            act = SpotlightAction::Stream;
                        }
                    });
                });
            });
        });
    act
}

#[allow(clippy::too_many_arguments)]
fn render_subfolders_block(
    ui: &mut Ui,
    subfolders: &[ExplorerSubfolder],
    grid: bool,
    content_w: f32,
    showcase: bool,
    selection_mode: bool,
    selected_folders: &std::collections::BTreeSet<PathBuf>,
    next_sub: &mut Option<PathBuf>,
    folder_action_to_run: &mut Option<FolderAction>,
) {
    k::section(ui, &format!("FOLDERS ({})", subfolders.len()));
    if grid {
        let gap = 12.0;
        let cols = grid_cols(content_w, 220.0, gap, 4);
        let card_w = ((content_w - gap * (cols - 1) as f32) / cols as f32).floor();
        for chunk in subfolders.chunks(cols) {
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = gap;
                for sf in chunk {
                    let meta = format!(
                        "{} folder{}  ·  {} video{}",
                        sf.sub_folder_count,
                        if sf.sub_folder_count == 1 { "" } else { "s" },
                        sf.video_count,
                        if sf.video_count == 1 { "" } else { "s" }
                    );
                    let is_sel = selected_folders.contains(&sf.path);
                    let resp = ui
                        .push_id(&sf.path, |ui| {
                            folder_grid_card_selectable(
                                ui,
                                card_w,
                                &sf.name,
                                &meta,
                                &k::fmt_size(sf.total_size),
                                sf.has_new,
                                is_sel,
                                selection_mode,
                            )
                        })
                        .inner;
                    attach_folder_context_menu(
                        &resp,
                        &sf.path,
                        is_sel,
                        sf.path.join(".nomedia").exists(),
                        folder_action_to_run,
                    );
                    if resp.clicked() {
                        *next_sub = Some(sf.path.clone());
                    }
                }
            });
            ui.add_space(10.0);
        }
    } else {
        for sf in subfolders {
            let meta = format!(
                "{} video{}  ·  {}",
                sf.video_count,
                if sf.video_count == 1 { "" } else { "s" },
                k::fmt_size(sf.total_size)
            );
            let hint = if sf.sub_folder_count > 1 {
                format!("Contains {} nested folders", sf.sub_folder_count)
            } else if showcase {
                "Studio Library".to_string()
            } else {
                sf.path.to_string_lossy().to_string()
            };
            let is_sel = selected_folders.contains(&sf.path);
            let resp = ui
                .push_id(&sf.path, |ui| {
                    folder_list_row_selectable(
                        ui,
                        &sf.name,
                        &hint,
                        &meta,
                        sf.has_new,
                        is_sel,
                        selection_mode,
                    )
                })
                .inner;
            attach_folder_context_menu(
                &resp,
                &sf.path,
                is_sel,
                sf.path.join(".nomedia").exists(),
                folder_action_to_run,
            );
            if resp.clicked() {
                *next_sub = Some(sf.path.clone());
            }
            ui.add_space(6.0);
        }
    }
    ui.add_space(8.0);
}

#[allow(clippy::too_many_arguments)]
pub(crate) fn media_row_fav(
    ui: &mut Ui,
    title: &str,
    meta: &str,
    chip: Option<&str>,
    cc: bool,
    is_fav: bool,
    thumb: Option<&TextureHandle>,
    progress: f32,
    selected: bool,
) -> (egui::Response, bool) {
    let w = ui.available_width();
    let (slot, resp) = ui.allocate_exact_size(vec2(w, 68.0), Sense::click());
    let hover = k::spring_bool(
        ui.ctx(),
        resp.id.with("hover"),
        resp.hovered(),
        0.14,
        1.0,
        false,
    );
    let sel = k::spring_bool(ui.ctx(), resp.id.with("sel"), selected, 0.22, 1.0, false);
    let press = if resp.is_pointer_button_down_on() {
        0.99
    } else {
        1.0
    };
    let rect = Rect::from_center_size(slot.center(), slot.size() * press);
    let p = ui.painter();
    let bg = k::mix(k::mix(k::card(), k::card_hi(), hover), k::card_max(), sel);
    k::paint_surface_card(
        p,
        rect,
        12.0,
        bg,
        k::mix(k::border_subtle(), k::border(), hover.max(sel)),
    );

    let th = Rect::from_min_size(rect.min + vec2(8.0, 8.0), vec2(92.0, 52.0));
    k::paint_rounded_thumb(ui, th, 8.0, thumb, 16.0);
    if hover > 0.04 {
        let p = ui.painter();
        let pr = 12.0 + 1.5 * hover;
        p.circle_filled(
            th.center(),
            pr,
            Color32::from_black_alpha((160.0 * hover) as u8),
        );
        k::paint_icon(
            p,
            Icon::Play,
            Rect::from_center_size(th.center() + vec2(0.8, 0.0), vec2(9.5, 9.5)),
            Color32::WHITE.gamma_multiply(hover),
        );
    }
    if progress > 0.0 {
        let track = Rect::from_min_size(
            pos2(th.left() + 4.0, th.bottom() - 5.0),
            vec2(th.width() - 8.0, 2.8),
        );
        p.rect_filled(track, 1.4, Color32::from_black_alpha(150));
        let bar = Rect::from_min_size(track.min, vec2(track.width() * progress.min(1.0), 2.8));
        p.rect_filled(bar, 1.4, Color32::WHITE);
    }

    let p = ui.painter();
    let tx = th.right() + 14.0;
    let avail = rect.right() - 62.0 - tx;
    let max_chars = (avail / 7.8).max(6.0) as usize;
    p.text(
        pos2(tx, rect.top() + 22.0),
        Align2::LEFT_CENTER,
        k::ellipsize(title, max_chars),
        FontId::new(14.5, k::semibold()),
        k::text(),
    );
    let g = p.layout_no_wrap(meta.to_string(), FontId::proportional(12.0), k::text2());
    let y = rect.top() + 45.0;
    let mut x = tx + g.size().x + 8.0;
    p.galley(pos2(tx, y - g.size().y / 2.0), g, k::text2());
    if let Some(c) = chip {
        let (c_bg, c_fg) = res_badge_colors(c);
        let r = k::paint_badge_pill(p, pos2(x, y), Align2::LEFT_CENTER, c, c_bg, c_fg, None);
        x = r.right() + 6.0;
    }
    if cc {
        k::paint_icon(
            p,
            Icon::Subs,
            Rect::from_center_size(pos2(x + 9.0, y), vec2(15.0, 15.0)),
            k::text2(),
        );
    }

    let fav_rect =
        Rect::from_center_size(pos2(rect.right() - 38.0, rect.center().y), vec2(26.0, 26.0));
    let fav_resp = ui.interact(fav_rect, resp.id.with("fav"), Sense::click());
    if is_fav {
        ui.painter()
            .circle_filled(fav_rect.center(), 12.0, k::track_neutral());
    }
    let fav_col = if is_fav {
        k::text()
    } else if fav_resp.hovered() || hover > 0.2 {
        k::text2()
    } else {
        k::text3().gamma_multiply(0.55)
    };
    k::paint_icon(
        ui.painter(),
        if is_fav {
            Icon::Star
        } else {
            Icon::StarOutline
        },
        Rect::from_center_size(fav_rect.center(), vec2(14.0, 14.0)),
        fav_col,
    );

    if hover > 0.05 || selected {
        k::paint_icon(
            ui.painter(),
            Icon::Chevron,
            Rect::from_center_size(pos2(rect.right() - 14.0, rect.center().y), vec2(10.0, 12.0)),
            k::accent(),
        );
    }
    (resp, fav_resp.clicked())
}

#[allow(clippy::too_many_arguments)]
pub(crate) fn media_row(
    ui: &mut Ui,
    title: &str,
    meta: &str,
    chip: Option<&str>,
    cc: bool,
    thumb: Option<&TextureHandle>,
    progress: f32,
    selected: bool,
) -> egui::Response {
    media_row_fav(ui, title, meta, chip, cc, false, thumb, progress, selected).0
}

pub(crate) fn folder_row(ui: &mut Ui, name: &str, meta: &str) -> egui::Response {
    let w = ui.available_width();
    let (rect, resp) = ui.allocate_exact_size(vec2(w, 54.0), Sense::click());
    let hover = k::spring_bool(
        ui.ctx(),
        resp.id.with("hover"),
        resp.hovered(),
        0.14,
        1.0,
        false,
    );
    let p = ui.painter();
    if hover > 0.02 {
        p.rect_filled(rect, 12.0, k::mix(k::card(), k::card_hi(), hover));
    }
    let icon_bg =
        Rect::from_center_size(pos2(rect.left() + 24.0, rect.center().y), vec2(32.0, 32.0));
    k::paint_icon_tile(p, icon_bg, 9.0, Icon::Folder, k::accent());
    p.text(
        pos2(rect.left() + 48.0, rect.center().y - 9.0),
        Align2::LEFT_CENTER,
        k::ellipsize(name, 26),
        FontId::new(14.0, k::semibold()),
        k::text(),
    );
    p.text(
        pos2(rect.left() + 48.0, rect.center().y + 10.0),
        Align2::LEFT_CENTER,
        meta,
        FontId::proportional(12.0),
        k::text2(),
    );
    k::paint_icon(
        p,
        Icon::Chevron,
        Rect::from_center_size(pos2(rect.right() - 14.0, rect.center().y), vec2(10.0, 12.0)),
        k::text3(),
    );
    resp
}

#[allow(dead_code)]
fn folder_list_row(
    ui: &mut Ui,
    name: &str,
    path_hint: &str,
    meta: &str,
    is_new: bool,
) -> egui::Response {
    folder_list_row_selectable(ui, name, path_hint, meta, is_new, false, false)
}

fn folder_list_row_selectable(
    ui: &mut Ui,
    name: &str,
    path_hint: &str,
    meta: &str,
    is_new: bool,
    selected: bool,
    selection_mode: bool,
) -> egui::Response {
    let w = ui.available_width();
    let (slot, resp) = ui.allocate_exact_size(vec2(w, 60.0), Sense::click());
    let hover = k::spring_bool(
        ui.ctx(),
        resp.id.with("hover"),
        resp.hovered(),
        0.14,
        1.0,
        false,
    );
    let press = if resp.is_pointer_button_down_on() {
        0.99
    } else {
        1.0
    };
    let rect = Rect::from_center_size(slot.center(), slot.size() * press);
    let p = ui.painter();
    k::paint_surface_card(
        p,
        rect,
        12.0,
        if selected {
            k::card_max()
        } else {
            k::mix(k::card(), k::card_hi(), hover)
        },
        if selected {
            k::pill_fill()
        } else {
            k::mix(k::border_subtle(), k::border(), hover)
        },
    );

    let icon_bg =
        Rect::from_center_size(pos2(rect.left() + 30.0, rect.center().y), vec2(38.0, 38.0));
    k::paint_icon_tile(
        p,
        icon_bg,
        9.0,
        if selected { Icon::Check } else { Icon::Folder },
        if selected { k::pill_fill() } else { k::text() },
    );
    if selection_mode && !selected {
        p.circle_stroke(
            pos2(rect.right() - 16.0, rect.center().y),
            7.5,
            Stroke::new(1.4, k::border()),
        );
    }
    if is_new {
        p.circle_filled(
            pos2(icon_bg.right() - 2.0, icon_bg.top() + 2.0),
            4.0,
            k::pill_fill(),
        );
    }

    let tx = rect.left() + 60.0;
    let right_reserved = 190.0;
    let max_chars = ((rect.width() - tx + rect.left() - right_reserved) / 7.8).max(12.0) as usize;
    p.text(
        pos2(tx, rect.center().y - 9.0),
        Align2::LEFT_CENTER,
        k::ellipsize(name, max_chars),
        FontId::new(14.5, k::semibold()),
        k::text(),
    );
    let path_chars = ((rect.width() - tx + rect.left() - right_reserved) / 6.6).max(16.0) as usize;
    p.text(
        pos2(tx, rect.center().y + 10.0),
        Align2::LEFT_CENTER,
        k::ellipsize(path_hint, path_chars),
        FontId::proportional(11.5),
        k::text3(),
    );
    p.text(
        pos2(rect.right() - 32.0, rect.center().y),
        Align2::RIGHT_CENTER,
        meta,
        FontId::proportional(12.0),
        k::text2(),
    );
    k::paint_icon(
        p,
        Icon::Chevron,
        Rect::from_center_size(pos2(rect.right() - 16.0, rect.center().y), vec2(10.0, 12.0)),
        k::mix(k::text3(), k::accent(), hover),
    );
    resp
}

fn folder_grid_card(
    ui: &mut Ui,
    width: f32,
    name: &str,
    meta: &str,
    path_hint: &str,
    is_new: bool,
) -> egui::Response {
    folder_grid_card_selectable(ui, width, name, meta, path_hint, is_new, false, false)
}

#[allow(clippy::too_many_arguments)]
fn folder_grid_card_selectable(
    ui: &mut Ui,
    width: f32,
    name: &str,
    meta: &str,
    path_hint: &str,
    is_new: bool,
    selected: bool,
    selection_mode: bool,
) -> egui::Response {
    let (slot, resp) = ui.allocate_exact_size(vec2(width, 94.0), Sense::click());
    let hover = k::spring_bool(
        ui.ctx(),
        resp.id.with("hover"),
        resp.hovered(),
        0.14,
        1.0,
        false,
    );
    let press = if resp.is_pointer_button_down_on() {
        0.975
    } else {
        1.0
    };
    let rect = Rect::from_center_size(slot.center(), slot.size() * press);
    let p = ui.painter();
    k::paint_surface_card(
        p,
        rect,
        14.0,
        if selected {
            k::card_max()
        } else {
            k::mix(k::card(), k::card_hi(), hover)
        },
        if selected {
            k::pill_fill()
        } else {
            k::mix(k::border_subtle(), k::border(), hover)
        },
    );

    let icon_bg = Rect::from_min_size(rect.min + vec2(14.0, 14.0), vec2(38.0, 38.0));
    k::paint_icon_tile(
        p,
        icon_bg,
        9.0,
        if selected { Icon::Check } else { Icon::Folder },
        if selected { k::pill_fill() } else { k::text() },
    );
    if selection_mode && !selected {
        p.circle_stroke(
            pos2(rect.right() - 18.0, rect.top() + 20.0),
            7.5,
            Stroke::new(1.4, k::border()),
        );
    }
    if is_new {
        k::paint_badge_pill(
            p,
            pos2(rect.right() - 12.0, rect.top() + 14.0),
            Align2::RIGHT_TOP,
            "NEW",
            k::pill_fill(),
            k::pill_text(),
            None,
        );
    }

    let tx = rect.left() + 62.0;
    let max_chars = ((width - 108.0) / 7.8).max(10.0) as usize;
    p.text(
        pos2(tx, rect.top() + 24.0),
        Align2::LEFT_CENTER,
        k::ellipsize(name, max_chars),
        FontId::new(14.5, k::semibold()),
        k::text(),
    );
    p.text(
        pos2(tx, rect.top() + 43.0),
        Align2::LEFT_CENTER,
        meta,
        FontId::proportional(12.0),
        k::text2(),
    );
    let p_chars = ((width - 28.0) / 6.4).max(16.0) as usize;
    p.text(
        pos2(rect.left() + 14.0, rect.bottom() - 16.0),
        Align2::LEFT_CENTER,
        k::ellipsize(path_hint, p_chars),
        FontId::monospace(10.5),
        k::text3(),
    );
    resp
}

#[allow(clippy::too_many_arguments)]
fn video_grid_card(
    ui: &mut Ui,
    width: f32,
    title: &str,
    meta: &str,
    chip: Option<&str>,
    cc: bool,
    is_fav: bool,
    thumb: Option<&TextureHandle>,
    progress: f32,
    selected: bool,
) -> (egui::Response, bool) {
    let thumb_h = (width * 9.0 / 16.0).clamp(112.0, 192.0);
    let total_h = thumb_h + 62.0;
    let (slot, resp) = ui.allocate_exact_size(vec2(width, total_h), Sense::click());
    let hover = k::spring_bool(
        ui.ctx(),
        resp.id.with("hover"),
        resp.hovered(),
        0.14,
        1.0,
        false,
    );
    let press = if resp.is_pointer_button_down_on() {
        0.975
    } else {
        1.0
    };
    let rect = Rect::from_center_size(slot.center(), slot.size() * press);
    let p = ui.painter();
    let bg = if selected {
        k::card_max()
    } else {
        k::mix(k::card(), k::card_hi(), hover)
    };
    k::paint_surface_card(
        p,
        rect,
        crate::gx_tokens::radius::CARD,
        bg,
        k::mix(
            k::border_subtle(),
            k::border(),
            if selected { 1.0 } else { hover },
        ),
    );

    let th = Rect::from_min_size(
        rect.min + vec2(8.0, 8.0),
        vec2(rect.width() - 16.0, thumb_h - 10.0),
    );
    k::paint_rounded_thumb(ui, th, 10.0, thumb, 24.0);
    let p = ui.painter();
    if thumb.is_some() && progress > 0.0 {
        let scrim = Rect::from_min_max(pos2(th.left(), th.bottom() - 24.0), th.max);
        k::paint_vertical_scrim(p, scrim, false, 130);
    }
    if hover > 0.04 {
        let pr = 17.0 + 1.5 * hover;
        p.circle_filled(
            th.center(),
            pr,
            Color32::from_black_alpha((165.0 * hover) as u8),
        );
        k::paint_icon(
            p,
            Icon::Play,
            Rect::from_center_size(th.center() + vec2(1.0, 0.0), vec2(12.5, 12.5)),
            Color32::WHITE.gamma_multiply(hover),
        );
    }
    if progress > 0.0 {
        let track = Rect::from_min_size(
            pos2(th.left() + 6.0, th.bottom() - 6.0),
            vec2((th.width() - 12.0).max(20.0), 3.0),
        );
        p.rect_filled(track, 1.5, Color32::from_black_alpha(150));
        let bar = Rect::from_min_size(track.min, vec2(track.width() * progress.min(1.0), 3.0));
        p.rect_filled(bar, 1.5, Color32::WHITE);
    }
    if let Some(c) = chip {
        k::paint_badge_pill(
            p,
            pos2(th.right() - 8.0, th.top() + 8.0),
            Align2::RIGHT_TOP,
            c,
            Color32::from_rgba_unmultiplied(14, 14, 17, 212),
            Color32::WHITE,
            None,
        );
    }

    let fav_rect =
        Rect::from_center_size(pos2(th.left() + 18.0, th.top() + 18.0), vec2(24.0, 24.0));
    let fav_resp = ui.interact(fav_rect, resp.id.with("gfav"), Sense::click());
    ui.painter()
        .circle_filled(fav_rect.center(), 12.0, Color32::from_black_alpha(165));
    k::paint_icon(
        ui.painter(),
        if is_fav {
            Icon::Star
        } else {
            Icon::StarOutline
        },
        Rect::from_center_size(fav_rect.center(), vec2(12.0, 12.0)),
        Color32::WHITE,
    );

    let max_chars = ((width - 30.0) / 7.8).max(10.0) as usize;
    ui.painter().text(
        pos2(rect.left() + 13.0, th.bottom() + 19.0),
        Align2::LEFT_CENTER,
        k::ellipsize(title, max_chars),
        FontId::new(14.0, k::semibold()),
        k::text(),
    );
    ui.painter().text(
        pos2(rect.left() + 13.0, th.bottom() + 39.0),
        Align2::LEFT_CENTER,
        meta,
        FontId::proportional(11.5),
        k::text2(),
    );
    if cc {
        k::paint_icon(
            ui.painter(),
            Icon::Subs,
            Rect::from_center_size(
                pos2(rect.right() - 20.0, th.bottom() + 39.0),
                vec2(15.0, 15.0),
            ),
            k::text2(),
        );
    }
    (resp, fav_resp.clicked())
}

fn continue_card(
    ui: &mut Ui,
    width: f32,
    title: &str,
    meta: &str,
    thumb: Option<&TextureHandle>,
    progress: f32,
) -> egui::Response {
    let th_h = 96.0;
    let (slot, resp) = ui.allocate_exact_size(vec2(width, th_h + 42.0), Sense::click());
    let hover = k::spring_bool(
        ui.ctx(),
        resp.id.with("hover"),
        resp.hovered(),
        0.14,
        1.0,
        false,
    );
    let press = if resp.is_pointer_button_down_on() {
        0.975
    } else {
        1.0
    };
    let rect = Rect::from_center_size(slot.center(), slot.size() * press);
    let p = ui.painter();
    k::paint_surface_card(
        p,
        rect,
        crate::gx_tokens::radius::CARD,
        k::mix(k::card(), k::card_hi(), hover),
        k::mix(k::border_subtle(), k::border(), hover),
    );

    let th = Rect::from_min_size(
        rect.min + vec2(6.0, 6.0),
        vec2(rect.width() - 12.0, th_h - 6.0),
    );
    k::paint_rounded_thumb(ui, th, 9.0, thumb, 18.0);
    let p = ui.painter();
    if thumb.is_some() && progress > 0.0 {
        let scrim = Rect::from_min_max(pos2(th.left(), th.bottom() - 22.0), th.max);
        k::paint_vertical_scrim(p, scrim, false, 130);
    }
    let play_r = 14.5 + 1.5 * hover;
    p.circle_filled(
        th.center(),
        play_r,
        Color32::from_black_alpha((145.0 + 45.0 * hover) as u8),
    );
    k::paint_icon(
        p,
        Icon::Play,
        Rect::from_center_size(th.center() + vec2(1.0, 0.0), vec2(11.0, 11.0)),
        Color32::WHITE,
    );

    if progress > 0.0 {
        let bar_bg = Rect::from_min_size(
            pos2(th.left() + 6.0, th.bottom() - 6.0),
            vec2((th.width() - 12.0).max(20.0), 3.0),
        );
        p.rect_filled(bar_bg, 1.5, Color32::from_black_alpha(150));
        let bar = Rect::from_min_size(
            bar_bg.min,
            vec2(bar_bg.width() * progress.clamp(0.05, 1.0), 3.0),
        );
        p.rect_filled(bar, 1.5, Color32::WHITE);
    }

    let max_chars = ((width - 22.0) / 7.2).max(10.0) as usize;
    p.text(
        pos2(rect.left() + 10.0, th.bottom() + 13.0),
        Align2::LEFT_CENTER,
        k::ellipsize(title, max_chars),
        FontId::new(13.0, k::semibold()),
        k::text(),
    );
    let pct = (progress.clamp(0.0, 1.0) * 100.0).round() as u32;
    let sub = if progress > 0.0 {
        format!("{meta}  ·  {pct}%")
    } else {
        meta.to_string()
    };
    p.text(
        pos2(rect.left() + 10.0, th.bottom() + 29.0),
        Align2::LEFT_CENTER,
        sub,
        FontId::proportional(11.0),
        k::text2(),
    );
    resp
}

fn home_pill_bar(
    ui: &mut Ui,
    active: HomeViewTab,
    tabs: &[(HomeViewTab, &str)],
) -> Option<HomeViewTab> {
    let w = ui.available_width().max(160.0);
    let (rect, _) = ui.allocate_exact_size(vec2(w, 48.0), Sense::hover());
    let p = ui.painter().clone();
    let idx = tabs.iter().position(|(t, _)| *t == active).unwrap_or(0);
    let smooth_idx = k::spring_f32(
        ui.ctx(),
        ui.id().with("home-pill-spring"),
        idx as f32,
        0.22,
        1.0,
        false,
    );
    let cell_w = w / tabs.len().max(1) as f32;
    let pill = Rect::from_min_size(
        pos2(rect.left() + smooth_idx * cell_w, rect.top()),
        vec2(cell_w, rect.height()),
    )
    .shrink(2.0);
    p.rect_filled(pill, 18.0, k::card_max());
    let mut picked = None;
    for (i, (tab, label)) in tabs.iter().enumerate() {
        let cell = Rect::from_min_size(
            pos2(rect.left() + i as f32 * cell_w, rect.top()),
            vec2(cell_w, rect.height()),
        );
        let resp = ui.interact(cell, ui.id().with(("hpill", i)), Sense::click());
        if resp.clicked() {
            picked = Some(*tab);
        }
        let sel = k::spring_bool(
            ui.ctx(),
            ui.id().with(("hpill-sel", i)),
            i == idx,
            0.18,
            1.0,
            false,
        );
        let col = k::mix(
            if resp.hovered() {
                k::text()
            } else {
                k::text2()
            },
            k::text(),
            sel,
        );
        let icon = match tab {
            HomeViewTab::Explorer => Icon::Compass,
            HomeViewTab::Folders => Icon::Folder,
            HomeViewTab::AllVideos => Icon::VideoFile,
            HomeViewTab::Favorites => {
                if i == idx {
                    Icon::Star
                } else {
                    Icon::StarOutline
                }
            }
            HomeViewTab::Recent => Icon::Clock,
            HomeViewTab::WatchTogether => Icon::Groups,
            HomeViewTab::NetworkShares => Icon::Link,
            HomeViewTab::PrivateVault => Icon::Lock,
            HomeViewTab::RecycleBin => Icon::Trash,
            HomeViewTab::HiddenStatus => Icon::Eye,
            HomeViewTab::Downloader => Icon::Download,
            HomeViewTab::Settings => Icon::Settings,
        };
        let icon_s = 13.5 + 1.5 * sel;
        k::paint_icon(
            &p,
            icon,
            Rect::from_center_size(
                pos2(cell.center().x, cell.top() + 14.5),
                vec2(icon_s, icon_s),
            ),
            col,
        );
        let font = if i == idx {
            FontId::new(11.0, k::semibold())
        } else {
            FontId::proportional(11.0)
        };
        p.text(
            pos2(cell.center().x, cell.bottom() - 12.0),
            Align2::CENTER_CENTER,
            *label,
            font,
            col,
        );
    }
    picked
}

fn rail_nav_row(
    ui: &mut Ui,
    icon: Icon,
    label: &str,
    count_badge: &str,
    active: bool,
    _primary_pill: bool,
    collapsed: bool,
) -> egui::Response {
    let w = ui.available_width();
    let row_h = if collapsed { 40.0 } else { 34.0 };
    let (rect, resp) = ui.allocate_exact_size(vec2(w, row_h), Sense::click());
    k::paint_focus_ring(ui, &resp, crate::gx_tokens::radius::CHIP);
    let hover = k::spring_bool(
        ui.ctx(),
        resp.id.with("hover"),
        resp.hovered(),
        0.14,
        1.0,
        false,
    );
    let sel = k::spring_bool(ui.ctx(), resp.id.with("sel"), active, 0.2, 1.0, false);
    let p = ui.painter();
    let dark = k::is_dark();

    // Subtle translucent-style pill on hover & selection (matches Settings row contrast, zero opaque block or border).
    let hover_bg = k::sidebar_row_hover().gamma_multiply(hover);
    let active_bg = k::sidebar_row_active();
    let bg = k::mix(hover_bg, active_bg, sel);
    if bg.a() > 1 {
        p.rect_filled(rect, crate::gx_tokens::radius::CHIP, bg);
    }

    if collapsed {
        let ic_col = k::mix(k::mix(k::text2(), k::text(), hover), k::text(), sel);
        k::paint_icon_themed(
            p,
            icon,
            Rect::from_center_size(rect.center(), vec2(20.0, 20.0)),
            ic_col,
            dark,
        );
        return resp.on_hover_text(label);
    }

    // Short centered vertical indicator bar along the left edge when active.
    if sel > 0.02 {
        let bar_h = 16.0 * sel;
        let bar_rect =
            Rect::from_center_size(pos2(rect.left() + 4.0, rect.center().y), vec2(3.0, bar_h));
        p.rect_filled(bar_rect, 1.5, k::pill_fill().gamma_multiply(sel));
    }

    let ic_col = k::mix(k::mix(k::text2(), k::text(), hover), k::text(), sel);
    k::paint_icon_themed(
        p,
        icon,
        Rect::from_center_size(pos2(rect.left() + 19.0, rect.center().y), vec2(15.0, 15.0)),
        ic_col,
        dark,
    );
    let tx_col = k::mix(k::mix(k::text2(), k::text(), hover), k::text(), sel);
    let font = if active {
        FontId::new(13.0, k::semibold())
    } else {
        FontId::proportional(13.0)
    };
    p.text(
        pos2(rect.left() + 36.0, rect.center().y),
        Align2::LEFT_CENTER,
        k::ellipsize(label, 18),
        font,
        tx_col,
    );
    if !count_badge.is_empty() {
        if count_badge == "LIVE" {
            let fg_live = k::text();
            let bg_live = if active {
                k::pill_fill().gamma_multiply(0.14)
            } else {
                k::card_max()
            };
            let cg = p.layout_no_wrap("LIVE".into(), FontId::new(10.5, k::semibold()), fg_live);
            let pill = Rect::from_center_size(
                pos2(rect.right() - cg.size().x * 0.5 - 10.0, rect.center().y),
                cg.size() + vec2(10.0, 4.0),
            );
            p.rect_filled(pill, pill.height() * 0.5, bg_live);
            p.galley(pill.center() - cg.size() * 0.5, cg, fg_live);
        } else {
            let fg = k::mix(k::text3(), k::text2(), sel);
            let cf = if active {
                FontId::new(11.0, k::semibold())
            } else {
                FontId::proportional(11.0)
            };
            p.text(
                pos2(rect.right() - 10.0, rect.center().y),
                Align2::RIGHT_CENTER,
                count_badge,
                cf,
                fg,
            );
        }
    }
    if label.chars().count() > 18 {
        resp.on_hover_text(label)
    } else {
        resp
    }
}

fn drive_card(
    ui: &mut Ui,
    width: f32,
    tag: &str,
    title: &str,
    meta: &str,
    share: f32,
    is_new: bool,
) -> egui::Response {
    let (slot, resp) = ui.allocate_exact_size(vec2(width, 102.0), Sense::click());
    let hover = k::spring_bool(
        ui.ctx(),
        resp.id.with("hover"),
        resp.hovered(),
        0.14,
        1.0,
        false,
    );
    let press = if resp.is_pointer_button_down_on() {
        0.975
    } else {
        1.0
    };
    let rect = Rect::from_center_size(slot.center(), slot.size() * press);
    let p = ui.painter();
    k::paint_surface_card(
        p,
        rect,
        14.0,
        k::mix(k::card(), k::card_hi(), hover),
        k::mix(k::border_subtle(), k::border(), hover),
    );

    let badge = Rect::from_min_size(rect.min + vec2(14.0, 14.0), vec2(44.0, 38.0));
    p.rect_filled(badge, 10.0, k::card_hi());
    k::paint_icon(
        p,
        Icon::Drive,
        Rect::from_center_size(pos2(badge.center().x, badge.top() + 13.0), vec2(13.0, 13.0)),
        k::text(),
    );
    p.text(
        pos2(badge.center().x, badge.bottom() - 10.0),
        Align2::CENTER_CENTER,
        tag,
        FontId::new(10.5, k::semibold()),
        k::text(),
    );
    if is_new {
        k::paint_badge_pill(
            p,
            pos2(rect.right() - 12.0, rect.top() + 14.0),
            Align2::RIGHT_TOP,
            "NEW",
            k::pill_fill(),
            k::pill_text(),
            None,
        );
    }

    let tx = badge.right() + 12.0;
    let max_chars = ((width - 108.0) / 7.4).max(10.0) as usize;
    let meta_chars = ((width - 80.0) / 5.4).max(18.0) as usize;
    p.text(
        pos2(tx, rect.top() + 23.0),
        Align2::LEFT_CENTER,
        k::ellipsize(title, max_chars),
        FontId::new(14.0, k::semibold()),
        k::text(),
    );
    p.text(
        pos2(tx, rect.top() + 43.0),
        Align2::LEFT_CENTER,
        k::ellipsize(meta, meta_chars),
        FontId::proportional(11.5),
        k::text2(),
    );

    let share_pct = (share * 100.0).round() as u32;
    let bar_w = (rect.width() - 62.0).max(40.0);
    let bar_track = Rect::from_min_size(
        pos2(rect.left() + 14.0, rect.bottom() - 18.0),
        vec2(bar_w, 4.0),
    );
    p.rect_filled(bar_track, 2.0, k::track_neutral());
    let bar_fill = Rect::from_min_size(bar_track.min, vec2(bar_track.width() * share, 4.0));
    p.rect_filled(bar_fill, 2.0, k::pill_fill());
    p.text(
        pos2(rect.right() - 14.0, rect.bottom() - 16.0),
        Align2::RIGHT_CENTER,
        format!("{share_pct}%"),
        FontId::monospace(10.5),
        k::text2(),
    );
    if title.chars().count() > max_chars {
        resp.on_hover_text(title)
    } else {
        resp
    }
}

fn attach_folder_context_menu(
    resp: &egui::Response,
    folder: &Path,
    is_selected: bool,
    has_nomedia: bool,
    folder_action_to_run: &mut Option<FolderAction>,
) {
    resp.context_menu(|ui| {
        if ui
            .button(if is_selected {
                "Deselect Folder"
            } else {
                "Select Folder"
            })
            .clicked()
        {
            *folder_action_to_run = Some(FolderAction::ToggleSelect(folder.to_path_buf()));
            ui.close();
        }
        if ui.button("Play Folder").clicked() {
            *folder_action_to_run = Some(FolderAction::Play(folder.to_path_buf()));
            ui.close();
        }
        if ui
            .button(if has_nomedia {
                "Unhide Folder (.nomedia)"
            } else {
                "Hide Folder (.nomedia)"
            })
            .clicked()
        {
            *folder_action_to_run = Some(FolderAction::ToggleNomedia(folder.to_path_buf()));
            ui.close();
        }
        if ui.button("Move to Private folder").clicked() {
            *folder_action_to_run = Some(FolderAction::MoveToPrivate(folder.to_path_buf()));
            ui.close();
        }
        if ui.button("Move to Recycle Bin").clicked() {
            *folder_action_to_run = Some(FolderAction::MoveToRecycleBin(folder.to_path_buf()));
            ui.close();
        }
        if ui.button("Exclude from Library").clicked() {
            *folder_action_to_run = Some(FolderAction::Exclude(folder.to_path_buf()));
            ui.close();
        }
        if ui.button("Properties").clicked() {
            *folder_action_to_run = Some(FolderAction::Properties(folder.to_path_buf()));
            ui.close();
        }
    });
}

fn attach_video_context_menu(
    resp: &egui::Response,
    key: &str,
    is_fav: bool,
    action_to_run: &mut Option<(String, VideoAction)>,
) {
    resp.context_menu(|ui| {
        if ui.button("Select").clicked() {
            *action_to_run = Some((key.to_string(), VideoAction::ToggleSelect));
            ui.close();
        }
        if ui.button("Play").clicked() {
            *action_to_run = Some((key.to_string(), VideoAction::Play));
            ui.close();
        }
        if ui.button("Play from Beginning").clicked() {
            *action_to_run = Some((key.to_string(), VideoAction::PlayStart));
            ui.close();
        }
        if ui
            .button(if is_fav {
                "Remove from Favorites"
            } else {
                "Add to Favorites"
            })
            .clicked()
        {
            *action_to_run = Some((key.to_string(), VideoAction::ToggleFav));
            ui.close();
        }
        if key != crate::demo::SOURCE && ui.button("Move to Private folder").clicked() {
            *action_to_run = Some((key.to_string(), VideoAction::MoveToPrivate));
            ui.close();
        }
        if key != crate::demo::SOURCE && ui.button("Move to Recycle Bin").clicked() {
            *action_to_run = Some((key.to_string(), VideoAction::MoveToRecycleBin));
            ui.close();
        }
        if ui.button("Show in Explorer").clicked() {
            *action_to_run = Some((key.to_string(), VideoAction::Reveal));
            ui.close();
        }
        if ui.button("Copy File Path").clicked() {
            *action_to_run = Some((key.to_string(), VideoAction::CopyPath));
            ui.close();
        }
    });
}

fn fmt_modified_age(modified: std::time::SystemTime) -> String {
    let Ok(elapsed) = std::time::SystemTime::now().duration_since(modified) else {
        return "Today".into();
    };
    let secs = elapsed.as_secs();
    if secs < 3600 {
        format!("{}m ago", (secs / 60).max(1))
    } else if secs < 86_400 {
        format!("{}h ago", secs / 3600)
    } else if secs < 86_400 * 30 {
        format!("{}d ago", secs / 86_400)
    } else {
        format!("{}mo ago", secs / (86_400 * 30))
    }
}

fn phase3_grid_cols(content_w: f32) -> usize {
    if content_w < crate::gx_tokens::size::TABLET_BREAKPOINT {
        2
    } else if content_w < crate::gx_tokens::size::DESKTOP_BREAKPOINT {
        3
    } else {
        4
    }
}

fn grid_cols(content_w: f32, min_card_w: f32, gap: f32, max_cols: usize) -> usize {
    if content_w <= min_card_w {
        return 1;
    }
    let raw = ((content_w + gap) / (min_card_w + gap)).floor() as usize;
    raw.clamp(1, max_cols.max(1))
}

fn video_details_header(ui: &mut Ui, width: f32) {
    let (rect, _) = ui.allocate_exact_size(vec2(width, 28.0), Sense::hover());
    let p = ui.painter();
    let show_mod = width >= 760.0;
    let show_type = width >= 640.0;
    let show_res = width >= 500.0;
    let mod_x = rect.right() - 54.0;
    let size_x = if show_mod {
        mod_x - 76.0
    } else {
        rect.right() - 54.0
    };
    let dur_x = size_x - 72.0;
    let res_x = dur_x - 78.0;
    let type_x = res_x - 58.0;
    let hf = FontId::new(10.5, k::semibold());
    p.text(
        pos2(rect.left() + 92.0, rect.center().y),
        Align2::LEFT_CENTER,
        "NAME & FOLDER",
        hf.clone(),
        k::text3(),
    );
    if show_type {
        p.text(
            pos2(type_x, rect.center().y),
            Align2::RIGHT_CENTER,
            "FORMAT",
            hf.clone(),
            k::text3(),
        );
    }
    if show_res {
        p.text(
            pos2(res_x, rect.center().y),
            Align2::RIGHT_CENTER,
            "RES",
            hf.clone(),
            k::text3(),
        );
    }
    p.text(
        pos2(dur_x, rect.center().y),
        Align2::RIGHT_CENTER,
        "TIME",
        hf.clone(),
        k::text3(),
    );
    p.text(
        pos2(size_x, rect.center().y),
        Align2::RIGHT_CENTER,
        "SIZE",
        hf.clone(),
        k::text3(),
    );
    if show_mod {
        p.text(
            pos2(mod_x, rect.center().y),
            Align2::RIGHT_CENTER,
            "MODIFIED",
            hf,
            k::text3(),
        );
    }
}

#[allow(clippy::too_many_arguments)]
fn video_details_row(
    ui: &mut Ui,
    width: f32,
    title: &str,
    folder_name: &str,
    res_str: &str,
    dur_str: &str,
    size_str: &str,
    ext_tag: &str,
    mod_str: &str,
    cc: bool,
    is_fav: bool,
    thumb: Option<&TextureHandle>,
    progress: f32,
    selected: bool,
) -> (egui::Response, bool) {
    let (slot, resp) = ui.allocate_exact_size(vec2(width, 54.0), Sense::click());
    let hover = k::spring_bool(
        ui.ctx(),
        resp.id.with("hover"),
        resp.hovered(),
        0.14,
        1.0,
        false,
    );
    let sel = k::spring_bool(ui.ctx(), resp.id.with("sel"), selected, 0.22, 1.0, false);
    let press = if resp.is_pointer_button_down_on() {
        0.994
    } else {
        1.0
    };
    let rect = Rect::from_center_size(
        slot.center(),
        vec2(slot.width() - 12.0, slot.height() - 4.0) * press,
    );
    let p = ui.painter();
    let idle = Color32::TRANSPARENT;
    let hov_fill = k::card_hi().gamma_multiply(hover * 0.72);
    let sel_fill = k::card_max();
    let bg = k::mix(k::mix(idle, hov_fill, hover), sel_fill, sel);
    if bg.a() > 2 {
        p.rect_filled(rect, 11.0, bg);
    }

    let th = Rect::from_min_size(pos2(slot.left() + 14.0, slot.top() + 7.0), vec2(68.0, 40.0));
    k::paint_rounded_thumb(ui, th, 8.0, thumb, 14.0);
    let p = ui.painter();
    if progress > 0.0 {
        let bar = Rect::from_min_size(
            pos2(th.left() + 3.0, th.bottom() - 4.0),
            vec2((th.width() - 6.0) * progress.min(1.0), 2.5),
        );
        p.rect_filled(bar, 1.25, Color32::WHITE);
    }

    let show_mod = width >= 760.0;
    let show_type = width >= 640.0;
    let show_res = width >= 500.0;
    let mod_x = slot.right() - 54.0;
    let size_x = if show_mod {
        mod_x - 76.0
    } else {
        slot.right() - 54.0
    };
    let dur_x = size_x - 72.0;
    let res_x = dur_x - 78.0;
    let type_x = res_x - 58.0;
    let left_limit = if show_type {
        type_x - 52.0
    } else if show_res {
        res_x - 58.0
    } else {
        dur_x - 48.0
    };

    let tx = th.right() + 12.0;
    let avail = (left_limit - tx).max(70.0);
    let max_chars = (avail / 7.4).max(8.0) as usize;
    p.text(
        pos2(tx, slot.top() + 19.0),
        Align2::LEFT_CENTER,
        k::ellipsize(title, max_chars),
        FontId::new(13.5, k::semibold()),
        k::text(),
    );
    let sub = if cc {
        format!("{folder_name}  ·  CC")
    } else {
        folder_name.to_string()
    };
    p.text(
        pos2(tx, slot.top() + 37.0),
        Align2::LEFT_CENTER,
        k::ellipsize(&sub, max_chars),
        FontId::proportional(11.5),
        k::text2(),
    );

    if show_type {
        k::paint_badge_pill(
            p,
            pos2(type_x, slot.center().y),
            Align2::RIGHT_CENTER,
            ext_tag,
            k::card_hi(),
            k::text2(),
            None,
        );
    }
    if show_res {
        let (_, r_col) = res_badge_colors(res_str);
        p.text(
            pos2(res_x, slot.center().y),
            Align2::RIGHT_CENTER,
            res_str,
            FontId::proportional(11.5),
            if res_str == "—" { k::text3() } else { r_col },
        );
    }
    p.text(
        pos2(dur_x, slot.center().y),
        Align2::RIGHT_CENTER,
        dur_str,
        FontId::proportional(11.5),
        k::text2(),
    );
    p.text(
        pos2(size_x, slot.center().y),
        Align2::RIGHT_CENTER,
        size_str,
        FontId::proportional(11.5),
        k::text2(),
    );
    if show_mod {
        p.text(
            pos2(mod_x, slot.center().y),
            Align2::RIGHT_CENTER,
            mod_str,
            FontId::proportional(11.5),
            k::text3(),
        );
    }

    let fav_rect =
        Rect::from_center_size(pos2(slot.right() - 24.0, slot.center().y), vec2(26.0, 26.0));
    let fav_resp = ui.interact(fav_rect, resp.id.with("dfav"), Sense::click());
    let fav_col = if is_fav {
        k::text()
    } else if fav_resp.hovered() || hover > 0.2 {
        k::text2()
    } else {
        k::text3().gamma_multiply(0.55)
    };
    k::paint_icon(
        ui.painter(),
        if is_fav {
            Icon::Star
        } else {
            Icon::StarOutline
        },
        Rect::from_center_size(fav_rect.center(), vec2(13.0, 13.0)),
        fav_col,
    );
    (resp, fav_resp.clicked())
}

#[allow(clippy::too_many_arguments)]
fn video_flex_card(
    ui: &mut Ui,
    width: f32,
    thumb_h: f32,
    title: &str,
    meta: &str,
    chip: Option<&str>,
    cc: bool,
    is_fav: bool,
    thumb: Option<&TextureHandle>,
    progress: f32,
    selected: bool,
) -> (egui::Response, bool) {
    let total_h = thumb_h + 62.0;
    let (slot, resp) = ui.allocate_exact_size(vec2(width, total_h), Sense::click());
    let hover = k::spring_bool(
        ui.ctx(),
        resp.id.with("hover"),
        resp.hovered(),
        0.14,
        1.0,
        false,
    );
    let press = if resp.is_pointer_button_down_on() {
        0.975
    } else {
        1.0
    };
    let rect = Rect::from_center_size(slot.center(), slot.size() * press);
    let p = ui.painter();
    let bg = if selected {
        k::card_max()
    } else {
        k::mix(k::card(), k::card_hi(), hover)
    };
    k::paint_surface_card(
        p,
        rect,
        crate::gx_tokens::radius::CARD,
        bg,
        k::mix(
            k::border_subtle(),
            k::border(),
            if selected { 1.0 } else { hover },
        ),
    );

    let th = Rect::from_min_size(
        rect.min + vec2(8.0, 8.0),
        vec2(rect.width() - 16.0, thumb_h - 10.0),
    );
    k::paint_rounded_thumb(ui, th, 10.0, thumb, 26.0);
    let p = ui.painter();
    if thumb.is_some() && progress > 0.0 {
        let scrim = Rect::from_min_max(pos2(th.left(), th.bottom() - 24.0), th.max);
        k::paint_vertical_scrim(p, scrim, false, 130);
    }
    let play_r = 16.5 + 1.5 * hover;
    p.circle_filled(
        th.center(),
        play_r,
        Color32::from_black_alpha((145.0 + 45.0 * hover) as u8),
    );
    k::paint_icon(
        p,
        Icon::Play,
        Rect::from_center_size(th.center() + vec2(1.0, 0.0), vec2(13.0, 13.0)),
        Color32::WHITE,
    );
    if progress > 0.0 {
        let track = Rect::from_min_size(
            pos2(th.left() + 6.0, th.bottom() - 6.0),
            vec2((th.width() - 12.0).max(20.0), 3.0),
        );
        p.rect_filled(track, 1.5, Color32::from_black_alpha(150));
        let bar = Rect::from_min_size(track.min, vec2(track.width() * progress.min(1.0), 3.0));
        p.rect_filled(bar, 1.5, Color32::WHITE);
    }
    if let Some(c) = chip {
        k::paint_badge_pill(
            p,
            pos2(th.right() - 8.0, th.top() + 8.0),
            Align2::RIGHT_TOP,
            c,
            Color32::from_rgba_unmultiplied(14, 14, 17, 212),
            Color32::WHITE,
            None,
        );
    }

    let fav_rect =
        Rect::from_center_size(pos2(th.left() + 18.0, th.top() + 18.0), vec2(24.0, 24.0));
    let fav_resp = ui.interact(fav_rect, resp.id.with("ffav"), Sense::click());
    ui.painter()
        .circle_filled(fav_rect.center(), 12.0, Color32::from_black_alpha(165));
    k::paint_icon(
        ui.painter(),
        if is_fav {
            Icon::Star
        } else {
            Icon::StarOutline
        },
        Rect::from_center_size(fav_rect.center(), vec2(12.0, 12.0)),
        Color32::WHITE,
    );

    let max_chars = ((width - 30.0) / 7.8).max(10.0) as usize;
    ui.painter().text(
        pos2(rect.left() + 13.0, th.bottom() + 19.0),
        Align2::LEFT_CENTER,
        k::ellipsize(title, max_chars),
        FontId::new(14.0, k::semibold()),
        k::text(),
    );
    ui.painter().text(
        pos2(rect.left() + 13.0, th.bottom() + 39.0),
        Align2::LEFT_CENTER,
        meta,
        FontId::proportional(11.5),
        k::text2(),
    );
    if cc {
        k::paint_icon(
            ui.painter(),
            Icon::Subs,
            Rect::from_center_size(
                pos2(rect.right() - 20.0, th.bottom() + 39.0),
                vec2(15.0, 15.0),
            ),
            k::text2(),
        );
    }
    (resp, fav_resp.clicked())
}

#[cfg(test)]
mod tests {
    use crate::app::PlayerApp;
    use crate::jam::DesktopJamController;
    use eframe::egui::{self, pos2, vec2, Modifiers, PointerButton, Pos2, RawInput, Rect};

    fn run_frame(ctx: &egui::Context, app: &mut PlayerApp, events: Vec<egui::Event>) {
        let input = RawInput {
            screen_rect: Some(Rect::from_min_size(Pos2::ZERO, vec2(1360.0, 820.0))),
            events,
            ..Default::default()
        };
        let mut out = ctx.run_ui(input, |ui| {
            egui::Panel::left("home-rail")
                .exact_size(248.0)
                .resizable(false)
                .show(ui, |ui| app.home_rail_ui(ui));
            egui::CentralPanel::default().show(ui, |ui| app.home_ui(ui, true));
        });
        out.textures_delta.clear();
    }

    fn click_at(ctx: &egui::Context, app: &mut PlayerApp, p: Pos2) {
        run_frame(ctx, app, vec![egui::Event::PointerMoved(p)]);
        run_frame(
            ctx,
            app,
            vec![
                egui::Event::PointerMoved(p),
                egui::Event::PointerButton {
                    pos: p,
                    button: PointerButton::Primary,
                    pressed: true,
                    modifiers: Modifiers::NONE,
                },
            ],
        );
        run_frame(
            ctx,
            app,
            vec![
                egui::Event::PointerMoved(p),
                egui::Event::PointerButton {
                    pos: p,
                    button: PointerButton::Primary,
                    pressed: false,
                    modifiers: Modifiers::NONE,
                },
            ],
        );
        // Idle frame after click to verify popovers do not vanish on subsequent frames.
        run_frame(ctx, app, vec![]);
    }

    #[test]
    fn nav_bar_actions_sort_and_jam_toggle_cleanly() {
        let ctx = egui::Context::default();
        let mut app = PlayerApp::new_for_test(&ctx);
        // Warm up layout so right_to_left button positions are stable.
        run_frame(&ctx, &mut app, vec![]);
        run_frame(&ctx, &mut app, vec![]);

        // Inspect actual top-bar geometry:
        // Central panel starts at x ~= 256, screen right = 1360 -> width = 1104.
        // content_w = 1104 - 56 = 1048, pad_x = 28 -> content right = 256 + 28 + 1048 = 1332? Wait:
        // Compute button centers from the same right_to_left geometry or probe top-right row at y = 39.
        // Let's find exact center of each right-to-left button by probing every 40px from right edge.
        // Instead, query exact layout coordinates from the test pass:
        let jam_on = DesktopJamController::is_configured();
        // Top row center y is ~39. Right-most button (Settings) is inside content_rect.right().
        // Let's verify exact right_to_left positions dynamically via a quick helper closure frame:
        let mut row_y = 39.0;
        let mut centers = Vec::new();
        let mut warm_out = ctx.run_ui(
            RawInput {
                screen_rect: Some(Rect::from_min_size(Pos2::ZERO, vec2(1360.0, 820.0))),
                ..Default::default()
            },
            |ui| {
                egui::Panel::left("home-rail")
                    .exact_size(248.0)
                    .resizable(false)
                    .show(ui, |ui| app.home_rail_ui(ui));
                egui::CentralPanel::default().show(ui, |ui| {
                    let avail = ui.available_rect_before_wrap();
                    let min_pad = 28.0;
                    let content_w = (avail.width() - min_pad * 2.0).clamp(260.0, 1240.0);
                    let pad_x = ((avail.width() - content_w) * 0.5).max(min_pad);
                    let right_x = avail.left() + pad_x + content_w;
                    row_y = avail.top() + 14.0 + 17.0;
                    // Buttons from right to left (34px wide + 6px spacing = 40px pitch):
                    // 0: Settings, 1: Theme, 2: Jam (if configured), 3/2: Refresh, 4/3: Tune, 5/4: Plus
                    let count = if jam_on { 6 } else { 5 };
                    for idx in 0..count {
                        centers.push(pos2(right_x - 17.0 - idx as f32 * 40.0, row_y));
                    }
                    app.home_ui(ui, true);
                });
            },
        );
        warm_out.textures_delta.clear();

        let (tune_pos, plus_pos, jam_pos) = if jam_on {
            (centers[4], centers[5], Some(centers[2]))
        } else {
            (centers[3], centers[4], None)
        };

        // 1. Open or Create (+) opens and stays open, then toggles closed on second click
        click_at(&ctx, &mut app, plus_pos);
        assert!(
            app.show_actions_menu,
            "Plus button should open Quick Actions"
        );
        click_at(&ctx, &mut app, plus_pos);
        assert!(
            !app.show_actions_menu,
            "Clicking Plus again should close Quick Actions"
        );

        // 2. View & Arrange (Tune) opens and stays open, closes when clicking outside or clicking Tune again
        click_at(&ctx, &mut app, tune_pos);
        assert!(app.show_sort_menu, "Tune button should open View & Arrange");
        click_at(&ctx, &mut app, tune_pos);
        assert!(
            !app.show_sort_menu,
            "Clicking Tune again should close View & Arrange"
        );

        click_at(&ctx, &mut app, tune_pos);
        assert!(
            app.show_sort_menu,
            "Tune button should reopen View & Arrange"
        );
        click_at(&ctx, &mut app, pos2(600.0, 400.0));
        assert!(
            !app.show_sort_menu,
            "Clicking outside View & Arrange should dismiss it"
        );

        // 3. Jam (Groups) opens and closes on repeated clicks
        if let Some(jp) = jam_pos {
            click_at(&ctx, &mut app, jp);
            assert!(
                app.show_home_jam_sheet,
                "Jam button should open GX Jam popup"
            );
            click_at(&ctx, &mut app, jp);
            assert!(
                !app.show_home_jam_sheet,
                "Clicking Jam button again should close GX Jam popup"
            );
        }
    }

    fn run_frame_timed(
        ctx: &egui::Context,
        app: &mut PlayerApp,
        time_s: f64,
        events: Vec<egui::Event>,
    ) -> egui::FullOutput {
        let input = RawInput {
            screen_rect: Some(Rect::from_min_size(Pos2::ZERO, vec2(1360.0, 820.0))),
            time: Some(time_s),
            events,
            ..Default::default()
        };
        let mut out = ctx.run_ui(input, |ui| {
            egui::Panel::left("home-rail")
                .exact_size(248.0)
                .resizable(false)
                .show(ui, |ui| app.home_rail_ui(ui));
            egui::CentralPanel::default().show(ui, |ui| app.home_ui(ui, true));
        });
        out.textures_delta.clear();
        out
    }

    fn find_text_center(shapes: &[egui::epaint::ClippedShape], label: &str) -> Option<Pos2> {
        for clipped in shapes {
            if let egui::Shape::Text(text) = &clipped.shape {
                if text.galley.text() == label {
                    let r = text.galley.rect.translate(text.pos.to_vec2());
                    return Some(r.center());
                }
            }
        }
        None
    }

    fn double_click_at_timed(ctx: &egui::Context, app: &mut PlayerApp, t0: f64, p: Pos2) {
        for (idx, step_pressed) in [true, false, true, false].into_iter().enumerate() {
            let t = t0 + (idx as f64) * 0.03;
            run_frame_timed(
                ctx,
                app,
                t,
                vec![
                    egui::Event::PointerMoved(p),
                    egui::Event::PointerButton {
                        pos: p,
                        button: PointerButton::Primary,
                        pressed: step_pressed,
                        modifiers: Modifiers::NONE,
                    },
                ],
            );
        }
        run_frame_timed(ctx, app, t0 + 0.25, vec![]);
    }

    #[test]
    fn watch_together_page_and_popups_behave_cleanly() {
        if !DesktopJamController::is_configured() {
            return;
        }
        let ctx = egui::Context::default();
        let mut app = PlayerApp::new_for_test(&ctx);
        let _ = run_frame_timed(&ctx, &mut app, 1.0, vec![]);
        let out = run_frame_timed(&ctx, &mut app, 1.1, vec![]);

        let watch_together_pos = find_text_center(&out.shapes, "Together")
            .expect("Together row should be rendered in left side nav");
        let library_pos = find_text_center(&out.shapes, "Library")
            .expect("Library row should be rendered in left side nav");
        let explore_pos = find_text_center(&out.shapes, "Home")
            .expect("Home row should be rendered in left side nav");

        // 1. Clicking Together in side nav opens the dedicated Watch Together page.
        app.show_home_jam_sheet = true;
        click_at(&ctx, &mut app, watch_together_pos);
        assert_eq!(
            app.s.home_view,
            crate::settings::HomeViewTab::WatchTogether,
            "Side nav Together should open the dedicated Watch Together page"
        );
        assert!(
            !app.show_home_jam_sheet,
            "Switching side-nav view should close any open Jam popup"
        );

        // 2. Top bar Jam button position: compute top-bar right_to_left button 2 center.
        let top_jam_pos = pos2(1332.0 - 17.0 - 2.0 * 40.0, 31.0);
        click_at(&ctx, &mut app, top_jam_pos);
        assert!(
            app.show_home_jam_sheet,
            "Top-bar Watch Together button should open popup"
        );

        // Clicking another tab (Library) closes the popup and switches tab.
        click_at(&ctx, &mut app, library_pos);
        assert!(
            !app.show_home_jam_sheet,
            "Clicking Library tab should close Watch Together popup"
        );
        assert_eq!(app.s.home_view, crate::settings::HomeViewTab::AllVideos);

        // 3. Reopen popup and double-click top-bar button -> closes cleanly.
        click_at(&ctx, &mut app, top_jam_pos);
        assert!(app.show_home_jam_sheet);
        double_click_at_timed(&ctx, &mut app, 4.0, top_jam_pos);
        assert!(
            !app.show_home_jam_sheet,
            "Double-clicking top-bar Watch Together should close popup"
        );

        // 4. Open popup and click blank area outside -> dismisses cleanly.
        click_at(&ctx, &mut app, top_jam_pos);
        assert!(app.show_home_jam_sheet);
        click_at(&ctx, &mut app, pos2(1320.0, 780.0));
        assert!(
            !app.show_home_jam_sheet,
            "Clicking outside popup should close it"
        );
        click_at(&ctx, &mut app, explore_pos);
        assert_eq!(app.s.home_view, crate::settings::HomeViewTab::Explorer);

        // 5. Player Watch Together popup opens and dismisses cleanly on outside click.
        app.show_player_jam_popup = true;
        let mut out_a = ctx.run_ui(
            RawInput {
                screen_rect: Some(Rect::from_min_size(Pos2::ZERO, vec2(1360.0, 820.0))),
                time: Some(6.0),
                ..Default::default()
            },
            |ui| app.player_jam_modal_ui(ui.ctx()),
        );
        out_a.textures_delta.clear();
        assert!(
            app.show_player_jam_popup,
            "Player Jam popup should remain open on first frame"
        );
        let mut out_b = ctx.run_ui(
            RawInput {
                screen_rect: Some(Rect::from_min_size(Pos2::ZERO, vec2(1360.0, 820.0))),
                time: Some(6.1),
                events: vec![
                    egui::Event::PointerMoved(pos2(40.0, 40.0)),
                    egui::Event::PointerButton {
                        pos: pos2(40.0, 40.0),
                        button: PointerButton::Primary,
                        pressed: true,
                        modifiers: Modifiers::NONE,
                    },
                ],
                ..Default::default()
            },
            |ui| app.player_jam_modal_ui(ui.ctx()),
        );
        out_b.textures_delta.clear();
        let mut out_c = ctx.run_ui(
            RawInput {
                screen_rect: Some(Rect::from_min_size(Pos2::ZERO, vec2(1360.0, 820.0))),
                time: Some(6.15),
                events: vec![
                    egui::Event::PointerMoved(pos2(40.0, 40.0)),
                    egui::Event::PointerButton {
                        pos: pos2(40.0, 40.0),
                        button: PointerButton::Primary,
                        pressed: false,
                        modifiers: Modifiers::NONE,
                    },
                ],
                ..Default::default()
            },
            |ui| app.player_jam_modal_ui(ui.ctx()),
        );
        out_c.textures_delta.clear();
        assert!(
            !app.show_player_jam_popup,
            "Clicking outside player Jam popup should dismiss it"
        );
    }

    #[test]
    fn drive_locations_and_pinned_folders_exit_settings_and_watch_together() {
        use crate::{media, settings::HomeViewTab, ui_kit as k};
        let ctx = egui::Context::default();
        let mut app = PlayerApp::new_for_test(&ctx);
        let folder = std::env::temp_dir().join("gx_player_nav_test_room");
        let _ = std::fs::create_dir_all(&folder);
        app.s.folders = vec![folder.clone()];
        app.items.push(crate::app::MediaItem {
            path: folder.join("sample.mp4"),
            key: folder.join("sample.mp4").to_string_lossy().to_string(),
            name: "sample".into(),
            folder: folder.clone(),
            size: 1024 * 1024,
            modified: std::time::SystemTime::now(),
            has_subs: false,
            info: None,
            thumb: None,
            requested: false,
        });

        let _ = run_frame_timed(&ctx, &mut app, 1.0, vec![]);
        let out = run_frame_timed(&ctx, &mut app, 1.1, vec![]);

        let settings_pos = find_text_center(&out.shapes, "Settings")
            .expect("Settings row should be rendered in side rail");
        let drive_root = media::path_drive_root(&folder);
        let drive_label = media::drive_display_name(&drive_root);
        let drive_pos = find_text_center(&out.shapes, &k::ellipsize(&drive_label, 18))
            .expect("Drive row should be rendered in DRIVE LOCATIONS");
        let this_pc_pos = find_text_center(&out.shapes, "This PC")
            .expect("This PC row should be rendered in DRIVE LOCATIONS");
        let pinned_pos =
            find_text_center(&out.shapes, &k::ellipsize("gx_player_nav_test_room", 18))
                .expect("Pinned folder row should be rendered in PINNED FOLDERS");
        assert!(
            pinned_pos.x < 248.0,
            "Pinned folder row should be inside the left rail"
        );

        // 1. Go to Settings, then click drive -> must leave Settings and open drive in Explore.
        click_at(&ctx, &mut app, settings_pos);
        assert_eq!(app.s.home_view, HomeViewTab::Settings);
        click_at(&ctx, &mut app, drive_pos);
        assert_eq!(
            app.s.home_view,
            HomeViewTab::Explorer,
            "Clicking a drive location from Settings must shift off the Settings page"
        );
        assert_eq!(app.explorer_dir, Some(drive_root));

        // 2. Go to Settings, then click Pinned Folder -> must leave Settings and open folder.
        click_at(&ctx, &mut app, settings_pos);
        assert_eq!(app.s.home_view, HomeViewTab::Settings);
        click_at(&ctx, &mut app, pinned_pos);
        assert_eq!(app.s.home_view, HomeViewTab::Explorer);
        assert_eq!(app.explorer_dir, Some(folder.clone()));

        // 3. Go to Together (if configured) or Settings, then click Drive & This PC -> returns to Home.
        if let Some(wt_pos) = find_text_center(&out.shapes, "Together") {
            click_at(&ctx, &mut app, wt_pos);
            assert_eq!(app.s.home_view, HomeViewTab::WatchTogether);
            click_at(&ctx, &mut app, drive_pos);
            assert_eq!(app.s.home_view, HomeViewTab::Explorer);
            click_at(&ctx, &mut app, wt_pos);
            assert_eq!(app.s.home_view, HomeViewTab::WatchTogether);
        } else {
            click_at(&ctx, &mut app, settings_pos);
        }
        click_at(&ctx, &mut app, this_pc_pos);
        assert_eq!(app.s.home_view, HomeViewTab::Explorer);
        assert_eq!(app.explorer_dir, None);

        let _ = std::fs::remove_dir_all(&folder);
    }

    #[test]
    fn current_show_and_show_update_modal_work() {
        let ctx = egui::Context::default();
        let mut app = PlayerApp::new_for_test(&ctx);
        app.open_demo();
        app.in_player = false;
        app.playing = false;

        let _ = run_frame_timed(&ctx, &mut app, 1.0, vec![]);
        let out = run_frame_timed(&ctx, &mut app, 1.1, vec![]);

        let resume_pos = find_text_center(&out.shapes, "Resume Show")
            .expect("Current Show banner should display Resume Show CTA");
        click_at(&ctx, &mut app, resume_pos);
        assert!(
            app.in_player,
            "Clicking Resume Show should return to player"
        );

        app.in_player = false;
        app.playing = false;
        let out2 = run_frame_timed(&ctx, &mut app, 1.5, vec![]);
        let show_upd_pos = find_text_center(&out2.shapes, "Show Update")
            .expect("Show Update button should be rendered");
        click_at(&ctx, &mut app, show_upd_pos);
        assert!(
            app.show_current_update,
            "Clicking Show Update should open the current update modal"
        );

        let mut modal_out = egui::FullOutput::default();
        for t in [2.0, 2.05] {
            modal_out.textures_delta.clear();
            modal_out = ctx.run_ui(
                RawInput {
                    screen_rect: Some(Rect::from_min_size(Pos2::ZERO, vec2(1360.0, 820.0))),
                    time: Some(t),
                    ..Default::default()
                },
                |ui| {
                    app.home_update_modal_ui(ui.ctx());
                },
            );
        }
        assert!(
            find_text_center(&modal_out.shapes, "GX PLAYER  ·  CURRENT UPDATE").is_some(),
            "Current Update modal should render its header"
        );
        let done_pos = find_text_center(&modal_out.shapes, "Done")
            .expect("Current Update modal should render Done button");
        modal_out.textures_delta.clear();
        let mut out_down = ctx.run_ui(
            RawInput {
                screen_rect: Some(Rect::from_min_size(Pos2::ZERO, vec2(1360.0, 820.0))),
                time: Some(2.1),
                events: vec![
                    egui::Event::PointerMoved(done_pos),
                    egui::Event::PointerButton {
                        pos: done_pos,
                        button: PointerButton::Primary,
                        pressed: true,
                        modifiers: Modifiers::NONE,
                    },
                ],
                ..Default::default()
            },
            |ui| app.home_update_modal_ui(ui.ctx()),
        );
        out_down.textures_delta.clear();
        let mut out_up = ctx.run_ui(
            RawInput {
                screen_rect: Some(Rect::from_min_size(Pos2::ZERO, vec2(1360.0, 820.0))),
                time: Some(2.15),
                events: vec![
                    egui::Event::PointerMoved(done_pos),
                    egui::Event::PointerButton {
                        pos: done_pos,
                        button: PointerButton::Primary,
                        pressed: false,
                        modifiers: Modifiers::NONE,
                    },
                ],
                ..Default::default()
            },
            |ui| app.home_update_modal_ui(ui.ctx()),
        );
        out_up.textures_delta.clear();
        assert!(
            !app.show_current_update,
            "Clicking Done should close Current Update modal"
        );
    }

    #[test]
    fn network_shares_view_renders_add_server_discovery_and_saved_list() {
        let ctx = egui::Context::default();
        super::k::setup_style(&ctx);
        super::k::apply_theme(&ctx, true);
        let mut app = crate::app::PlayerApp::new_for_test(&ctx);
        app.set_home_tab_for_test(super::HomeViewTab::NetworkShares);
        app.s
            .network_servers
            .push(crate::network_shares::NetworkServerConfig {
                id: "srv_test_ui".into(),
                name: "Media NAS".into(),
                protocol: crate::network_shares::NetworkProtocol::Smb,
                host: "192.168.1.40".into(),
                port: 445,
                share: "Movies".into(),
                use_tls: false,
                username: "gx".into(),
            });
        app.net_shares.show_add_modal = false;
        let mut out = egui::FullOutput::default();
        for i in 0..2 {
            out.textures_delta.clear();
            out = ctx.run_ui(
                RawInput {
                    screen_rect: Some(Rect::from_min_size(Pos2::ZERO, vec2(1360.0, 820.0))),
                    time: Some(i as f64 * 0.2),
                    ..Default::default()
                },
                |ui| app.ui_headless(ui),
            );
        }
        assert!(find_text_center(&out.shapes, "Media NAS  ·  SMB (v2/v3)").is_some());
        app.net_shares.show_add_modal = true;
        for i in 2..4 {
            out.textures_delta.clear();
            out = ctx.run_ui(
                RawInput {
                    screen_rect: Some(Rect::from_min_size(Pos2::ZERO, vec2(1360.0, 820.0))),
                    time: Some(i as f64 * 0.2),
                    ..Default::default()
                },
                |ui| app.ui_headless(ui),
            );
        }
        assert!(find_text_center(&out.shapes, "Add network server").is_some());
        out.textures_delta.clear();
    }

    #[test]
    fn private_vault_view_gates_behind_unlock_and_displays_entries_when_unlocked() {
        let ctx = egui::Context::default();
        super::k::setup_style(&ctx);
        super::k::apply_theme(&ctx, true);
        let mut app = crate::app::PlayerApp::new_for_test(&ctx);
        app.set_home_tab_for_test(super::HomeViewTab::PrivateVault);
        let mut out = egui::FullOutput::default();
        for i in 0..2 {
            out.textures_delta.clear();
            out = ctx.run_ui(
                RawInput {
                    screen_rect: Some(Rect::from_min_size(Pos2::ZERO, vec2(1360.0, 820.0))),
                    time: Some(i as f64 * 0.2),
                    ..Default::default()
                },
                |ui| app.ui_headless(ui),
            );
        }
        assert!(find_text_center(&out.shapes, "Private folder is locked").is_some());

        app.private_vault_unlocked = true;
        app.private_vault_entries
            .push(crate::private_vault::PrivateVaultEntry {
                id: "pv_ui_test".into(),
                title: "Confidential Clip".into(),
                file_name: "clip.mp4".into(),
                size_bytes: 2_097_152,
                duration_s: 35.0,
                width: 1920,
                height: 1080,
                added_at_ms: 1,
                original_parent: String::new(),
            });
        for i in 2..4 {
            out.textures_delta.clear();
            out = ctx.run_ui(
                RawInput {
                    screen_rect: Some(Rect::from_min_size(Pos2::ZERO, vec2(1360.0, 820.0))),
                    time: Some(i as f64 * 0.2),
                    ..Default::default()
                },
                |ui| app.ui_headless(ui),
            );
        }
        assert!(find_text_center(&out.shapes, "Confidential Clip").is_some());
        out.textures_delta.clear();
    }

    #[test]
    fn transcript_search_renders_matches_and_jumps_to_timestamp() {
        let ctx = egui::Context::default();
        super::k::setup_style(&ctx);
        super::k::apply_theme(&ctx, true);
        let mut app = crate::app::PlayerApp::new_for_test(&ctx);
        app.set_home_tab_for_test(super::HomeViewTab::AllVideos);
        app.search = "quantum".into();
        app.transcript_index
            .records
            .push(crate::transcript_index::TranscriptVideoRecord {
                video_path: "sample.mkv".into(),
                video_title: "Arrival Clip".into(),
                subtitle_path: "sample.srt".into(),
                cues: vec![crate::transcript_index::TranscriptCueRecord {
                    start_s: 83.5,
                    end_s: 86.0,
                    text: "Quantum mechanics changed everything.".into(),
                }],
            });
        let mut out = egui::FullOutput::default();
        for i in 0..2 {
            out.textures_delta.clear();
            out = ctx.run_ui(
                RawInput {
                    screen_rect: Some(Rect::from_min_size(Pos2::ZERO, vec2(1360.0, 820.0))),
                    time: Some(i as f64 * 0.2),
                    ..Default::default()
                },
                |ui| app.ui_headless(ui),
            );
        }
        assert!(find_text_center(&out.shapes, "Arrival Clip").is_some());
        assert!(find_text_center(&out.shapes, "01:23").is_some());
        out.textures_delta.clear();
    }

    #[test]
    fn side_nav_hide_unhide_toggles_simplified_icons() {
        let ctx = egui::Context::default();
        super::k::setup_style(&ctx);
        super::k::apply_theme(&ctx, true);
        let mut app = crate::app::PlayerApp::new_for_test(&ctx);
        app.seed_snapshot_items_for_test();

        let run_headless = |app: &mut crate::app::PlayerApp, t: f64, events: Vec<egui::Event>| {
            let mut out = ctx.run_ui(
                RawInput {
                    screen_rect: Some(Rect::from_min_size(Pos2::ZERO, vec2(1280.0, 720.0))),
                    time: Some(t),
                    events,
                    ..Default::default()
                },
                |ui| app.ui_headless(ui),
            );
            out.textures_delta.clear();
            out
        };

        let click_headless = |app: &mut crate::app::PlayerApp, t: f64, p: Pos2| {
            run_headless(app, t, vec![egui::Event::PointerMoved(p)]);
            run_headless(
                app,
                t + 0.02,
                vec![
                    egui::Event::PointerMoved(p),
                    egui::Event::PointerButton {
                        pos: p,
                        button: PointerButton::Primary,
                        pressed: true,
                        modifiers: Modifiers::NONE,
                    },
                ],
            );
            run_headless(
                app,
                t + 0.04,
                vec![
                    egui::Event::PointerMoved(p),
                    egui::Event::PointerButton {
                        pos: p,
                        button: PointerButton::Primary,
                        pressed: false,
                        modifiers: Modifiers::NONE,
                    },
                ],
            );
            run_headless(app, t + 0.08, vec![])
        };

        let out_expanded = run_headless(&mut app, 0.1, vec![]);
        assert!(!app.s.home_rail_collapsed);
        assert!(find_text_center(&out_expanded.shapes, "DRIVE LOCATIONS").is_some());

        // Click Hide sidebar icon button at top-right of expanded rail (248 - 14 - 15 = 219, 20 + 15 = 35).
        let out_collapsed = click_headless(&mut app, 0.2, pos2(219.0, 35.0));
        assert!(
            app.s.home_rail_collapsed,
            "Clicking hide sidebar icon should collapse the side nav"
        );
        assert!(
            find_text_center(&out_collapsed.shapes, "DRIVE LOCATIONS").is_none(),
            "Collapsed side nav should only show simplified icons without labels"
        );

        // Click Show sidebar icon button at top-center of collapsed rail (x = 34, y = 20 + 30 + 6 + 16 = 72).
        let out_restored = click_headless(&mut app, 0.5, pos2(34.0, 72.0));
        assert!(
            !app.s.home_rail_collapsed,
            "Clicking unhide sidebar icon should restore the expanded side nav"
        );
        assert!(find_text_center(&out_restored.shapes, "DRIVE LOCATIONS").is_some());
    }

    #[test]
    fn home_top_nav_scrolls_with_content_not_sticky() {
        let ctx = egui::Context::default();
        super::k::setup_style(&ctx);
        super::k::apply_theme(&ctx, true);
        let mut app = crate::app::PlayerApp::new_for_test(&ctx);
        app.seed_snapshot_items_for_test();
        app.set_home_tab_for_test(super::HomeViewTab::Explorer);

        let run_frame = |app: &mut crate::app::PlayerApp, t: f64, events: Vec<egui::Event>| {
            let mut out = ctx.run_ui(
                RawInput {
                    screen_rect: Some(Rect::from_min_size(Pos2::ZERO, vec2(1280.0, 720.0))),
                    time: Some(t),
                    events,
                    ..Default::default()
                },
                |ui| app.ui_headless(ui),
            );
            out.textures_delta.clear();
            out
        };

        let before = run_frame(&mut app, 0.1, vec![]);
        let y_before = find_text_center(&before.shapes, "Search videos, folders, or paths…")
            .expect("Home search bar should render before scroll")
            .y;

        // Scroll downward over the Home content area.
        let scroll_pt = pos2(640.0, 360.0);
        run_frame(
            &mut app,
            0.2,
            vec![
                egui::Event::PointerMoved(scroll_pt),
                egui::Event::MouseWheel {
                    unit: egui::MouseWheelUnit::Point,
                    delta: vec2(0.0, -80.0),
                    modifiers: Modifiers::NONE,
                    phase: egui::TouchPhase::Move,
                },
            ],
        );
        let after = run_frame(&mut app, 0.3, vec![]);
        let y_after = find_text_center(&after.shapes, "Search videos, folders, or paths…")
            .map(|p| p.y)
            .unwrap_or(f32::NEG_INFINITY);
        assert!(
            y_after < y_before - 10.0,
            "Home top nav should scroll upward with content instead of staying sticky (before={y_before}, after={y_after})"
        );
    }
}
