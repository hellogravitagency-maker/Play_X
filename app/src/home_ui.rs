//! Desktop Home Workspace, Explorer, Favorites, Recent, and System Settings (Apple White & Black).

use crate::app::{ExplorerSubfolder, FolderSummary, PlayerApp, SettingsPage};
use crate::demo;
use crate::jam::DesktopJamController;
use crate::mechanics as m;
use crate::media;
use crate::settings::{HomeViewTab, LibraryCategory, LoopMode, SortMode, ThemeMode, VideoViewMode};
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
                ui.add_space(6.0);
            });

            let footer_h = 92.0;
            let scroll_h = (ui.available_height() - footer_h).max(120.0);
            ui.allocate_ui_with_layout(
                vec2(ui.available_width(), scroll_h),
                Layout::top_down(Align::Center),
                |ui| {
                    ui.spacing_mut().item_spacing.y = 6.0;
                    egui::ScrollArea::vertical()
                        .id_salt("home-rail-collapsed-scroll")
                        .auto_shrink([false, false])
                        .scroll_bar_visibility(egui::scroll_area::ScrollBarVisibility::AlwaysHidden)
                        .show(ui, |ui| {
                            ui.vertical_centered(|ui| {
                                ui.spacing_mut().item_spacing.y = 6.0;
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
                                ui.add_space(6.0);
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
                                    Icon::Lock,
                                    "Private folder",
                                    "",
                                    self.s.home_view == HomeViewTab::PrivateVault,
                                    true,
                                    true,
                                )
                                .clicked()
                                {
                                    self.switch_home_view(HomeViewTab::PrivateVault);
                                    self.request_unlock_private_vault(ui.ctx());
                                }
                            });
                        });
                },
            );

            ui.vertical_centered(|ui| {
                ui.spacing_mut().item_spacing.y = 6.0;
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
            ui.spacing_mut().item_spacing.x = 10.0;
            let (badge_rect, _) = ui.allocate_exact_size(vec2(28.0, 28.0), Sense::hover());
            k::paint_brand_badge(ui.painter(), badge_rect);
            ui.label(
                RichText::new("GX Player")
                    .size(15.0)
                    .family(k::semibold())
                    .color(k::text()),
            );
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                if k::icon_button(ui, Icon::Sidebar, 30.0, false, "Hide sidebar").clicked() {
                    self.s.home_rail_collapsed = true;
                    self.home_rail_force_open = false;
                    self.s.save();
                }
            });
        });
        ui.add_space(10.0);

        let footer_h = 114.0;
        let scroll_h = (ui.available_height() - footer_h).max(120.0);
        ui.allocate_ui_with_layout(
            vec2(ui.available_width(), scroll_h),
            Layout::top_down(Align::LEFT),
            |ui| {
                ui.spacing_mut().item_spacing.y = 3.0;
                egui::ScrollArea::vertical()
                    .id_salt("home-rail-scroll")
                    .auto_shrink([false, false])
                    .scroll_bar_visibility(egui::scroll_area::ScrollBarVisibility::AlwaysHidden)
                    .show(ui, |ui| {
                        ui.spacing_mut().item_spacing.y = 3.0;
                        k::section(ui, "WORKSPACE");
                        if rail_nav_row(
                            ui,
                            Icon::Home,
                            "Home",
                            "",
                            self.s.home_view == HomeViewTab::Explorer && self.explorer_dir.is_none(),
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
                            ) && self.drive_filter.is_none(),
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

                        k::section(ui, "DRIVE LOCATIONS");
                        let library_drive_view = matches!(
                            self.s.home_view,
                            HomeViewTab::Folders | HomeViewTab::AllVideos
                        );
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
                            false,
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

                        if !quick.is_empty() {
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

                        k::section(ui, "TOOLS");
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
                        let pv_badge = if self.private_vault_unlocked
                            && !self.private_vault_entries.is_empty()
                        {
                            self.private_vault_entries.len().to_string()
                        } else {
                            String::new()
                        };
                        if rail_nav_row(
                            ui,
                            Icon::Lock,
                            "Private folder",
                            &pv_badge,
                            self.s.home_view == HomeViewTab::PrivateVault,
                            true,
                            false,
                        )
                        .clicked()
                        {
                            self.switch_home_view(HomeViewTab::PrivateVault);
                            self.request_unlock_private_vault(ui.ctx());
                        }
                        let utilities_id = egui::Id::new("home-rail-more-tools");
                        let more_active = matches!(
                            self.s.home_view,
                            HomeViewTab::StatusSaver
                                | HomeViewTab::HiddenStatus
                                | HomeViewTab::RecycleBin
                        );
                        let mut more_open = ui
                            .ctx()
                            .data(|d| d.get_temp::<bool>(utilities_id).unwrap_or(false))
                            || more_active;
                        if rail_nav_row(
                            ui,
                            Icon::Tune,
                            if more_open { "Less tools" } else { "More tools" },
                            if more_open { "−" } else { "+" },
                            false,
                            false,
                            false,
                        )
                        .clicked()
                        {
                            more_open = !more_open;
                            ui.ctx().data_mut(|d| d.insert_temp(utilities_id, more_open));
                        }
                        if more_open {
                            let st_badge = if self.status_items.is_empty() {
                                String::new()
                            } else {
                                self.status_items.len().to_string()
                            };
                            if rail_nav_row(
                                ui,
                                Icon::Camera,
                                "Status Saver",
                                &st_badge,
                                self.s.home_view == HomeViewTab::StatusSaver,
                                true,
                                false,
                            )
                            .clicked()
                            {
                                self.switch_home_view(HomeViewTab::StatusSaver);
                                self.refresh_hidden_and_statuses(ui.ctx());
                            }
                            let hm_badge = if self.hidden_media_items.is_empty() {
                                String::new()
                            } else {
                                self.hidden_media_items.len().to_string()
                            };
                            if rail_nav_row(
                                ui,
                                Icon::Eye,
                                "Hidden Media",
                                &hm_badge,
                                self.s.home_view == HomeViewTab::HiddenStatus,
                                true,
                                false,
                            )
                            .clicked()
                            {
                                self.switch_home_view(HomeViewTab::HiddenStatus);
                                self.refresh_hidden_and_statuses(ui.ctx());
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
                        }
                    });
            },
        );

        ui.add_space(6.0);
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
            self.show_current_update,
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
        ui.add_space(2.0);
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
                    if k::chip(ui, "Create", true).clicked() {
                        if self.new_folder_name.trim().is_empty() {
                            self.toast("Enter a folder name first".to_string());
                        } else {
                            let name = self.new_folder_name.clone();
                            self.create_new_folder(&name);
                            self.show_new_folder = false;
                            self.new_folder_name.clear();
                        }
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
            if edit_resp.lost_focus() && ui.input(|i| i.key_pressed(egui::Key::Enter)) {
                if self.new_folder_name.trim().is_empty() {
                    self.toast("Enter a folder name first".to_string());
                } else {
                    let name = self.new_folder_name.clone();
                    self.create_new_folder(&name);
                    self.show_new_folder = false;
                    self.new_folder_name.clear();
                }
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

    fn quick_actions_panel(
        &mut self,
        ui: &mut Ui,
        anchor: egui::Pos2,
        just_opened: bool,
        has_rail: bool,
    ) {
        if !self.show_actions_menu {
            return;
        }
        if ui.input(|i| i.key_pressed(egui::Key::Escape)) {
            self.show_actions_menu = false;
            return;
        }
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
        let max_h = (screen.bottom() - safe_anchor.y - 16.0).max(160.0);
        let area_resp = egui::Area::new(egui::Id::new("home-quick-actions-popover"))
            .order(egui::Order::Foreground)
            .pivot(Align2::RIGHT_TOP)
            .fixed_pos(safe_anchor)
            .show(ui.ctx(), |ui| {
                k::popover_frame()
                    .inner_margin(egui::Margin::same(12))
                    .show(ui, |ui| {
                        ui.set_width(pop_w);
                        egui::ScrollArea::vertical()
                            .id_salt("home-quick-actions-scroll")
                            .max_height(max_h)
                            .auto_shrink([false, true])
                            .scroll_bar_visibility(
                                egui::scroll_area::ScrollBarVisibility::AlwaysHidden,
                            )
                            .show(ui, |ui| {
                                ui.label(
                                    RichText::new("Open or Create")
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
                                if !has_rail {
                                    ui.add_space(8.0);
                                    k::section(ui, "TOOLS & VAULT");
                                    if k::settings_nav_row_colored(
                                        ui,
                                        Icon::Link,
                                        k::text(),
                                        "Network shares",
                                        "SMB, WebDAV & DLNA servers",
                                    )
                                    .clicked()
                                    {
                                        self.show_actions_menu = false;
                                        self.switch_home_view(HomeViewTab::NetworkShares);
                                    }
                                    k::bento_divider(ui);
                                    if k::settings_nav_row_colored(
                                        ui,
                                        Icon::Download,
                                        k::text(),
                                        "Downloader",
                                        "Instagram, Pinterest, playlists & URLs",
                                    )
                                    .clicked()
                                    {
                                        self.show_actions_menu = false;
                                        self.switch_home_view(HomeViewTab::Downloader);
                                    }
                                    k::bento_divider(ui);
                                    if k::settings_nav_row_colored(
                                        ui,
                                        Icon::Camera,
                                        k::text(),
                                        "Status Saver",
                                        "Save WhatsApp & local .Statuses media",
                                    )
                                    .clicked()
                                    {
                                        self.show_actions_menu = false;
                                        self.switch_home_view(HomeViewTab::StatusSaver);
                                        self.refresh_hidden_and_statuses(ui.ctx());
                                    }
                                    k::bento_divider(ui);
                                    if k::settings_nav_row_colored(
                                        ui,
                                        Icon::Eye,
                                        k::text(),
                                        "Hidden Media",
                                        "Uncover .nomedia & hidden videos",
                                    )
                                    .clicked()
                                    {
                                        self.show_actions_menu = false;
                                        self.switch_home_view(HomeViewTab::HiddenStatus);
                                        self.refresh_hidden_and_statuses(ui.ctx());
                                    }
                                    k::bento_divider(ui);
                                    if k::settings_nav_row_colored(
                                        ui,
                                        Icon::Lock,
                                        k::text(),
                                        "Private folder",
                                        "Protected with Windows Hello",
                                    )
                                    .clicked()
                                    {
                                        self.show_actions_menu = false;
                                        self.switch_home_view(HomeViewTab::PrivateVault);
                                        self.request_unlock_private_vault(ui.ctx());
                                    }
                                    k::bento_divider(ui);
                                    if k::settings_nav_row_colored(
                                        ui,
                                        Icon::Trash,
                                        k::text(),
                                        "Recycle Bin",
                                        "Recover deleted videos",
                                    )
                                    .clicked()
                                    {
                                        self.show_actions_menu = false;
                                        self.refresh_recycle_bin();
                                        self.switch_home_view(HomeViewTab::RecycleBin);
                                    }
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
            self.show_actions_menu = false;
        }
    }

    fn sort_mode_icon(mode: SortMode) -> Icon {
        match mode {
            SortMode::Name => Icon::SortAlpha,
            SortMode::Date => Icon::Calendar,
            SortMode::Size => Icon::DataSize,
            SortMode::Length => Icon::Timer,
        }
    }

    fn category_icon(cat: LibraryCategory) -> Icon {
        match cat {
            LibraryCategory::All => Icon::VideoFile,
            LibraryCategory::Watching => Icon::Play,
            LibraryCategory::Favorites => Icon::Star,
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
        let has_active_filter = self.home_category != LibraryCategory::All
            || self.folder_filter.is_some()
            || self.drive_filter.is_some();
        let (asc, desc) = self.s.sort.dir_labels();
        let dir_label = if self.s.sort_desc { desc } else { asc };
        let screen = ui.ctx().content_rect();
        let pop_w = (screen.width() - 24.0).clamp(270.0, 340.0);
        let safe_anchor = pos2(
            anchor
                .x
                .clamp(screen.left() + pop_w + 12.0, screen.right() - 12.0),
            anchor
                .y
                .min(screen.bottom() - 260.0)
                .max(screen.top() + 8.0),
        );
        let max_h = (screen.bottom() - safe_anchor.y - 16.0).max(180.0);
        let area_resp = egui::Area::new(egui::Id::new("home-view-arrange-popover"))
            .order(egui::Order::Foreground)
            .pivot(Align2::RIGHT_TOP)
            .fixed_pos(safe_anchor)
            .show(ui.ctx(), |ui| {
                k::popover_frame().show(ui, |ui| {
                    ui.set_width(pop_w);
                    egui::ScrollArea::vertical()
                        .id_salt("home-view-arrange-scroll")
                        .max_height(max_h)
                        .auto_shrink([false, true])
                        .scroll_bar_visibility(egui::scroll_area::ScrollBarVisibility::AlwaysHidden)
                        .show(ui, |ui| {
                            ui.horizontal(|ui| {
                                ui.label(
                                    RichText::new("Filter & sort")
                                        .size(14.0)
                                        .family(k::semibold())
                                        .color(k::text()),
                                );
                                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                    if k::icon_pill(ui, Icon::Close, false, "Close").clicked() {
                                        self.show_sort_menu = false;
                                    }
                                    if has_active_filter && k::chip(ui, "Reset", false).clicked() {
                                        self.home_category = LibraryCategory::All;
                                        self.folder_filter = None;
                                        self.drive_filter = None;
                                        self.flat_limit = 240;
                                    }
                                });
                            });

                            if self.s.home_view != HomeViewTab::Explorer {
                                ui.add_space(10.0);
                                ui.label(
                                    RichText::new("Filter")
                                        .size(11.5)
                                        .family(k::semibold())
                                        .color(k::text3()),
                                );
                                ui.add_space(6.0);
                                ui.horizontal_wrapped(|ui| {
                                    ui.spacing_mut().item_spacing = vec2(6.0, 6.0);
                                    for cat in LibraryCategory::ALL {
                                        let active = self.home_category == cat;
                                        if k::chip_icon(
                                            ui,
                                            Self::category_icon(cat),
                                            cat.label(),
                                            active,
                                            k::text(),
                                        )
                                        .clicked()
                                        {
                                            self.home_category = cat;
                                            self.flat_limit = 240;
                                        }
                                    }
                                });

                                ui.add_space(10.0);
                                k::bento_divider(ui);
                            }
                            ui.add_space(8.0);
                            ui.horizontal(|ui| {
                                ui.label(
                                    RichText::new("Sort")
                                        .size(11.5)
                                        .family(k::semibold())
                                        .color(k::text3()),
                                );
                                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                    let dir_icon = if self.s.sort_desc {
                                        Icon::ArrowDown
                                    } else {
                                        Icon::ArrowUp
                                    };
                                    if k::chip_icon(ui, dir_icon, dir_label, false, k::text())
                                        .clicked()
                                    {
                                        self.toggle_sort_dir();
                                    }
                                });
                            });
                            ui.add_space(6.0);
                            ui.horizontal_wrapped(|ui| {
                                ui.spacing_mut().item_spacing = vec2(6.0, 6.0);
                                for mode in SortMode::ALL {
                                    if k::chip_icon(
                                        ui,
                                        Self::sort_mode_icon(mode),
                                        mode.label(),
                                        self.s.sort == mode,
                                        k::text(),
                                    )
                                    .clicked()
                                    {
                                        self.set_sort_mode(mode);
                                    }
                                }
                            });

                            ui.add_space(10.0);
                            k::bento_divider(ui);
                            ui.add_space(8.0);
                            ui.label(
                                RichText::new("View")
                                    .size(11.5)
                                    .family(k::semibold())
                                    .color(k::text3()),
                            );
                            ui.add_space(6.0);
                            let layout_items = [
                                (VideoViewMode::List, Icon::List, "List"),
                                (VideoViewMode::Grid, Icon::Grid, "Grid"),
                            ];
                            if let Some(next_view) = k::segmented_tabs_with_icons(
                                ui,
                                egui::Id::new("sort-pop-layout-seg"),
                                view_mode,
                                &layout_items,
                                32.0,
                            ) {
                                self.s.set_view_mode(next_view);
                                self.s.save();
                            }
                            ui.add_space(8.0);
                            if k::switch(ui, &mut self.s.home_folders_first, "Show folders first")
                                .changed()
                            {
                                self.s.save();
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
                let dock_fill = if k::is_dark() {
                    Color32::from_rgb(20, 20, 24)
                } else {
                    k::glass()
                };
                let dock_stroke = if k::is_dark() {
                    Stroke::new(1.0, Color32::from_rgba_unmultiplied(255, 255, 255, 32))
                } else {
                    Stroke::new(1.0, k::border_subtle().gamma_multiply(0.5))
                };
                egui::Frame::new()
                    .fill(dock_fill)
                    .stroke(dock_stroke)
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
            if self.s.home_view == HomeViewTab::Downloader && self.downloader_tab_browser {
                ui.scope_builder(UiBuilder::new().max_rect(avail), |ui| {
                    ui.set_width(avail.width());
                    self.render_downloader_browser_view(ui);
                });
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
                    .scroll_bar_visibility(egui::scroll_area::ScrollBarVisibility::AlwaysHidden)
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
                    let right_icons = if DesktopJamController::is_configured() { 5.0 } else { 4.0 };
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

                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    ui.spacing_mut().item_spacing.x = if content_w < 460.0 { 4.0 } else { 8.0 };
                    let btn_sz = if content_w < 460.0 { 28.0 } else { 32.0 };
                    let set_resp = k::icon_button(ui, Icon::Settings, btn_sz, false, "Settings");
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
                    let plus_resp = k::icon_button(ui, Icon::Plus, btn_sz, self.show_actions_menu, "Open or Create");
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
                        if search_resp.clicked() {
                            self.show_search = !self.show_search;
                            if !self.show_search {
                                self.search.clear();
                            }
                        }
                    }
                });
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
                        let filter_active = self.show_sort_menu
                            || self.drive_filter.is_some()
                            || self.home_category != LibraryCategory::All;
                        let tune_resp = k::chip_icon(
                            ui,
                            Icon::Tune,
                            "Filter & sort",
                            filter_active,
                            k::text(),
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
                        if self.s.home_view == HomeViewTab::Folders
                            && k::chip_icon(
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
                            let label = if cat == LibraryCategory::Watching && watching_n > 0 {
                                format!("Watching ({watching_n})")
                            } else {
                                cat.label().to_string()
                            };
                            if k::chip_icon(
                                ui,
                                Self::category_icon(cat),
                                &label,
                                self.home_category == cat,
                                k::text(),
                            )
                            .clicked()
                            {
                                self.home_category = cat;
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
                            (String::new(), String::new())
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
                            (String::new(), String::new())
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
                    HomeViewTab::StatusSaver => (
                        "Status Saver".to_string(),
                        "Save WhatsApp Desktop & local .Statuses videos and images".to_string(),
                    ),
                    HomeViewTab::HiddenStatus => (
                        "Hidden Media".to_string(),
                        "Uncover .nomedia folders, dot-folders, and hidden videos".to_string(),
                    ),
                    HomeViewTab::Downloader => (
                        "Link Downloader".to_string(),
                        "Download from YouTube, Instagram, Pinterest, playlists, or any link".to_string(),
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
                    if self.s.show_continue_watching && self.search.is_empty() && (at_videos_home || at_explorer_home) {
                        let cw: Vec<usize> = (0..self.items.len())
                            .filter(|&i| self.s.resume.get(&self.items[i].key).copied().unwrap_or(0.0) > 1.0)
                            .take(8)
                            .collect();
                        if !cw.is_empty() {
                            k::section_row_colored(ui, "Continue Watching", &format!("{} in progress", cw.len()), None);
                            let gap = 12.0;
                            let cw_cols = grid_cols(content_w, 166.0, gap, 6);
                            let cw_w = ((content_w - gap * (cw_cols - 1) as f32) / cw_cols as f32).clamp(152.0, 192.0).floor();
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
                                    .scroll_bar_visibility(egui::scroll_area::ScrollBarVisibility::AlwaysHidden)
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
                                             let tune_resp = k::chip_icon(
                                                 ui,
                                                 Icon::Tune,
                                                 "Filter & sort",
                                                 self.show_sort_menu,
                                                 k::text(),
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
                                             let cur_vm = self.s.view_mode();
                                             let view_ic = if cur_vm.is_card_layout() { Icon::Grid } else { Icon::List };
                                             if k::chip_icon(ui, view_ic, cur_vm.label(), false, k::text()).clicked() {
                                                 let next = if cur_vm.is_card_layout() { VideoViewMode::List } else { VideoViewMode::Grid };
                                                 self.s.set_view_mode(next);
                                                 self.s.save();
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
                                     } else {
                                         ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                             let tune_resp = k::chip_icon(
                                                 ui,
                                                 Icon::Tune,
                                                 "Filter & sort",
                                                 self.show_sort_menu,
                                                 k::text(),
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
                                            .scroll_bar_visibility(egui::scroll_area::ScrollBarVisibility::AlwaysHidden)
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

                                ui.horizontal(|ui| {
                                    ui.label(
                                        RichText::new(format!("STORAGE ({})", drives.len()))
                                            .size(11.5)
                                            .monospace()
                                            .color(k::text3()),
                                    );
                                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                        let tune_resp = k::chip_icon(
                                            ui,
                                            Icon::Tune,
                                            "Filter & sort",
                                            self.show_sort_menu,
                                            k::text(),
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
                                        let cur_vm = self.s.view_mode();
                                        let view_ic = if cur_vm.is_card_layout() { Icon::Grid } else { Icon::List };
                                        if k::chip_icon(ui, view_ic, cur_vm.label(), false, k::text()).clicked() {
                                            let next = if cur_vm.is_card_layout() { VideoViewMode::List } else { VideoViewMode::Grid };
                                            self.s.set_view_mode(next);
                                            self.s.save();
                                        }
                                    });
                                });
                                ui.add_space(6.0);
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
                                    let mut display_drives = drives.clone();
                                    let sort_mode = self.s.sort;
                                    let sort_desc = self.s.sort_desc;
                                    display_drives.sort_by(|a, b| {
                                        let ord = match sort_mode {
                                            SortMode::Name => media::natural_cmp(&a.label, &b.label),
                                            SortMode::Date => b.has_new.cmp(&a.has_new).then_with(|| b.video_count.cmp(&a.video_count)),
                                            SortMode::Size => b.total_size.cmp(&a.total_size),
                                            SortMode::Length => b.video_count.cmp(&a.video_count).then_with(|| b.folder_count.cmp(&a.folder_count)),
                                        }
                                        .then_with(|| media::natural_cmp(&a.short_tag, &b.short_tag));
                                        if sort_desc { ord.reverse() } else { ord }
                                    });

                                    if self.s.view_mode().is_card_layout() {
                                        let gap = 12.0;
                                        let cols = grid_cols(content_w, 240.0, gap, 4);
                                        let card_w = ((content_w - gap * (cols - 1) as f32) / cols as f32).floor();
                                        for chunk in display_drives.chunks(cols) {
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
                                    } else {
                                        for d in &display_drives {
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
                                                    drive_list_row(ui, &d.short_tag, &d.label, &meta, share, d.has_new).clicked()
                                                })
                                                .inner;
                                            if clicked {
                                                self.explorer_dir = Some(d.root.clone());
                                            }
                                            ui.add_space(6.0);
                                        }
                                        ui.add_space(4.0);
                                    }
                                }

                                if self.search.is_empty() {
                                    ui.add_space(6.0);
                                    k::section(ui, "OPEN & STREAM");
                                    if let Some(clip) = self.downloader_clip_candidate.clone() {
                                        let plat = crate::link_downloader::classify_url(&clip);
                                        k::bento_frame().show(ui, |ui| {
                                            ui.horizontal_wrapped(|ui| {
                                                ui.spacing_mut().item_spacing = vec2(8.0, 6.0);
                                                ui.label(
                                                    RichText::new(format!(
                                                        "Link detected in clipboard ({}): {}",
                                                        plat.label(),
                                                        k::ellipsize(&clip, 54)
                                                    ))
                                                    .size(12.0)
                                                    .family(k::semibold())
                                                    .color(k::text()),
                                                );
                                                if k::chip_icon(
                                                    ui,
                                                    Icon::Download,
                                                    "Inspect & Download",
                                                    true,
                                                    k::pill_text(),
                                                )
                                                .clicked()
                                                {
                                                    self.downloader_url_input = clip.clone();
                                                    self.inspect_link_or_playlist(&clip, ui.ctx());
                                                    self.switch_home_view(HomeViewTab::Downloader);
                                                }
                                                if k::chip(ui, "Dismiss", false).clicked() {
                                                    self.downloader_clip_dismissed = Some(clip);
                                                    self.downloader_clip_candidate = None;
                                                }
                                            });
                                        });
                                        ui.add_space(8.0);
                                    }
                                    let stream_sub = if self.s.recent_streams.is_empty() {
                                        "URL, HLS & live streams".to_string()
                                    } else {
                                        format!("{} recent stream(s)", self.s.recent_streams.len())
                                    };
                                    let dl_sub = if self.download_jobs.is_empty() {
                                        "Links & multi-site queue".to_string()
                                    } else {
                                        format!("{} job(s) in queue", self.download_jobs.len())
                                    };
                                    let st_sub = if self.status_items.is_empty() {
                                        "WhatsApp & hidden media".to_string()
                                    } else {
                                        format!("{} status item(s) ready", self.status_items.len())
                                    };
                                    if content_w >= 640.0 {
                                        let half_w = ((content_w - 12.0) * 0.5).floor();
                                        ui.horizontal(|ui| {
                                            ui.spacing_mut().item_spacing.x = 12.0;
                                            ui.allocate_ui(vec2(half_w, 72.0), |ui| {
                                                k::bento_frame().show(ui, |ui| {
                                                    ui.set_width((half_w - 32.0).max(140.0));
                                                    if k::settings_nav_row_colored(ui, Icon::Folder, k::accent(), "Open Local File", "Pick any video from PC or drive").clicked() {
                                                        self.pick_open_file();
                                                    }
                                                });
                                            });
                                            ui.allocate_ui(vec2(half_w, 72.0), |ui| {
                                                k::bento_frame().show(ui, |ui| {
                                                    ui.set_width((half_w - 32.0).max(140.0));
                                                    if k::settings_nav_row_colored(ui, Icon::Link, k::accent(), "Network Stream", &stream_sub).clicked() {
                                                        self.show_url = true;
                                                    }
                                                });
                                            });
                                        });
                                        ui.add_space(8.0);
                                        ui.horizontal(|ui| {
                                            ui.spacing_mut().item_spacing.x = 12.0;
                                            ui.allocate_ui(vec2(half_w, 72.0), |ui| {
                                                k::bento_frame().show(ui, |ui| {
                                                    ui.set_width((half_w - 32.0).max(140.0));
                                                    if k::settings_nav_row_colored(ui, Icon::Download, k::accent(), "Universal Link Downloader", &dl_sub).clicked() {
                                                        self.switch_home_view(HomeViewTab::Downloader);
                                                    }
                                                });
                                            });
                                            ui.allocate_ui(vec2(half_w, 72.0), |ui| {
                                                k::bento_frame().show(ui, |ui| {
                                                    ui.set_width((half_w - 32.0).max(140.0));
                                                    if k::settings_nav_row_colored(ui, Icon::Camera, k::accent(), "Status Saver", &st_sub).clicked() {
                                                        self.switch_home_view(HomeViewTab::StatusSaver);
                                                        self.refresh_hidden_and_statuses(ui.ctx());
                                                    }
                                                });
                                            });
                                        });
                                    } else {
                                        k::bento_frame().show(ui, |ui| {
                                            if k::settings_nav_row_colored(ui, Icon::Folder, k::accent(), "Open Local File", "Pick any video from PC or drive").clicked() {
                                                self.pick_open_file();
                                            }
                                            k::bento_divider(ui);
                                            if k::settings_nav_row_colored(ui, Icon::Link, k::accent(), "Network Stream", &stream_sub).clicked() {
                                                self.show_url = true;
                                            }
                                            k::bento_divider(ui);
                                            if k::settings_nav_row_colored(ui, Icon::Download, k::accent(), "Universal Link Downloader", &dl_sub).clicked() {
                                                self.switch_home_view(HomeViewTab::Downloader);
                                            }
                                            k::bento_divider(ui);
                                            if k::settings_nav_row_colored(ui, Icon::Camera, k::accent(), "Status Saver", &st_sub).clicked() {
                                                self.switch_home_view(HomeViewTab::StatusSaver);
                                                self.refresh_hidden_and_statuses(ui.ctx());
                                            }
                                        });
                                    }

                                    ui.add_space(12.0);
                                    k::section(ui, "VAULT & NETWORK");
                                    k::bento_frame().show(ui, |ui| {
                                        let net_sub = if self.s.network_servers.is_empty() {
                                            "SMB, WebDAV & DLNA servers".to_string()
                                        } else {
                                            format!("{} saved share(s)", self.s.network_servers.len())
                                        };
                                        if k::settings_nav_row_colored(ui, Icon::Link, k::accent(), "Network Shares", &net_sub).clicked() {
                                            self.switch_home_view(HomeViewTab::NetworkShares);
                                        }
                                        k::bento_divider(ui);
                                        let pv_sub = if self.private_vault_entries.is_empty() {
                                            "Encrypted DPAPI local vault".to_string()
                                        } else {
                                            format!("{} encrypted item(s)", self.private_vault_entries.len())
                                        };
                                        if k::settings_nav_row_colored(ui, Icon::Lock, k::accent(), "Private Vault", &pv_sub).clicked() {
                                            self.switch_home_view(HomeViewTab::PrivateVault);
                                            self.request_unlock_private_vault(ui.ctx());
                                        }
                                        k::bento_divider(ui);
                                        let rb_sub = if self.recycle_bin_entries.is_empty() {
                                            "Empty · 30-day recovery".to_string()
                                        } else {
                                            format!("{} recoverable item(s)", self.recycle_bin_entries.len())
                                        };
                                        if k::settings_nav_row_colored(ui, Icon::Trash, k::accent(), "Recycle Bin", &rb_sub).clicked() {
                                            self.refresh_recycle_bin();
                                            self.switch_home_view(HomeViewTab::RecycleBin);
                                        }
                                    });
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
                                    for (idx, f) in slice.iter().enumerate() {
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
                                        if idx + 1 < slice.len() {
                                            k::echo_hairline(ui, 64.0);
                                        }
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
                                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                        let tune_resp = k::chip_icon(
                                            ui,
                                            Icon::Tune,
                                            "Filter & sort",
                                            self.show_sort_menu,
                                            k::text(),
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
                                    });
                                });
                                ui.add_space(8.0);
                                let list: Vec<usize> = self.visible_items().into_iter().take(self.flat_limit).collect();
                                let view_mode = self.s.view_mode();
                                self.render_video_indices(ui, &list, view_mode, content_w, &cur, &mut open, &mut action_to_run);
                            }
                        }

                        HomeViewTab::AllVideos => {
                            let mut list = self.visible_items();
                            match self.home_category {
                                LibraryCategory::All => {}
                                LibraryCategory::Watching => {
                                    list.retain(|&i| self.s.resume.get(&self.items[i].key).copied().unwrap_or(0.0) > 1.0);
                                }
                                LibraryCategory::Favorites => {
                                    list.retain(|&i| self.s.favorites.contains(&self.items[i].key));
                                }
                            }
                            let total_l = list.len();
                            if list.is_empty() && self.scan_rx.is_none() {
                                ui.add_space(12.0);
                                let (empty_icon, empty_title, empty_sub) = match self.home_category {
                                    LibraryCategory::Favorites => (Icon::StarOutline, "No Favorites Yet", "Star any video or right-click to keep it pinned here."),
                                    LibraryCategory::Watching => (Icon::Clock, "Nothing In Progress", "Videos you start watching will appear here with saved progress."),
                                    LibraryCategory::All => (Icon::Search, "No Matching Videos", "Try clearing your search, switching categories, or adding a folder."),
                                };
                                k::empty_state_card(ui, empty_icon, empty_title, empty_sub);
                            } else {
                                let total_bytes: u64 = list.iter().map(|&i| self.items[i].size).sum();
                                let sec_title = if self.home_category == LibraryCategory::All {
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

                        HomeViewTab::StatusSaver => {
                            self.render_status_saver_view(ui);
                        }

                        HomeViewTab::HiddenStatus => {
                            self.render_hidden_media_view(ui);
                        }

                        HomeViewTab::WatchTogether | HomeViewTab::Settings => {}
                    }
                });
            });

            self.quick_actions_panel(ui, actions_anchor, just_opened_actions, has_rail);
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

    fn render_status_saver_view(&mut self, ui: &mut Ui) {
        let saved_dir = crate::hidden_status::default_saved_status_dir();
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
            if k::chip_icon(ui, Icon::Folder, "Saved Folder", false, k::text()).clicked() {
                let _ = std::fs::create_dir_all(&saved_dir);
                self.go_explorer_dir(Some(saved_dir.clone()));
            }
        });
        ui.add_space(6.0);
        ui.label(
            RichText::new(format!("Saving statuses to: {}", saved_dir.display()))
                .size(11.5)
                .color(k::text3()),
        );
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
            return;
        }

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

    fn render_hidden_media_view(&mut self, ui: &mut Ui) {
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
            if k::chip_icon(ui, Icon::Camera, "Open Status Saver", false, k::text()).clicked() {
                self.switch_home_view(HomeViewTab::StatusSaver);
                self.refresh_hidden_and_statuses(ui.ctx());
            }
        });
        ui.add_space(crate::gx_tokens::spacing::S10);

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
            classify_url, default_downloads_dir, extract_first_http_url, is_probable_playlist_url,
            looks_like_http_url, normalize_input_url, read_clipboard_text, DownloadMode,
            DownloadQuality, MediaAssetKind,
        };

        let out_dir = self
            .s
            .download_dir
            .clone()
            .unwrap_or_else(default_downloads_dir);

        // Top Mode Switcher: Link / Paste URL vs In-App Browser
        k::bento_frame().show(ui, |ui| {
            ui.horizontal_wrapped(|ui| {
                ui.spacing_mut().item_spacing = vec2(8.0, 6.0);
                if k::chip_icon(
                    ui,
                    Icon::Link,
                    "Link / Paste URL",
                    !self.downloader_tab_browser,
                    if !self.downloader_tab_browser {
                        k::pill_text()
                    } else {
                        k::text()
                    },
                )
                .clicked()
                {
                    self.downloader_tab_browser = false;
                    self.browser_webview.hide();
                }
                let br_lbl = if self.browser_captured_assets.is_empty() {
                    "In-App Browser".to_string()
                } else {
                    format!("In-App Browser ({})", self.browser_captured_assets.len())
                };
                if k::chip_icon(
                    ui,
                    Icon::Compass,
                    &br_lbl,
                    self.downloader_tab_browser,
                    if self.downloader_tab_browser {
                        k::pill_text()
                    } else {
                        k::text()
                    },
                )
                .clicked()
                {
                    self.downloader_tab_browser = true;
                    self.stop_downloader_preview();
                }
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    ui.label(
                        RichText::new("Downloads videos, images, audio & files")
                            .size(11.5)
                            .color(k::text3()),
                    );
                });
            });
        });
        ui.add_space(crate::gx_tokens::spacing::S10);

        if self.downloader_tab_browser {
            self.render_downloader_browser_view(ui);
            self.render_download_queue_section(ui);
            return;
        }
        self.browser_webview.hide();

        // Clipboard Auto-Detect Banner
        if let Some(clip) = self.downloader_clip_candidate.clone() {
            let already_loaded = self
                .detected_playlist
                .as_ref()
                .is_some_and(|d| d.source_url == clip);
            if clip != self.downloader_url_input.trim() && !already_loaded {
                let clip_plat = classify_url(&clip);
                k::bento_frame().show(ui, |ui| {
                    ui.horizontal_wrapped(|ui| {
                        ui.spacing_mut().item_spacing = vec2(8.0, 6.0);
                        ui.label(
                            RichText::new(format!(
                                "Clipboard Link Detected · {}",
                                clip_plat.label()
                            ))
                            .size(12.5)
                            .family(k::semibold())
                            .color(k::text()),
                        );
                        ui.label(
                            RichText::new(k::ellipsize(&clip, 56))
                                .size(11.5)
                                .color(k::text2()),
                        );
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            if k::chip(ui, "Dismiss", false).clicked() {
                                self.downloader_clip_dismissed = Some(clip.clone());
                                self.downloader_clip_candidate = None;
                            }
                            if k::chip_icon(ui, Icon::Play, "Watch", false, k::text()).clicked() {
                                self.open_media(clip.clone(), clip_plat.label().to_string());
                            }
                            if k::chip_icon(
                                ui,
                                Icon::Search,
                                "Load & Inspect",
                                true,
                                k::pill_text(),
                            )
                            .clicked()
                            {
                                self.downloader_url_input = clip.clone();
                                self.inspect_link_or_playlist(&clip, ui.ctx());
                            }
                        });
                    });
                });
                ui.add_space(crate::gx_tokens::spacing::S10);
            }
        }

        // Main Universal Input Card
        k::bento_frame().show(ui, |ui| {
            ui.horizontal(|ui| {
                ui.label(
                    RichText::new("Universal Link Downloader")
                        .size(crate::gx_tokens::typography::HEADLINE.size)
                        .family(k::semibold())
                        .color(k::text()),
                );
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    let eng_badge = if self.yt_dlp_available {
                        "yt-dlp + Native + FFmpeg"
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
                RichText::new("Auto-detects pasted or clipboard links across YouTube, Instagram, TikTok, Pinterest, X, Reddit, Vimeo, Dailymotion, HLS (.m3u8), DASH (.mpd), and direct media.")
                    .size(crate::gx_tokens::typography::FOOTNOTE.size)
                    .color(k::text2()),
            );
            ui.add_space(8.0);

            let w = ui.available_width();
            let mut input_buf = self.downloader_url_input.clone();
            let input_resp = k::text_input_box(
                ui,
                &mut input_buf,
                "Paste any video, reel, playlist, or audio link — auto-inspects automatically",
                w,
            );
            if input_resp.changed() {
                self.on_downloader_input_changed(input_buf);
            }
            ui.add_space(8.0);

            if let Some(norm) = normalize_input_url(&self.downloader_url_input) {
                let kind = classify_url(&norm);
                let is_pl = is_probable_playlist_url(&norm);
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
                    if self.downloader_inspecting {
                        ui.label(
                            RichText::new("· Inspecting qualities…")
                                .size(12.0)
                                .color(k::text3()),
                        );
                    }
                });
                ui.add_space(6.0);
            }

            ui.horizontal_wrapped(|ui| {
                ui.spacing_mut().item_spacing = vec2(8.0, 6.0);
                let valid = looks_like_http_url(&self.downloader_url_input);
                let inspect_lbl = if self.downloader_inspecting {
                    "Inspecting…"
                } else if self.detected_playlist.is_some() {
                    "Refresh Qualities"
                } else {
                    "Inspect Link"
                };
                if k::chip_icon(ui, Icon::Search, inspect_lbl, false, k::text()).clicked()
                    && valid
                    && !self.downloader_inspecting
                {
                    let u = self.downloader_url_input.clone();
                    self.inspect_link_or_playlist(&u, ui.ctx());
                }
                if k::chip_icon(ui, Icon::Copy, "Paste Clipboard", false, k::text()).clicked() {
                    if let Some(clip) = read_clipboard_text().and_then(|c| extract_first_http_url(&c)) {
                        self.downloader_url_input = clip.clone();
                        self.inspect_link_or_playlist(&clip, ui.ctx());
                    } else {
                        self.toast("No http/https link found on clipboard".into());
                    }
                }
                if !self.downloader_url_input.is_empty()
                    && k::chip_icon(ui, Icon::Close, "Clear", false, k::text()).clicked()
                {
                    self.downloader_url_input.clear();
                    self.detected_playlist = None;
                    self.downloader_thumb = None;
                    self.downloader_error = None;
                    self.stop_downloader_preview();
                }
                if self.detected_playlist.is_none() && valid {
                    if k::chip_icon(ui, Icon::Download, "Quick Download", true, k::pill_text())
                        .clicked()
                    {
                        let u = self.downloader_url_input.clone();
                        self.enqueue_link_download(&u, "", self.downloader_quality, ui.ctx());
                    }
                    if k::chip_icon(ui, Icon::Play, "Watch URL", false, k::text()).clicked() {
                        let u = normalize_input_url(&self.downloader_url_input)
                            .unwrap_or_else(|| self.downloader_url_input.trim().to_string());
                        let title = u.rsplit('/').next().unwrap_or("Stream").to_string();
                        self.open_media(u, title);
                    }
                }
                if k::chip_icon(ui, Icon::Compass, "Open in Browser", false, k::text()).clicked()
                    && valid
                {
                    let u = normalize_input_url(&self.downloader_url_input)
                        .unwrap_or_else(|| self.downloader_url_input.trim().to_string());
                    self.browser_url_input = u.clone();
                    self.browser_captured_assets.clear();
                    self.browser_webview.navigate(&u);
                    self.downloader_tab_browser = true;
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

        // Rich Inspected Media Card (Video Preview + Multi Video & Audio Quality Picker + Playlist)
        if let Some(mut info) = self.detected_playlist.take() {
            ui.add_space(crate::gx_tokens::spacing::S12);
            let mut keep_card = true;
            let mut trigger_download_current = false;
            let mut play_request: Option<(String, String, Vec<String>, Option<String>)> = None;
            let mut preview_toggle_url: Option<(String, Option<String>)> = None;
            let mut download_items: Vec<(String, String)> = Vec::new();

            if !info.video_qualities.is_empty()
                && self.downloader_selected_video_idx >= info.video_qualities.len()
            {
                self.downloader_selected_video_idx = 0;
            }
            if !info.audio_qualities.is_empty()
                && self.downloader_selected_audio_idx >= info.audio_qualities.len()
            {
                self.downloader_selected_audio_idx = 0;
            }

            let active_video_opt = info
                .video_qualities
                .get(self.downloader_selected_video_idx)
                .cloned();
            let active_audio_opt = info
                .audio_qualities
                .get(self.downloader_selected_audio_idx)
                .cloned();
            let active_stream_url = active_video_opt
                .as_ref()
                .map(|v| v.stream_url.clone())
                .or_else(|| info.direct_media_url.clone())
                .unwrap_or_else(|| info.source_url.clone());
            let active_audio_url = active_video_opt
                .as_ref()
                .and_then(|v| v.audio_stream_url.clone())
                .or_else(|| active_audio_opt.as_ref().and_then(|a| a.stream_url.clone()))
                .or_else(|| info.preview_audio_url.clone());
            let active_headers = active_video_opt
                .as_ref()
                .filter(|v| !v.http_headers.is_empty())
                .map(|v| v.http_headers.clone())
                .unwrap_or_else(|| info.http_headers.clone());

            k::bento_frame().show(ui, |ui| {
                // Header row with title, metadata badges, and dismiss button
                ui.horizontal(|ui| {
                    ui.vertical(|ui| {
                        ui.horizontal_wrapped(|ui| {
                            ui.spacing_mut().item_spacing = vec2(6.0, 4.0);
                            ui.label(
                                RichText::new(if info.is_playlist {
                                    format!(
                                        "{} · Playlist ({} items)",
                                        info.platform.label(),
                                        info.entries.len()
                                    )
                                } else {
                                    format!("{} · {}", info.platform.label(), info.extractor_badge)
                                })
                                .size(12.0)
                                .family(k::semibold())
                                .color(k::text2()),
                            );
                            if let Some(d) = info.duration_s {
                                ui.label(
                                    RichText::new(format!("· {}", k::fmt_time(d)))
                                        .size(12.0)
                                        .color(k::text3()),
                                );
                            }
                            if let Some(author) = &info.author {
                                ui.label(
                                    RichText::new(format!("· {author}"))
                                        .size(12.0)
                                        .color(k::text3()),
                                );
                            }
                        });
                        ui.add_space(2.0);
                        ui.label(
                            RichText::new(&info.title)
                                .size(15.5)
                                .family(k::semibold())
                                .color(k::text()),
                        );
                        if let Some(note) = &info.note {
                            ui.label(RichText::new(note).size(11.5).color(k::text3()));
                        }
                    });
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        if k::chip(ui, "Dismiss", false).clicked() {
                            keep_card = false;
                        }
                    });
                });
                ui.add_space(10.0);

                // Two-column hero: 16:9 Media Preview Stage + Multi-Quality Selector
                let wide = ui.available_width() >= 760.0;
                let preview_w = if wide {
                    360.0
                } else {
                    ui.available_width().min(520.0)
                };

                if wide {
                    ui.horizontal(|ui| {
                        ui.spacing_mut().item_spacing.x = 16.0;
                        ui.allocate_ui(vec2(preview_w, 260.0), |ui| {
                            ui.vertical(|ui| {
                                self.render_downloader_preview_stage(
                                    ui,
                                    preview_w,
                                    &info.title,
                                    &active_stream_url,
                                    active_audio_url.as_deref(),
                                    &active_headers,
                                    &mut preview_toggle_url,
                                    &mut play_request,
                                );
                            });
                        });
                        ui.vertical(|ui| {
                            self.render_downloader_quality_controls(
                                ui,
                                &info,
                                active_video_opt.as_ref(),
                                &active_stream_url,
                                active_audio_url.as_deref(),
                                &active_headers,
                                &mut trigger_download_current,
                                &mut play_request,
                            );
                        });
                    });
                } else {
                    self.render_downloader_preview_stage(
                        ui,
                        preview_w,
                        &info.title,
                        &active_stream_url,
                        active_audio_url.as_deref(),
                        &active_headers,
                        &mut preview_toggle_url,
                        &mut play_request,
                    );
                    ui.add_space(10.0);
                    self.render_downloader_quality_controls(
                        ui,
                        &info,
                        active_video_opt.as_ref(),
                        &active_stream_url,
                        active_audio_url.as_deref(),
                        &active_headers,
                        &mut trigger_download_current,
                        &mut play_request,
                    );
                }

                // Multi-entry Playlist list (when playlist or multiple extracted candidates exist)
                if info.is_playlist || info.entries.len() > 1 {
                    ui.add_space(10.0);
                    k::bento_divider(ui);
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
                            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                if k::chip_icon(ui, Icon::Download, "", false, k::text()).clicked()
                                {
                                    download_items.push((entry.url.clone(), entry.title.clone()));
                                }
                                if k::chip_icon(ui, Icon::Play, "", false, k::text()).clicked() {
                                    play_request = Some((
                                        entry.url.clone(),
                                        entry.title.clone(),
                                        info.http_headers.clone(),
                                        None,
                                    ));
                                }
                            });
                        });
                    }
                }

                // Detected Page Assets (Videos, Images, Audio, Files)
                if !info.detected_assets.is_empty() {
                    ui.add_space(10.0);
                    k::bento_divider(ui);
                    ui.add_space(8.0);
                    let mut filter = self.downloader_asset_filter;
                    let (asset_downloads, asset_play) = Self::render_detected_assets_panel(
                        ui,
                        "DETECTED PAGE MEDIA & FILES",
                        &mut info.detected_assets,
                        &mut filter,
                        false,
                    );
                    self.downloader_asset_filter = filter;
                    for a in asset_downloads {
                        self.enqueue_detected_asset(&a, ui.ctx());
                    }
                    if let Some((u, t, headers)) = asset_play {
                        play_request = Some((u, t, headers, None));
                    }
                }
            });

            if trigger_download_current {
                let is_non_video_only = info.video_qualities.is_empty()
                    && info.audio_qualities.is_empty()
                    && !info.detected_assets.is_empty()
                    && !info
                        .detected_assets
                        .iter()
                        .any(|a| a.kind == MediaAssetKind::Video);
                if is_non_video_only {
                    for asset in &info.detected_assets {
                        self.enqueue_detected_asset(asset, ui.ctx());
                    }
                } else {
                    let effective_q = if self.downloader_mode == DownloadMode::AudioOnly {
                        DownloadQuality::AudioOnly
                    } else {
                        self.downloader_quality
                    };
                    self.enqueue_link_download_with_options(
                        &info.source_url,
                        &info.title,
                        self.downloader_mode,
                        effective_q,
                        active_video_opt,
                        self.downloader_audio_preset,
                        active_audio_opt,
                        self.downloader_audio_format,
                        self.downloader_video_format,
                        active_headers,
                        ui.ctx(),
                    );
                }
            }
            if let Some((pv_u, pv_aud)) = preview_toggle_url {
                if self.downloader_preview_active {
                    self.stop_downloader_preview();
                } else {
                    self.start_downloader_preview(&pv_u, pv_aud.as_deref(), ui.ctx());
                }
            }
            if keep_card {
                self.detected_playlist = Some(info);
            } else {
                self.stop_downloader_preview();
            }
            for (u, t) in download_items {
                self.enqueue_link_download(&u, &t, self.downloader_quality, ui.ctx());
            }
            if let Some((u, t, headers, ext_aud)) = play_request {
                self.open_media_with_options(u, t, headers, ext_aud);
            }
        }

        self.render_download_queue_section(ui);
    }

    fn render_downloader_browser_view(&mut self, ui: &mut Ui) {
        use crate::link_downloader::MediaAssetKind;

        let ctx = ui.ctx().clone();
        let bm_id = egui::Id::new("gx-dl-browser-bookmarks");
        let drawer_id = egui::Id::new("gx-dl-browser-media-drawer");
        let mut show_bookmarks = ctx
            .data(|d| d.get_temp::<bool>(bm_id))
            .unwrap_or_else(|| self.browser_url_input.trim().is_empty());
        let mut show_media_drawer = ctx
            .data(|d| d.get_temp::<bool>(drawer_id))
            .unwrap_or(!self.browser_captured_assets.is_empty());
        if !self.browser_captured_assets.is_empty() && !ctx.data(|d| d.get_temp::<bool>(drawer_id.with("manual")).unwrap_or(false)) {
            show_media_drawer = true;
        }

        let bar_bg = if k::is_dark() { Color32::BLACK } else { k::bg() };
        let field_bg = if k::is_dark() {
            Color32::from_rgb(20, 20, 24)
        } else {
            k::track_neutral()
        };
        let hairline_col = if k::is_dark() {
            Color32::from_rgba_unmultiplied(255, 255, 255, 22)
        } else {
            k::border_subtle()
        };
        let media_btn_lbl = if self.browser_captured_assets.is_empty() {
            "In-App Browser".to_string()
        } else {
            format!("In-App Browser ({})", self.browser_captured_assets.len())
        };

        let total_rect = ui.available_rect_before_wrap();
        ui.painter().rect_filled(total_rect, 0.0, bar_bg);

        // Compact Top Omnibox Chrome Bar
        egui::Frame::new()
            .fill(bar_bg)
            .inner_margin(egui::Margin::symmetric(12, 8))
            .show(ui, |ui| {
                ui.horizontal(|ui| {
                    ui.spacing_mut().item_spacing.x = 6.0;
                    if k::icon_button(ui, Icon::Back, 34.0, false, "Back to Link / Paste URL")
                        .clicked()
                    {
                        self.downloader_tab_browser = false;
                        self.browser_webview.hide();
                    }
                    if ui
                        .add_enabled_ui(self.browser_webview.can_go_back, |ui| {
                            k::icon_button(ui, Icon::Back, 32.0, false, "Browser Back")
                        })
                        .inner
                        .clicked()
                    {
                        self.browser_webview.go_back();
                    }
                    if ui
                        .add_enabled_ui(self.browser_webview.can_go_forward, |ui| {
                            k::icon_button(ui, Icon::Chevron, 32.0, false, "Browser Forward")
                        })
                        .inner
                        .clicked()
                    {
                        self.browser_webview.go_forward();
                    }
                    if k::icon_button(
                        ui,
                        if self.browser_webview.is_loading {
                            Icon::Close
                        } else {
                            Icon::Refresh
                        },
                        32.0,
                        false,
                        if self.browser_webview.is_loading {
                            "Stop"
                        } else {
                            "Reload"
                        },
                    )
                    .clicked()
                    {
                        if self.browser_webview.is_loading {
                            self.browser_webview.stop();
                        } else {
                            self.browser_webview.reload();
                        }
                    }

                    // Pill Omnibox Address Bar
                    let reserved_right = 330.0;
                    let bar_w = (ui.available_width() - reserved_right).max(160.0);
                    let mut enter_pressed = false;
                    egui::Frame::new()
                        .fill(field_bg)
                        .stroke(Stroke::new(1.0, hairline_col))
                        .corner_radius(19.0)
                        .inner_margin(egui::Margin::symmetric(12, 7))
                        .show(ui, |ui| {
                            ui.set_width((bar_w - 24.0).max(120.0));
                            ui.horizontal(|ui| {
                                ui.spacing_mut().item_spacing.x = 7.0;
                                let is_https = self
                                    .browser_url_input
                                    .trim()
                                    .to_ascii_lowercase()
                                    .starts_with("https://");
                                let (ic_r, _) =
                                    ui.allocate_exact_size(vec2(14.0, 14.0), Sense::hover());
                                k::paint_icon(
                                    ui.painter(),
                                    if is_https { Icon::Lock } else { Icon::Compass },
                                    ic_r,
                                    k::text2(),
                                );
                                let r = ui.add(
                                    egui::TextEdit::singleline(&mut self.browser_url_input)
                                        .frame(egui::Frame::NONE)
                                        .hint_text(
                                            RichText::new("Search or enter website URL…")
                                                .color(k::text3()),
                                        )
                                        .desired_width(ui.available_width()),
                                );
                                enter_pressed = r.lost_focus()
                                    && ui.input(|i| i.key_pressed(egui::Key::Enter));
                            });
                        });
                    if enter_pressed {
                        let target = self.browser_url_input.clone();
                        self.browser_captured_assets.clear();
                        show_bookmarks = false;
                        ctx.data_mut(|d| {
                            d.insert_temp(bm_id, false);
                            d.insert_temp(drawer_id.with("manual"), false);
                        });
                        self.browser_webview.navigate(&target);
                    }

                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        ui.spacing_mut().item_spacing.x = 6.0;
                        if k::icon_button(
                            ui,
                            Icon::Bookmark,
                            32.0,
                            show_bookmarks,
                            "Toggle quick bookmarks",
                        )
                        .clicked()
                        {
                            show_bookmarks = !show_bookmarks;
                            ctx.data_mut(|d| d.insert_temp(bm_id, show_bookmarks));
                        }
                        if k::chip_icon(
                            ui,
                            Icon::Download,
                            &media_btn_lbl,
                            show_media_drawer || !self.browser_captured_assets.is_empty(),
                            if show_media_drawer || !self.browser_captured_assets.is_empty() {
                                k::pill_text()
                            } else {
                                k::text()
                            },
                        )
                        .clicked()
                        {
                            show_media_drawer = !show_media_drawer;
                            ctx.data_mut(|d| {
                                d.insert_temp(drawer_id, show_media_drawer);
                                d.insert_temp(drawer_id.with("manual"), true);
                            });
                        }
                        if k::chip_icon(ui, Icon::Search, "Scan Page", false, k::text()).clicked() {
                            self.browser_webview.scan_page();
                        }
                    });
                });
            });

        // Subtle loading indicator / hairline separator under top omnibox
        let (sep_r, _) = ui.allocate_exact_size(vec2(ui.available_width(), 2.0), Sense::hover());
        if self.browser_webview.is_loading {
            ui.painter().rect_filled(sep_r, 0.0, k::accent().gamma_multiply(0.35));
            let pulse = ((ui.input(|i| i.time) as f32 * 1.4).sin() * 0.5 + 0.5).clamp(0.15, 0.9);
            let prog = Rect::from_min_size(sep_r.min, vec2(sep_r.width() * pulse, 2.0));
            ui.painter().rect_filled(prog, 0.0, k::accent());
            ui.ctx().request_repaint();
        } else {
            ui.painter().line_segment(
                [sep_r.left_center(), sep_r.right_center()],
                Stroke::new(1.0, hairline_col.gamma_multiply(0.75)),
            );
        }

        // Collapsible Quick Bookmarks Strip
        if show_bookmarks {
            egui::Frame::new()
                .fill(if k::is_dark() {
                    Color32::from_rgb(10, 10, 13)
                } else {
                    k::bg_grouped()
                })
                .inner_margin(egui::Margin::symmetric(12, 7))
                .show(ui, |ui| {
                    ui.horizontal_wrapped(|ui| {
                        ui.spacing_mut().item_spacing = vec2(6.0, 4.0);
                        for (label, url) in [
                            ("DuckDuckGo", "https://duckduckgo.com"),
                            ("YouTube", "https://www.youtube.com"),
                            ("Pinterest", "https://www.pinterest.com"),
                            ("Instagram", "https://www.instagram.com"),
                            ("Reddit", "https://www.reddit.com"),
                            ("Wikimedia", "https://commons.wikimedia.org"),
                        ] {
                            let active_site = self
                                .browser_url_input
                                .trim()
                                .to_ascii_lowercase()
                                .starts_with(url);
                            if k::chip(ui, label, active_site).clicked() {
                                self.browser_url_input = url.to_string();
                                self.browser_captured_assets.clear();
                                show_bookmarks = false;
                                ctx.data_mut(|d| {
                                    d.insert_temp(bm_id, false);
                                    d.insert_temp(drawer_id.with("manual"), false);
                                });
                                self.browser_webview.navigate(url);
                            }
                        }
                        if !self.browser_webview.current_title.is_empty() {
                            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                ui.label(
                                    RichText::new(k::ellipsize(
                                        &self.browser_webview.current_title,
                                        48,
                                    ))
                                    .size(11.0)
                                    .color(k::text3()),
                                );
                            });
                        }
                    });
                });
            let (bsep, _) = ui.allocate_exact_size(vec2(ui.available_width(), 1.0), Sense::hover());
            ui.painter().line_segment(
                [bsep.left_center(), bsep.right_center()],
                Stroke::new(1.0, hairline_col.gamma_multiply(0.75)),
            );
        }

        // Compute dynamic heights so WebView2 fills ALL remaining space edge-to-edge
        let drawer_h = if show_media_drawer {
            (ui.available_height() * 0.34).clamp(180.0, 310.0)
        } else {
            0.0
        };
        let host_w = ui.available_width().max(260.0);
        let host_h = (ui.available_height() - drawer_h).max(200.0);

        // Modal blocker check so native WebView2 HWND never covers egui dialogs
        let modal_blocking = self.show_url
            || self.show_update_dialog
            || self.show_current_update
            || self.show_home_jam_sheet
            || self.show_actions_menu
            || self.show_sort_menu
            || self.show_new_folder;

        let (rect, _) = ui.allocate_exact_size(vec2(host_w, host_h), Sense::hover());
        ui.painter().rect_filled(rect, 0.0, Color32::BLACK);
        if let Some(err) = &self.browser_webview.init_error {
            ui.painter().text(
                rect.center(),
                Align2::CENTER_CENTER,
                err,
                FontId::proportional(13.0),
                k::sys_red(),
            );
            self.browser_webview.hide();
        } else if modal_blocking {
            self.browser_webview.hide();
        } else {
            let ppp = ui.ctx().pixels_per_point();
            let x = (rect.min.x * ppp).round() as i32;
            let y = (rect.min.y * ppp).round() as i32;
            let w = (rect.width() * ppp).round() as i32;
            let h = (rect.height() * ppp).round() as i32;
            self.browser_webview
                .set_visible_and_bounds(true, x, y, w, h);
            if cfg!(not(windows)) || !self.browser_webview.is_loading {
                ui.painter().text(
                    rect.center(),
                    Align2::CENTER_CENTER,
                    "WebView2 Browser Surface",
                    FontId::proportional(12.5),
                    k::text3(),
                );
            }
        }

        // Collapsible Bottom Captured Media Drawer (obsidian #111114 surface)
        if show_media_drawer {
            let (dsep, _) = ui.allocate_exact_size(vec2(ui.available_width(), 1.0), Sense::hover());
            ui.painter().line_segment(
                [dsep.left_center(), dsep.right_center()],
                Stroke::new(1.0, hairline_col.gamma_multiply(0.75)),
            );
            let drawer_bg = if k::is_dark() {
                Color32::from_rgb(17, 17, 20)
            } else {
                k::card()
            };
            egui::Frame::new()
                .fill(drawer_bg)
                .inner_margin(egui::Margin::symmetric(16, 10))
                .show(ui, |ui| {
                    ui.set_min_height((drawer_h - 21.0).max(120.0));
                    ui.set_max_height((drawer_h - 21.0).max(120.0));
                    let mut filter = self.browser_asset_filter;
                    let mut clear_clicked = false;
                    ui.horizontal(|ui| {
                        ui.label(
                            RichText::new("Browser Capture Sniffer")
                                .size(13.0)
                                .family(k::semibold())
                                .color(k::text()),
                        );
                        if !self.browser_captured_assets.is_empty() {
                            ui.label(
                                RichText::new(format!(
                                    "· {} detected",
                                    self.browser_captured_assets.len()
                                ))
                                .size(12.0)
                                .color(k::text2()),
                            );
                        }
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            ui.spacing_mut().item_spacing.x = 6.0;
                            if k::icon_button(ui, Icon::Close, 28.0, false, "Hide capture drawer")
                                .clicked()
                            {
                                show_media_drawer = false;
                                ctx.data_mut(|d| {
                                    d.insert_temp(drawer_id, false);
                                    d.insert_temp(drawer_id.with("manual"), true);
                                });
                            }
                            if !self.browser_captured_assets.is_empty()
                                && k::chip(ui, "Clear", false).clicked()
                            {
                                clear_clicked = true;
                            }
                            if k::chip_icon(ui, Icon::Refresh, "Rescan", false, k::text()).clicked()
                            {
                                self.browser_webview.scan_page();
                            }
                        });
                    });
                    if clear_clicked {
                        self.browser_captured_assets.clear();
                    }
                    ui.add_space(6.0);
                    egui::ScrollArea::vertical()
                        .id_salt("gx-dl-browser-drawer-scroll")
                        .auto_shrink([false, false])
                        .show(ui, |ui| {
                            if self.browser_captured_assets.is_empty() {
                                ui.label(
                                    RichText::new("Browse any page above — videos, images, audio, and files appear here automatically for one-click or batch download.")
                                        .size(12.0)
                                        .color(k::text2()),
                                );
                            } else {
                                let (downloads, play_req) = Self::render_detected_assets_panel(
                                    ui,
                                    "CAPTURED IN BROWSER",
                                    &mut self.browser_captured_assets,
                                    &mut filter,
                                    true,
                                );
                                self.browser_asset_filter = filter;
                                for a in downloads {
                                    self.enqueue_detected_asset(&a, ui.ctx());
                                }
                                if let Some((u, t, headers)) = play_req {
                                    self.open_media_with_options(u, t, headers, None);
                                }
                            }
                            let _ = MediaAssetKind::Video;
                        });
                });
        }
    }

    fn render_detected_assets_panel(
        ui: &mut Ui,
        heading: &str,
        assets: &mut [crate::link_downloader::DetectedAsset],
        filter: &mut Option<crate::link_downloader::MediaAssetKind>,
        scroll_box: bool,
    ) -> (
        Vec<crate::link_downloader::DetectedAsset>,
        Option<(String, String, Vec<String>)>,
    ) {
        use crate::link_downloader::MediaAssetKind;

        let mut to_download = Vec::new();
        let mut to_play: Option<(String, String, Vec<String>)> = None;

        let total = assets.len();
        let vid_n = assets
            .iter()
            .filter(|a| a.kind == MediaAssetKind::Video)
            .count();
        let img_n = assets
            .iter()
            .filter(|a| a.kind == MediaAssetKind::Image)
            .count();
        let aud_n = assets
            .iter()
            .filter(|a| a.kind == MediaAssetKind::Audio)
            .count();
        let file_n = assets
            .iter()
            .filter(|a| a.kind == MediaAssetKind::File)
            .count();

        ui.horizontal_wrapped(|ui| {
            ui.spacing_mut().item_spacing = vec2(6.0, 4.0);
            ui.label(
                RichText::new(heading)
                    .size(11.5)
                    .family(k::semibold())
                    .color(k::text2()),
            );
            for (kind_opt, lbl) in [
                (None, format!("All ({total})")),
                (Some(MediaAssetKind::Video), format!("Videos ({vid_n})")),
                (Some(MediaAssetKind::Image), format!("Images ({img_n})")),
                (Some(MediaAssetKind::Audio), format!("Audio ({aud_n})")),
                (Some(MediaAssetKind::File), format!("Files ({file_n})")),
            ] {
                if k::chip(ui, &lbl, *filter == kind_opt).clicked() {
                    *filter = kind_opt;
                }
            }
        });
        ui.add_space(6.0);

        let matching_indices: Vec<usize> = assets
            .iter()
            .enumerate()
            .filter(|(_, a)| filter.is_none_or(|f| a.kind == f))
            .map(|(i, _)| i)
            .collect();
        let sel_count = matching_indices
            .iter()
            .filter(|&&i| assets[i].selected)
            .count();

        ui.horizontal_wrapped(|ui| {
            ui.spacing_mut().item_spacing = vec2(6.0, 6.0);
            if k::chip(ui, "Select All", false).clicked() {
                for &i in &matching_indices {
                    assets[i].selected = true;
                }
            }
            if k::chip(ui, "Select None", false).clicked() {
                for &i in &matching_indices {
                    assets[i].selected = false;
                }
            }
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
                for &i in &matching_indices {
                    if assets[i].selected {
                        to_download.push(assets[i].clone());
                    }
                }
            }
            if !matching_indices.is_empty()
                && k::chip_icon(
                    ui,
                    Icon::Download,
                    &format!("Download All ({})", matching_indices.len()),
                    false,
                    k::text(),
                )
                .clicked()
            {
                for &i in &matching_indices {
                    to_download.push(assets[i].clone());
                }
            }
        });
        ui.add_space(6.0);

        let mut draw_rows = |ui: &mut Ui| {
            for &i in matching_indices.iter().take(120) {
                let asset = &mut assets[i];
                ui.horizontal(|ui| {
                    ui.checkbox(&mut asset.selected, "");
                    let icon = match asset.kind {
                        MediaAssetKind::Video => Icon::Movie,
                        MediaAssetKind::Image => Icon::Camera,
                        MediaAssetKind::Audio => Icon::Headphones,
                        MediaAssetKind::File => Icon::Details,
                    };
                    let (r, _) = ui.allocate_exact_size(vec2(18.0, 18.0), Sense::hover());
                    k::paint_icon(ui.painter(), icon, r, k::text2());
                    ui.vertical(|ui| {
                        let dim = match (asset.width, asset.height) {
                            (Some(w), Some(h)) if w > 0 && h > 0 => format!(" · {w}×{h}"),
                            _ => String::new(),
                        };
                        ui.label(
                            RichText::new(k::ellipsize(&asset.title, 54))
                                .size(12.5)
                                .family(k::semibold())
                                .color(k::text()),
                        );
                        ui.label(
                            RichText::new(format!(
                                "{} · {}{} · {} · {}",
                                asset.kind.label(),
                                asset.ext.to_ascii_uppercase(),
                                dim,
                                asset.source,
                                k::ellipsize(&asset.url, 48)
                            ))
                            .size(11.0)
                            .color(k::text3()),
                        );
                    });
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        if k::chip_icon(ui, Icon::Download, "", false, k::text()).clicked() {
                            to_download.push(asset.clone());
                        }
                        if matches!(asset.kind, MediaAssetKind::Video | MediaAssetKind::Audio)
                            && k::chip_icon(ui, Icon::Play, "", false, k::text()).clicked()
                        {
                            to_play = Some((
                                asset.url.clone(),
                                asset.title.clone(),
                                asset.http_headers.clone(),
                            ));
                        }
                    });
                });
            }
        };

        if scroll_box {
            egui::ScrollArea::vertical()
                .id_salt("browser-captured-assets-scroll")
                .max_height(260.0)
                .scroll_bar_visibility(egui::scroll_area::ScrollBarVisibility::AlwaysHidden)
                .show(ui, draw_rows);
        } else {
            draw_rows(ui);
        }

        (to_download, to_play)
    }

    fn render_download_queue_section(&mut self, ui: &mut Ui) {
        use crate::link_downloader::{DownloadStatus, MediaAssetKind};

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
                "Paste any link or open the In-App Browser above to download videos, images, audio, and files.",
            );
            return;
        }

        let mut remove_id: Option<String> = None;
        let mut play_path: Option<(String, String)> = None;
        let mut open_path: Option<PathBuf> = None;
        let mut reveal_dir: Option<PathBuf> = None;
        for job in &self.download_jobs {
            k::bento_frame().show(ui, |ui| {
                ui.horizontal(|ui| {
                    let (r, _) = ui.allocate_exact_size(vec2(30.0, 30.0), Sense::hover());
                    let job_icon = match job.asset_kind {
                        MediaAssetKind::Audio => Icon::Headphones,
                        MediaAssetKind::Image => Icon::Camera,
                        MediaAssetKind::File => Icon::Details,
                        MediaAssetKind::Video => Icon::Download,
                    };
                    k::paint_icon(ui.painter(), job_icon, r, k::text2());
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
                                job.quality_summary,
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
                            DownloadStatus::Downloading
                                | DownloadStatus::Resolving
                                | DownloadStatus::Processing
                        ) {
                            ui.add_space(4.0);
                            let bar = egui::ProgressBar::new(job.progress.clamp(0.0, 1.0))
                                .desired_width(260.0);
                            ui.add(bar);
                        }
                    });
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        match &job.status {
                            DownloadStatus::Completed => {
                                if let Some(p) = &job.output_path {
                                    if matches!(
                                        job.asset_kind,
                                        MediaAssetKind::Video | MediaAssetKind::Audio
                                    ) {
                                        if k::chip_icon(
                                            ui,
                                            Icon::Play,
                                            "Play",
                                            true,
                                            k::pill_text(),
                                        )
                                        .clicked()
                                        {
                                            play_path = Some((
                                                p.to_string_lossy().to_string(),
                                                job.title.clone(),
                                            ));
                                        }
                                    } else if k::chip_icon(
                                        ui,
                                        Icon::Eye,
                                        "Open",
                                        true,
                                        k::pill_text(),
                                    )
                                    .clicked()
                                    {
                                        open_path = Some(p.clone());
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
                            | DownloadStatus::Downloading
                            | DownloadStatus::Processing => {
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
        if let Some(p) = open_path {
            self.open_external_path(&p);
        }
        if let Some(dir) = reveal_dir {
            self.go_explorer_dir(Some(dir));
        }
    }

    #[allow(clippy::too_many_arguments)]
    fn render_downloader_preview_stage(
        &mut self,
        ui: &mut Ui,
        preview_w: f32,
        title: &str,
        active_stream_url: &str,
        active_audio_url: Option<&str>,
        active_headers: &[String],
        preview_toggle_url: &mut Option<(String, Option<String>)>,
        play_request: &mut Option<(String, String, Vec<String>, Option<String>)>,
    ) {
        let h = (preview_w * 9.0 / 16.0).round();
        let (rect, resp) = ui.allocate_exact_size(vec2(preview_w, h), Sense::click());
        let display_tex = if self.downloader_preview_active {
            self.downloader_preview_tex
                .as_ref()
                .or(self.downloader_thumb.as_ref())
        } else {
            self.downloader_thumb.as_ref()
        };
        k::paint_rounded_thumb(ui, rect, 12.0, display_tex, 22.0);
        if !self.downloader_preview_active && self.downloader_thumb.is_none() {
            ui.painter().text(
                pos2(rect.center().x, rect.center().y + 28.0),
                Align2::CENTER_CENTER,
                "Click Preview or Watch in GX Player",
                FontId::proportional(11.5),
                k::text2(),
            );
        } else if self.downloader_preview_active {
            let badge_rect = Rect::from_min_size(rect.min + vec2(10.0, 10.0), vec2(96.0, 22.0));
            ui.painter()
                .rect_filled(badge_rect, 6.0, Color32::from_black_alpha(180));
            ui.painter().text(
                badge_rect.center(),
                Align2::CENTER_CENTER,
                "LIVE PREVIEW",
                FontId::proportional(10.5),
                Color32::WHITE,
            );
        }
        if resp.clicked() {
            *preview_toggle_url = Some((
                active_stream_url.to_string(),
                active_audio_url.map(|s| s.to_string()),
            ));
        }
        ui.add_space(8.0);
        ui.horizontal_wrapped(|ui| {
            ui.spacing_mut().item_spacing = vec2(6.0, 6.0);
            let p_lbl = if self.downloader_preview_active {
                "Stop Preview"
            } else {
                "Inline Preview"
            };
            let p_icon = if self.downloader_preview_active {
                Icon::Pause
            } else {
                Icon::Play
            };
            if k::chip_icon(
                ui,
                p_icon,
                p_lbl,
                self.downloader_preview_active,
                if self.downloader_preview_active {
                    k::pill_text()
                } else {
                    k::text()
                },
            )
            .clicked()
            {
                *preview_toggle_url = Some((
                    active_stream_url.to_string(),
                    active_audio_url.map(|s| s.to_string()),
                ));
            }
            if self.downloader_preview_active {
                let m_icon = if self.downloader_preview_muted {
                    Icon::Mute
                } else {
                    Icon::Volume
                };
                let m_lbl = if self.downloader_preview_muted {
                    "Muted"
                } else {
                    "Sound On"
                };
                if k::chip_icon(ui, m_icon, m_lbl, false, k::text()).clicked() {
                    self.toggle_downloader_preview_mute();
                }
            }
            if k::chip_icon(
                ui,
                Icon::Fullscreen,
                "Watch in Player",
                true,
                k::pill_text(),
            )
            .clicked()
            {
                *play_request = Some((
                    active_stream_url.to_string(),
                    title.to_string(),
                    active_headers.to_vec(),
                    active_audio_url.map(|s| s.to_string()),
                ));
            }
        });
    }

    #[allow(clippy::too_many_arguments)]
    fn render_downloader_quality_controls(
        &mut self,
        ui: &mut Ui,
        info: &crate::link_downloader::UrlInspectionResult,
        active_video_opt: Option<&crate::link_downloader::VideoQualityOption>,
        active_stream_url: &str,
        active_audio_url: Option<&str>,
        active_headers: &[String],
        trigger_download_current: &mut bool,
        play_request: &mut Option<(String, String, Vec<String>, Option<String>)>,
    ) {
        use crate::link_downloader::{
            AudioOutputFormat, AudioQualityPreset, DownloadMode, DownloadQuality, MediaAssetKind,
            PlatformKind, VideoOutputFormat,
        };

        let is_non_video_asset_only = info.video_qualities.is_empty()
            && info.audio_qualities.is_empty()
            && !info.detected_assets.is_empty()
            && !info
                .detected_assets
                .iter()
                .any(|a| a.kind == MediaAssetKind::Video);

        if is_non_video_asset_only {
            let single_kind = if info.detected_assets.len() == 1 {
                Some(info.detected_assets[0].kind)
            } else {
                None
            };
            let cta = match single_kind {
                Some(MediaAssetKind::Image) => "Download Image".to_string(),
                Some(MediaAssetKind::File) => "Download File".to_string(),
                _ => format!("Download All ({})", info.detected_assets.len()),
            };
            ui.label(
                RichText::new(match info.platform {
                    PlatformKind::DirectImage => "Direct Image ready to save.",
                    PlatformKind::DirectFile => "Direct File ready to save.",
                    _ => "Images, audio, or files detected below. Select items or download all.",
                })
                .size(12.5)
                .color(k::text2()),
            );
            ui.add_space(8.0);
            if k::chip_icon(ui, Icon::Download, &cta, true, k::pill_text()).clicked() {
                *trigger_download_current = true;
            }
            return;
        }

        // Mode Tabs: Video vs Audio Only
        ui.horizontal(|ui| {
            ui.label(
                RichText::new("Download Mode:")
                    .size(12.0)
                    .family(k::semibold())
                    .color(k::text2()),
            );
            ui.add_space(6.0);
            for mode in [DownloadMode::Video, DownloadMode::AudioOnly] {
                let icon = match mode {
                    DownloadMode::Video => Icon::Hd,
                    DownloadMode::AudioOnly => Icon::Headphones,
                };
                let active = self.downloader_mode == mode;
                if k::chip_icon(
                    ui,
                    icon,
                    mode.label(),
                    active,
                    if active { k::pill_text() } else { k::text() },
                )
                .clicked()
                {
                    self.downloader_mode = mode;
                }
            }
        });
        ui.add_space(8.0);

        if self.downloader_mode == DownloadMode::Video {
            if !info.video_qualities.is_empty() {
                ui.label(
                    RichText::new("Detected Video Streams (Resolution · Codec · Size):")
                        .size(12.0)
                        .family(k::semibold())
                        .color(k::text2()),
                );
                ui.add_space(4.0);
                ui.horizontal_wrapped(|ui| {
                    ui.spacing_mut().item_spacing = vec2(6.0, 6.0);
                    for (idx, vq) in info.video_qualities.iter().enumerate() {
                        let sel = self.downloader_selected_video_idx == idx;
                        let badge = vq.detail_badge();
                        let chip_lbl = if badge.is_empty() {
                            vq.label.clone()
                        } else {
                            format!("{} ({})", vq.label, badge)
                        };
                        if k::chip(ui, &chip_lbl, sel).clicked() {
                            self.downloader_selected_video_idx = idx;
                            if let Some(h) = vq.height {
                                self.downloader_quality = if h >= 2160 {
                                    DownloadQuality::P2160
                                } else if h >= 1440 {
                                    DownloadQuality::P1440
                                } else if h >= 1080 {
                                    DownloadQuality::P1080
                                } else if h >= 720 {
                                    DownloadQuality::P720
                                } else if h >= 480 {
                                    DownloadQuality::P480
                                } else {
                                    DownloadQuality::P360
                                };
                            }
                        }
                    }
                });
                ui.add_space(6.0);
            } else {
                ui.label(
                    RichText::new("Target Video Resolution:")
                        .size(12.0)
                        .family(k::semibold())
                        .color(k::text2()),
                );
                ui.add_space(4.0);
                ui.horizontal_wrapped(|ui| {
                    ui.spacing_mut().item_spacing = vec2(6.0, 6.0);
                    for q in DownloadQuality::VIDEO_PRESETS {
                        if k::chip(ui, q.label(), self.downloader_quality == q).clicked() {
                            self.downloader_quality = q;
                        }
                    }
                });
                ui.add_space(6.0);
            }

            // Container & Audio fidelity for video downloads
            ui.horizontal_wrapped(|ui| {
                ui.spacing_mut().item_spacing = vec2(6.0, 6.0);
                ui.label(RichText::new("Container:").size(11.5).color(k::text2()));
                for fmt in VideoOutputFormat::ALL {
                    if k::chip(ui, fmt.label(), self.downloader_video_format == fmt).clicked() {
                        self.downloader_video_format = fmt;
                    }
                }
                ui.add_space(8.0);
                ui.label(RichText::new("Audio Quality:").size(11.5).color(k::text2()));
                for preset in AudioQualityPreset::ALL {
                    if k::chip(
                        ui,
                        preset.short_label(),
                        self.downloader_audio_preset == preset,
                    )
                    .clicked()
                    {
                        self.downloader_audio_preset = preset;
                    }
                }
            });
        } else {
            // Audio Only mode
            if !info.audio_qualities.is_empty() {
                ui.label(
                    RichText::new("Source Audio Streams:")
                        .size(12.0)
                        .family(k::semibold())
                        .color(k::text2()),
                );
                ui.add_space(4.0);
                ui.horizontal_wrapped(|ui| {
                    ui.spacing_mut().item_spacing = vec2(6.0, 6.0);
                    for (idx, aq) in info.audio_qualities.iter().enumerate() {
                        let sel = self.downloader_selected_audio_idx == idx;
                        let badge = aq.detail_badge();
                        let chip_lbl = if badge.is_empty() {
                            aq.label.clone()
                        } else {
                            format!("{} ({})", aq.label, badge)
                        };
                        if k::chip(ui, &chip_lbl, sel).clicked() {
                            self.downloader_selected_audio_idx = idx;
                        }
                    }
                });
                ui.add_space(6.0);
            }

            ui.label(
                RichText::new("Audio Bitrate Quality:")
                    .size(12.0)
                    .family(k::semibold())
                    .color(k::text2()),
            );
            ui.add_space(4.0);
            ui.horizontal_wrapped(|ui| {
                ui.spacing_mut().item_spacing = vec2(6.0, 6.0);
                for preset in AudioQualityPreset::ALL {
                    if k::chip(
                        ui,
                        preset.short_label(),
                        self.downloader_audio_preset == preset,
                    )
                    .clicked()
                    {
                        self.downloader_audio_preset = preset;
                    }
                }
            });
            ui.add_space(6.0);
            ui.horizontal_wrapped(|ui| {
                ui.spacing_mut().item_spacing = vec2(6.0, 6.0);
                ui.label(
                    RichText::new("Audio Format:")
                        .size(12.0)
                        .family(k::semibold())
                        .color(k::text2()),
                );
                for fmt in AudioOutputFormat::ALL {
                    if k::chip(ui, fmt.label(), self.downloader_audio_format == fmt).clicked() {
                        self.downloader_audio_format = fmt;
                    }
                }
            });
        }

        ui.add_space(10.0);
        let dl_cta = if self.downloader_mode == DownloadMode::AudioOnly {
            format!(
                "Download Audio · {} · {}",
                self.downloader_audio_format.label(),
                self.downloader_audio_preset.short_label()
            )
        } else {
            let q_lbl = active_video_opt
                .as_ref()
                .map(|v| v.label.as_str())
                .unwrap_or_else(|| self.downloader_quality.label());
            format!(
                "Download Video · {} · {}",
                q_lbl,
                self.downloader_video_format.label()
            )
        };
        ui.horizontal_wrapped(|ui| {
            ui.spacing_mut().item_spacing = vec2(8.0, 6.0);
            if k::chip_icon(ui, Icon::Download, &dl_cta, true, k::pill_text()).clicked() {
                *trigger_download_current = true;
            }
            if k::chip_icon(ui, Icon::Play, "Watch Now", false, k::text()).clicked() {
                *play_request = Some((
                    active_stream_url.to_string(),
                    info.title.clone(),
                    active_headers.to_vec(),
                    active_audio_url.map(|s| s.to_string()),
                ));
            }
            if crate::jam::DesktopJamController::is_configured()
                && k::chip_icon(ui, Icon::Groups, "Watch Together", false, k::text()).clicked()
            {
                let ua = if self.s.http_user_agent.trim().is_empty() {
                    "GXPlayer (Windows)".to_string()
                } else {
                    self.s.http_user_agent.clone()
                };
                if self.jam.snap.active {
                    self.jam.send(crate::jam::JamCmd::ChangeLinkVideo {
                        url: info.source_url.clone(),
                        user_agent: ua,
                        from_local_open: true,
                    });
                } else {
                    self.jam.send(crate::jam::JamCmd::StartHostLink {
                        url: info.source_url.clone(),
                        user_agent: ua,
                        display_name: self.jam.display_name_input.clone(),
                        relay_only: self.s.jam_relay_only,
                    });
                    self.show_home_jam_sheet = true;
                }
            }
        });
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
        let gap_y = 6.0;
        match view_mode {
            VideoViewMode::Grid => {
                let gap = crate::gx_tokens::spacing::S12;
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
                    ui.add_space(10.0);
                }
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
                                media_row_fav(
                                    ui,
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
                    ui.add_space(gap_y);
                }
            }
        }
    }

    fn home_settings_workspace(&mut self, ui: &mut Ui, content_w: f32, has_rail: bool) {
        let mut save = false;
        let dark = k::is_dark();

        let full_r = ui.available_rect_before_wrap();
        ui.painter().rect_filled(full_r, 0.0, k::bg_grouped());

        let w = content_w.min(720.0);
        let pad_settings = ((content_w - w) * 0.5).max(0.0);
        egui::ScrollArea::vertical()
            .id_salt("home-settings-scroll")
            .auto_shrink([false, false])
            .scroll_bar_visibility(egui::scroll_area::ScrollBarVisibility::AlwaysHidden)
            .show(ui, |ui| {
                ui.set_width(content_w);
                ui.add_space(14.0);
                // Top navigation bar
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
                ui.add_space(12.0);

                ui.horizontal(|ui| {
                    if pad_settings > 0.5 {
                        ui.add_space(pad_settings);
                    }
                    ui.vertical(|ui| {
                        ui.set_width(w);
                        if self.settings_page == SettingsPage::Overview {
                            ui.label(
                                RichText::new("Settings")
                                    .size(crate::gx_tokens::typography::LARGE_TITLE.size)
                                    .family(k::semibold())
                                    .color(k::text()),
                            );
                            ui.add_space(10.0);
                            k::search_field(
                                ui,
                                ui.id().with("settings_search"),
                                &mut self.settings_query,
                                "Search settings",
                                w,
                            );
                        } else {
                            let heading = self.settings_page.title();
                            ui.label(
                                RichText::new(heading)
                                    .size(24.0)
                                    .family(k::semibold())
                                    .color(k::text()),
                            );
                        }
                        ui.add_space(12.0);

                        match self.settings_page {
                            SettingsPage::Overview => save |= self.settings_overview_ui(ui),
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

    fn settings_overview_ui(&mut self, ui: &mut Ui) -> bool {
        let save = false;
        let query = self.settings_query.trim().to_ascii_lowercase();
        let matches = |terms: &[&str]| -> bool {
            query.is_empty()
                || terms
                    .iter()
                    .any(|t| t.to_ascii_lowercase().contains(&query))
        };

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

        let profile_name = if self.s.jam_display_name.trim().is_empty() {
            "Desktop".to_string()
        } else {
            self.s.jam_display_name.trim().to_string()
        };
        let initials: String = profile_name
            .split_whitespace()
            .filter_map(|p| p.chars().next())
            .take(2)
            .collect::<String>()
            .to_ascii_uppercase();
        let initials = if initials.is_empty() {
            "GX".to_string()
        } else {
            initials
        };

        let show_profile = matches(&[
            &profile_name,
            "profile",
            "display name",
            "theme",
            "accent",
            "edit",
        ]);
        let show_appearance = matches(&[
            "appearance",
            "theme",
            "dark",
            "white",
            "view",
            "accent",
            "card",
            "color",
            self.s.theme_mode.label(),
        ]);
        let show_playback = matches(&["playback", "decoder", "seek", "speed", dec_label]);
        let show_audio_subs =
            matches(&["audio", "subtitles", "equalizer", stereo_label, "captions"]);
        let show_gestures = matches(&["gestures", "touch", "swipe", "double click"]);
        let show_storage = matches(&["library", "storage", "folders", "locations", "videos"]);
        let show_together = matches(&["watch together", "jam", "relay", "lan", "p2p"]);
        let show_installer = cfg!(windows)
            && matches(&[
                "install",
                "setup",
                "wizard",
                "uninstall",
                "shortcut",
                "repair",
                "desktop",
            ]);
        let show_assoc =
            cfg!(windows) && matches(&["explorer", "open with", "default", "video icons"]);
        let show_update = matches(&[
            "software update",
            "update",
            "version",
            update::CURRENT_VERSION,
        ]);
        let show_about = matches(&["about", "copyright", "privacy", "terms", "gx player"]);
        let has_any_match = show_profile
            || show_appearance
            || show_playback
            || show_audio_subs
            || show_gestures
            || show_storage
            || show_together
            || show_installer
            || show_assoc
            || show_update
            || show_about;

        // 1. Echo Profile Summary Card
        if show_profile {
            k::bento_frame().show(ui, |ui| {
                ui.horizontal(|ui| {
                    let (av_r, av_resp) = ui.allocate_exact_size(vec2(48.0, 48.0), Sense::click());
                    ui.painter().circle_filled(av_r.center(), 24.0, k::accent());
                    ui.painter().text(
                        av_r.center(),
                        Align2::CENTER_CENTER,
                        &initials,
                        FontId::new(16.0, k::semibold()),
                        k::pill_text(),
                    );
                    if av_resp.clicked() {
                        self.settings_page = SettingsPage::Privacy;
                    }
                    ui.add_space(10.0);
                    ui.vertical(|ui| {
                        ui.label(
                            RichText::new(&profile_name)
                                .size(16.0)
                                .family(k::semibold())
                                .color(k::text()),
                        );
                        ui.label(
                            RichText::new(format!(
                                "Display name & badge color  ·  {} Theme  ·  {} videos",
                                self.s.theme_mode.label(),
                                self.items.len()
                            ))
                            .size(12.0)
                            .color(k::text2()),
                        );
                    });
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        let edit_resp = ui.add(
                            egui::Label::new(
                                RichText::new("Edit")
                                    .size(13.5)
                                    .family(k::semibold())
                                    .color(k::accent()),
                            )
                            .sense(Sense::click()),
                        );
                        if edit_resp.clicked() {
                            self.settings_page = SettingsPage::Privacy;
                        }
                    });
                });
            });
            ui.add_space(16.0);
        }

        // 2. Playback & Appearance
        if show_appearance || show_playback || show_audio_subs || show_gestures {
            ui.label(
                RichText::new("PLAYBACK & APPEARANCE")
                    .size(11.5)
                    .monospace()
                    .color(k::text3()),
            );
            ui.add_space(6.0);
            k::bento_frame().show(ui, |ui| {
                let mut prev = false;
                if show_appearance {
                    if k::settings_nav_row_colored(
                        ui,
                        Icon::Palette,
                        k::accent(),
                        "Appearance",
                        &format!(
                            "{}  ·  {} view  ·  {}  ·  {}",
                            self.s.theme_mode.label(),
                            self.s.view_mode().label(),
                            crate::settings::accent_swatch_label(self.s.accent_color),
                            crate::settings::card_swatch_label(self.s.card_color)
                        ),
                    )
                    .clicked()
                    {
                        self.settings_page = SettingsPage::Appearance;
                    }
                    prev = true;
                }
                if show_playback {
                    if prev {
                        k::bento_divider(ui);
                    }
                    if k::settings_nav_row_colored(
                        ui,
                        Icon::Play,
                        k::accent(),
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
                    prev = true;
                }
                if show_audio_subs {
                    if prev {
                        k::bento_divider(ui);
                    }
                    if k::settings_nav_row_colored(
                        ui,
                        Icon::Eq,
                        k::accent(),
                        "Audio & Subtitles",
                        &format!("{stereo_label}  ·  {sub_sp:.0} sp captions"),
                    )
                    .clicked()
                    {
                        self.settings_page = SettingsPage::AudioSubs;
                    }
                    prev = true;
                }
                if show_gestures {
                    if prev {
                        k::bento_divider(ui);
                    }
                    if k::settings_nav_row_colored(
                        ui,
                        Icon::Tune,
                        k::accent(),
                        "Gestures",
                        &format!("{active_gestures} of {} enabled", m::GESTURES.len()),
                    )
                    .clicked()
                    {
                        self.settings_page = SettingsPage::Gestures;
                    }
                }
            });
            ui.add_space(16.0);
        }

        // 3. Library & Privacy
        if show_storage || show_together {
            ui.label(
                RichText::new("LIBRARY & PRIVACY")
                    .size(11.5)
                    .monospace()
                    .color(k::text3()),
            );
            ui.add_space(6.0);
            k::bento_frame().show(ui, |ui| {
                let mut prev = false;
                if show_storage {
                    if k::settings_nav_row_colored(
                        ui,
                        Icon::Folder,
                        k::accent(),
                        "Library & Storage",
                        &format!("{} videos  ·  {} location(s)", self.items.len(), drives_n),
                    )
                    .clicked()
                    {
                        self.settings_page = SettingsPage::Storage;
                    }
                    prev = true;
                }
                if show_together {
                    if prev {
                        k::bento_divider(ui);
                    }
                    let wt_sub = match (
                        self.s.jam_relay_only,
                        self.s.jam_tight_sync,
                        self.s.jam_pause_on_buffer,
                    ) {
                        (true, _, _) => "Relay only (IP hidden)".to_string(),
                        (false, true, false) => {
                            "Direct LAN/UDP · Tight sync · Free play".to_string()
                        }
                        (false, true, true) => "Direct LAN/UDP · Tight sync".to_string(),
                        (false, false, false) => "Direct LAN/UDP · Free play".to_string(),
                        (false, false, true) => "Direct LAN/UDP + Relay".to_string(),
                    };
                    if k::settings_nav_row_colored(
                        ui,
                        Icon::Shield,
                        k::accent(),
                        "Watch Together",
                        &wt_sub,
                    )
                    .clicked()
                    {
                        self.settings_page = SettingsPage::Privacy;
                    }
                }
            });
            ui.add_space(16.0);
        }

        // 4. App & Updates
        if show_installer || show_assoc || show_update || show_about {
            ui.label(
                RichText::new("ABOUT & UPDATES")
                    .size(11.5)
                    .monospace()
                    .color(k::text3()),
            );
            ui.add_space(6.0);
            k::bento_frame().show(ui, |ui| {
                let mut prev = false;
                #[cfg(windows)]
                if show_installer {
                    ui.horizontal(|ui| {
                        let (tile_r, _) = ui.allocate_exact_size(vec2(34.0, 34.0), Sense::hover());
                        k::paint_icon_tile(ui.painter(), tile_r, 9.0, Icon::Download, k::accent());
                        ui.add_space(6.0);
                        let exe_opt = std::env::current_exe().ok();
                        let cache_id = egui::Id::new("gx-installer-status-cache");
                        let now = std::time::Instant::now();
                        let cached: Option<(std::time::Instant, bool, Option<String>, Option<String>)> =
                            ui.ctx().data(|d| d.get_temp(cache_id));
                        let (installed_here, manifest_ver, manifest_dir) = match cached {
                            Some((ts, ih, mv, md)) if now.duration_since(ts).as_secs_f32() < 2.0 => {
                                (ih, mv, md)
                            }
                            _ => {
                                let ih = exe_opt
                                    .as_deref()
                                    .is_some_and(crate::installer::is_running_from_installed_dir);
                                let m = crate::installer::current_install_manifest();
                                let mv = m.as_ref().map(|x| x.version.clone());
                                let md = m.as_ref().map(|x| x.install_dir.clone());
                                ui.ctx().data_mut(|d| {
                                    d.insert_temp(cache_id, (now, ih, mv.clone(), md.clone()));
                                });
                                (ih, mv, md)
                            }
                        };
                        ui.vertical(|ui| {
                            ui.label(
                                RichText::new("GX Player Setup & Installer")
                                    .size(14.5)
                                    .family(k::semibold())
                                    .color(k::text()),
                            );
                            let summary = if installed_here {
                                "Installed on this PC · Repair shortcuts or uninstall GX Player"
                                    .to_string()
                            } else if let (Some(ver), Some(dir)) = (&manifest_ver, &manifest_dir) {
                                format!("Installed v{ver} · {dir}")
                            } else {
                                "Portable mode · Install to Programs, shortcuts & Explorer icons"
                                    .to_string()
                            };
                            ui.label(RichText::new(summary).size(12.0).color(k::text2()));
                        });
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            ui.spacing_mut().item_spacing.x = 6.0;
                            let primary_lbl = if installed_here {
                                "Repair"
                            } else {
                                "Install GX Player"
                            };
                            if k::pill_button(ui, Some(Icon::Download), primary_lbl, !installed_here)
                                .clicked()
                            {
                                ui.ctx().data_mut(|d| d.remove::<(std::time::Instant, bool, Option<String>, Option<String>)>(cache_id));
                                if let Some(exe) = exe_opt.as_deref() {
                                    if let Err(err) = crate::installer::launch_exe(exe, &["--install"]) {
                                        self.toast(err);
                                    } else {
                                        self.toast("Opened GX Player Setup Wizard.".to_string());
                                    }
                                }
                            }
                            if (installed_here || manifest_dir.is_some())
                                && k::chip(ui, "Uninstall", false).clicked()
                            {
                                ui.ctx().data_mut(|d| d.remove::<(std::time::Instant, bool, Option<String>, Option<String>)>(cache_id));
                                if let Some(exe) = exe_opt.as_deref() {
                                    if let Err(err) =
                                        crate::installer::launch_exe(exe, &["--uninstall"])
                                    {
                                        self.toast(err);
                                    } else {
                                        self.toast("Opened GX Player Uninstaller.".to_string());
                                    }
                                }
                            }
                        });
                    });
                    prev = true;
                }
                #[cfg(windows)]
                if show_assoc {
                    if prev {
                        ui.add_space(6.0);
                        k::bento_divider(ui);
                    }
                    ui.horizontal(|ui| {
                        let (tile_r, _) = ui.allocate_exact_size(vec2(34.0, 34.0), Sense::hover());
                        k::paint_icon_tile(ui.painter(), tile_r, 9.0, Icon::VideoFile, k::accent());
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
                    prev = true;
                }
                if show_update {
                    if prev {
                        ui.add_space(6.0);
                        k::bento_divider(ui);
                    }
                    ui.horizontal(|ui| {
                        let (tile_r, _) = ui.allocate_exact_size(vec2(34.0, 34.0), Sense::hover());
                        k::paint_icon_tile(ui.painter(), tile_r, 9.0, Icon::Download, k::accent());
                        ui.add_space(6.0);
                        ui.vertical(|ui| {
                            ui.label(RichText::new("Software Update").size(14.5).family(k::semibold()).color(k::text()));
                            let status = self
                                .update_status
                                .clone()
                                .unwrap_or_else(|| format!("Current: v{}  ·  {}", update::CURRENT_VERSION, self.current_release.release_title));
                            ui.label(RichText::new(status).size(12.0).color(k::text2()));
                            if let Some(err) = &self.update_error {
                                if self.update_available.is_none() {
                                    ui.label(
                                        RichText::new(k::ellipsize(err.trim(), 72))
                                            .size(11.0)
                                            .color(k::text3()),
                                    );
                                }
                            } else if let Some(first_note) = self.current_release.release_notes.lines().next() {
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
                    prev = true;
                }
                if show_about {
                    if prev {
                        ui.add_space(6.0);
                        k::bento_divider(ui);
                    }
                    if k::settings_nav_row_colored(
                        ui,
                        Icon::Info,
                        k::accent(),
                        "About GX Player",
                        &format!(
                            "v{}  ·  Windows x64  ·  © 2026 Gravit",
                            update::CURRENT_VERSION
                        ),
                    )
                    .clicked()
                    {
                        self.settings_page = SettingsPage::About;
                    }
                }
            });
        }

        if !has_any_match {
            k::bento_frame().show(ui, |ui| {
                ui.vertical_centered(|ui| {
                    ui.add_space(16.0);
                    let (ir, _) = ui.allocate_exact_size(vec2(44.0, 44.0), Sense::hover());
                    k::paint_icon_tile(ui.painter(), ir, 12.0, Icon::Search, k::accent());
                    ui.add_space(8.0);
                    ui.label(
                        RichText::new("No matching settings")
                            .size(15.0)
                            .family(k::semibold())
                            .color(k::text()),
                    );
                    ui.label(
                        RichText::new("Try searching for playback, gestures, storage, or update.")
                            .size(12.5)
                            .color(k::text2()),
                    );
                    ui.add_space(8.0);
                    if k::chip(ui, "Clear search", true).clicked() {
                        self.settings_query.clear();
                    }
                    ui.add_space(16.0);
                });
            });
        } else if query.is_empty() {
            ui.add_space(18.0);
            ui.vertical_centered(|ui| {
                let (badge_r, _) = ui.allocate_exact_size(vec2(36.0, 36.0), Sense::hover());
                k::paint_brand_badge(ui.painter(), badge_r);
                ui.add_space(6.0);
                ui.label(
                    RichText::new(format!(
                        "GX Player · v{} · Windows x64",
                        update::CURRENT_VERSION
                    ))
                    .size(12.0)
                    .color(k::text2()),
                );
                ui.label(
                    RichText::new("Echo Calm · Copyright © 2026 Gravit")
                        .size(11.0)
                        .color(k::text3()),
                );
            });
        }
        save
    }

    fn settings_appearance_page(&mut self, ui: &mut Ui) -> bool {
        let mut save = false;
        let dark = k::is_dark();

        ui.label(
            RichText::new("APP COLOR")
                .size(11.5)
                .monospace()
                .color(k::text3()),
        );
        ui.add_space(6.0);
        k::bento_frame().show(ui, |ui| {
            ui.horizontal(|ui| {
                ui.vertical(|ui| {
                    ui.label(
                        RichText::new("Accent Color")
                            .size(14.5)
                            .family(k::semibold())
                            .color(k::text()),
                    );
                    ui.label(
                        RichText::new(format!(
                            "Active: {}",
                            crate::settings::accent_swatch_label(self.s.accent_color)
                        ))
                        .size(12.0)
                        .color(k::text2()),
                    );
                });
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    if self.s.accent_color != 0 && k::chip(ui, "Reset", false).clicked() {
                        self.s.accent_color = 0;
                        k::set_accent_color(0);
                        save = true;
                    }
                });
            });
            ui.add_space(10.0);
            ui.horizontal_wrapped(|ui| {
                ui.spacing_mut().item_spacing = vec2(10.0, 10.0);
                for &(label, argb) in crate::settings::ACCENT_SWATCHES {
                    let selected = self.s.accent_color == argb;
                    let swatch_col = if argb == 0 {
                        if dark {
                            Color32::from_rgb(242, 242, 247)
                        } else {
                            Color32::from_rgb(29, 29, 31)
                        }
                    } else {
                        Color32::from_rgb(
                            ((argb >> 16) & 0xFF) as u8,
                            ((argb >> 8) & 0xFF) as u8,
                            (argb & 0xFF) as u8,
                        )
                    };
                    let (sw_rect, sw_resp) =
                        ui.allocate_exact_size(vec2(34.0, 34.0), Sense::click());
                    let hover = k::spring_bool(
                        ui.ctx(),
                        sw_resp.id.with("swhov"),
                        sw_resp.hovered(),
                        0.15,
                        1.0,
                        false,
                    );
                    let r = 14.0 + 1.5 * hover;
                    ui.painter().circle_filled(sw_rect.center(), r, swatch_col);
                    if selected {
                        ui.painter().circle_stroke(
                            sw_rect.center(),
                            r + 3.0,
                            Stroke::new(2.0, k::text()),
                        );
                        let chk_col = k::contrast_on(swatch_col);
                        k::paint_icon(
                            ui.painter(),
                            Icon::Check,
                            Rect::from_center_size(sw_rect.center(), vec2(14.0, 14.0)),
                            chk_col,
                        );
                    } else {
                        ui.painter().circle_stroke(
                            sw_rect.center(),
                            r,
                            Stroke::new(1.0, k::border_subtle().gamma_multiply(0.8)),
                        );
                    }
                    if sw_resp.on_hover_text(label).clicked() {
                        self.s.accent_color = argb;
                        k::set_accent_color(argb);
                        save = true;
                    }
                }
            });

            ui.add_space(12.0);
            k::bento_divider(ui);
            ui.add_space(10.0);

            ui.horizontal(|ui| {
                ui.vertical(|ui| {
                    ui.label(
                        RichText::new("Card Color")
                            .size(14.5)
                            .family(k::semibold())
                            .color(k::text()),
                    );
                    ui.label(
                        RichText::new(format!(
                            "Active: {}",
                            crate::settings::card_swatch_label(self.s.card_color)
                        ))
                        .size(12.0)
                        .color(k::text2()),
                    );
                });
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    if self.s.card_color != 0 && k::chip(ui, "Reset", false).clicked() {
                        self.s.card_color = 0;
                        k::set_card_color(0);
                        save = true;
                    }
                });
            });
            ui.add_space(10.0);
            ui.horizontal_wrapped(|ui| {
                ui.spacing_mut().item_spacing = vec2(10.0, 10.0);
                for &(label, argb) in crate::settings::CARD_SWATCHES {
                    let selected = self.s.card_color == argb;
                    let swatch_col = if argb == 0 {
                        if dark {
                            Color32::from_rgb(18, 19, 24)
                        } else {
                            Color32::from_rgb(245, 246, 250)
                        }
                    } else if argb == 0xFFFF_FFFF {
                        k::mix(
                            if dark {
                                Color32::from_rgb(18, 19, 24)
                            } else {
                                Color32::from_rgb(245, 246, 250)
                            },
                            k::accent(),
                            0.28,
                        )
                    } else {
                        let raw = Color32::from_rgb(
                            ((argb >> 16) & 0xFF) as u8,
                            ((argb >> 8) & 0xFF) as u8,
                            (argb & 0xFF) as u8,
                        );
                        if dark {
                            raw
                        } else {
                            k::mix(
                                Color32::from_rgb(245, 246, 250),
                                k::mix(raw, Color32::WHITE, 0.52),
                                0.36,
                            )
                        }
                    };
                    let (sw_rect, sw_resp) =
                        ui.allocate_exact_size(vec2(34.0, 34.0), Sense::click());
                    let hover = k::spring_bool(
                        ui.ctx(),
                        sw_resp.id.with("cardhov"),
                        sw_resp.hovered(),
                        0.15,
                        1.0,
                        false,
                    );
                    let r = 14.0 + 1.5 * hover;
                    ui.painter().circle_filled(sw_rect.center(), r, swatch_col);
                    if selected {
                        ui.painter().circle_stroke(
                            sw_rect.center(),
                            r + 3.0,
                            Stroke::new(2.0, k::text()),
                        );
                        let chk_col = k::contrast_on(swatch_col);
                        k::paint_icon(
                            ui.painter(),
                            Icon::Check,
                            Rect::from_center_size(sw_rect.center(), vec2(14.0, 14.0)),
                            chk_col,
                        );
                    } else {
                        ui.painter().circle_stroke(
                            sw_rect.center(),
                            r,
                            Stroke::new(1.0, k::border()),
                        );
                    }
                    if sw_resp.on_hover_text(label).clicked() {
                        self.s.card_color = argb;
                        k::set_card_color(argb);
                        save = true;
                    }
                }
            });
        });

        ui.add_space(12.0);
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
                        VideoViewMode::Grid => Icon::Grid,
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
                &mut self.s.show_continue_watching,
                "Continue Watching on Home",
                Some(Icon::Play),
                k::text(),
            )
            .changed();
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
            RichText::new("GX PLAYER  ·  BY GRAVIT")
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
                ("Publisher", "Gravit".into()),
                (
                    "Copyright",
                    "Copyright © 2026 Gravit. All rights reserved.".into(),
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
                    "SRT, VTT, ASS/SSA, SUB, SMI, MPL2, TMPlayer · Offline Whisper".into(),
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

        ui.add_space(14.0);
        ui.label(
            RichText::new("LEGAL, TERMS & POLICIES")
                .size(11.5)
                .monospace()
                .color(k::text3()),
        );
        ui.add_space(6.0);
        let tab_id = egui::Id::new("about-legal-active-tab");
        let mut legal_tab: usize = ui.ctx().data_mut(|d| d.get_temp(tab_id).unwrap_or(0));
        ui.horizontal_wrapped(|ui| {
            ui.spacing_mut().item_spacing = vec2(6.0, 6.0);
            for (idx, lbl) in [
                "Terms & Conditions",
                "Privacy Policy",
                "Copyright & Notices",
            ]
            .iter()
            .enumerate()
            {
                if k::chip(ui, lbl, legal_tab == idx).clicked() {
                    legal_tab = idx;
                    ui.ctx().data_mut(|d| d.insert_temp(tab_id, legal_tab));
                }
            }
        });
        ui.add_space(8.0);
        k::bento_frame().show(ui, |ui| {
            let (heading, sections): (&str, &[(&str, &str)]) = match legal_tab {
                0 => (
                    "Terms and Conditions",
                    &[
                        (
                            "Ownership & Copyright",
                            "Copyright © 2026 Gravit. All rights reserved. GX Player, GX Jam, and Gravit branding, UI design tokens, source code, and binaries are owned by Gravit.",
                        ),
                        (
                            "Lawful User Media",
                            "GX Player is a neutral local playback and utility tool. Users are solely responsible for ensuring they hold rights or permission for any streams, downloads, network shares, or status media processed locally.",
                        ),
                        (
                            "GX Jam & Local Vault",
                            "Encrypted Watch Together rooms use ephemeral signaling (10-minute room TTL, 5-minute invite TTL). Private Vault & Recycle Bin are strictly local (Windows DPAPI protected) with no cloud backup or key recovery.",
                        ),
                        (
                            "Updates & Warranty",
                            "Official updates verify Ed25519 manifest signatures and SHA-256 digests before staging. Provided \"AS IS\" without warranties to the maximum extent permitted by law; Gravit disclaims liability for indirect or data-loss damages.",
                        ),
                    ],
                ),
                1 => (
                    "Privacy Policy",
                    &[
                        (
                            "Zero Analytics & Offline Playback",
                            "GX Player embeds zero ad SDKs or behavioral telemetry. Local video playback, playlists, equalizer, subtitles, Private Vault, and Recycle Bin run 100% offline on your device.",
                        ),
                        (
                            "GX Jam End-to-End Encryption",
                            "Rooms use SPAKE2, Noise KK, and XChaCha20-Poly1305 AEAD via gx_crypto. Signaling servers cannot read commands, file fingerprints, chat, or reactions. Enable Hide My IP (Relay Only) to hide peer IP addresses via TURN.",
                        ),
                        (
                            "Direct Connections",
                            "Opening network URLs, SMB/WebDAV/DLNA shares, downloading Whisper models, or checking signed OTA manifests connects directly to the user-selected server or GitHub Releases.",
                        ),
                        (
                            "Local Storage & Deletion",
                            "Preferences, thumbnails, Private Vault data, and Jam identities remain stored locally on this PC (DPAPI-protected) until cleared or uninstalled.",
                        ),
                    ],
                ),
                _ => (
                    "Copyright & Third-Party Notices",
                    &[
                        (
                            "Gravit Proprietary Notice",
                            "Copyright © 2026 Gravit. All rights reserved. Proprietary assets, branding, design system tokens, and original code belong exclusively to Gravit.",
                        ),
                        (
                            "Rust & Open-Source Crates",
                            "Uses permissively licensed dependencies audited with cargo-deny (MIT, Apache-2.0, MPL-2.0, BSD, ISC, Zlib), including eframe/egui, uniffi, spake2, snow, chacha20poly1305, str0m, rodio, and windows-rs.",
                        ),
                        (
                            "Dynamically Linked Media Engine",
                            "Desktop playback dynamically loads libmpv-2.dll at runtime via libmpv2 under upstream LGPLv2.1+ / GPLv2+ distribution terms.",
                        ),
                    ],
                ),
            };
            ui.label(
                RichText::new(heading)
                    .size(15.0)
                    .family(k::semibold())
                    .color(k::text()),
            );
            ui.add_space(6.0);
            for (idx, (title, body)) in sections.iter().enumerate() {
                if idx > 0 {
                    ui.add_space(8.0);
                    k::bento_divider(ui);
                    ui.add_space(8.0);
                }
                ui.label(
                    RichText::new(*title)
                        .size(13.0)
                        .family(k::semibold())
                        .color(k::text()),
                );
                ui.add_space(2.0);
                ui.label(RichText::new(*body).size(12.0).color(k::text2()));
            }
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
        let scrim_resp = egui::Area::new(egui::Id::new("home-update-modal-scrim"))
            .order(egui::Order::Middle)
            .fixed_pos(scr.min)
            .show(ctx, |ui| {
                let (_, r) = ui.allocate_exact_size(scr.size(), Sense::click());
                ui.painter()
                    .rect_filled(scr, 0.0, Color32::from_black_alpha(152));
                r
            })
            .inner;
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
                        .scroll_bar_visibility(egui::scroll_area::ScrollBarVisibility::AlwaysHidden)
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
                    if let Some(err) = &self.update_error {
                        ui.label(RichText::new(err).size(12.0).color(k::text()));
                        ui.add_space(6.0);
                    }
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
        if !dismiss_blocked && scrim_resp.clicked() {
            self.show_update_dialog = false;
            self.show_current_update = false;
        }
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
        .stroke(if k::is_dark() {
            Stroke::NONE
        } else {
            Stroke::new(1.0, k::border_subtle().gamma_multiply(0.5))
        })
        .corner_radius(20.0)
        .inner_margin(egui::Margin::symmetric(pad_x, pad_y))
        .shadow(k::card_shadow())
        .show(ui, |ui| {
            ui.set_width(inner_w);
            let paint_stage = |ui: &mut Ui| {
                let (th_rect, th_resp) =
                    ui.allocate_exact_size(vec2(stage_w, stage_h), Sense::click());
                k::paint_rounded_thumb(ui, th_rect, 12.0, thumb, if compact { 20.0 } else { 32.0 });
                let p = ui.painter();
                let hov = k::spring_bool(
                    ui.ctx(),
                    th_resp.id.with("sphov"),
                    th_resp.hovered(),
                    0.14,
                    1.0,
                    false,
                );
                if hov > 0.04 {
                    let play_r = if compact { 15.0 } else { 20.0 } + 2.0 * hov;
                    p.circle_filled(
                        th_rect.center(),
                        play_r,
                        Color32::from_black_alpha((165.0 * hov) as u8),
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
                        Color32::WHITE.gamma_multiply(hov),
                    );
                }
                if progress > 0.0 {
                    let track = Rect::from_min_size(
                        pos2(th_rect.left() + 8.0, th_rect.bottom() - 8.0),
                        vec2((th_rect.width() - 16.0).max(20.0), 3.0),
                    );
                    p.rect_filled(track, 1.5, Color32::from_black_alpha(135));
                    let fill = Rect::from_min_size(
                        track.min,
                        vec2(track.width() * progress.clamp(0.05, 1.0), 3.0),
                    );
                    p.rect_filled(fill, 1.5, k::accent());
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
        for (idx, sf) in subfolders.iter().enumerate() {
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
            if idx + 1 < subfolders.len() {
                k::echo_hairline(ui, 64.0);
            }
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
    let row_bg = if sel > 0.02 {
        k::mix(k::mix(k::card(), k::card_hi(), hover), k::accent_fill(), sel)
    } else {
        k::mix(k::card(), k::card_hi(), hover)
    };
    p.rect_filled(rect, 12.0, row_bg);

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
        p.rect_filled(track, 1.4, Color32::from_black_alpha(135));
        let bar = Rect::from_min_size(track.min, vec2(track.width() * progress.min(1.0), 2.8));
        p.rect_filled(bar, 1.4, k::accent());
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
            .circle_filled(fav_rect.center(), 12.0, k::accent_fill());
    }
    let fav_col = if is_fav {
        k::accent()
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
    let (rect, resp) = ui.allocate_exact_size(vec2(w, 68.0), Sense::click());
    let hover = k::spring_bool(
        ui.ctx(),
        resp.id.with("hover"),
        resp.hovered(),
        0.14,
        1.0,
        false,
    );
    let p = ui.painter();
    let row_bg = if selected {
        k::accent_fill()
    } else if hover > 0.01 {
        if k::is_dark() {
            Color32::from_rgba_unmultiplied(255, 255, 255, (16.0 * hover).round() as u8)
        } else {
            Color32::from_rgba_unmultiplied(0, 0, 0, (10.0 * hover).round() as u8)
        }
    } else {
        Color32::TRANSPARENT
    };
    if row_bg.a() > 0 {
        p.rect_filled(rect, 10.0, row_bg);
    }

    let icon_bg =
        Rect::from_center_size(pos2(rect.left() + 26.0, rect.center().y), vec2(44.0, 44.0));
    let well_bg = if selected {
        k::accent()
    } else if k::is_dark() {
        Color32::from_rgb(21, 21, 25)
    } else {
        k::track_neutral()
    };
    p.rect_filled(icon_bg, 12.0, well_bg);
    if !selected && k::is_dark() {
        p.rect_stroke(
            icon_bg,
            12.0,
            Stroke::new(1.0, Color32::from_rgba_unmultiplied(255, 255, 255, 22)),
            egui::StrokeKind::Inside,
        );
    }
    k::paint_icon(
        p,
        if selected { Icon::Check } else { Icon::Folder },
        Rect::from_center_size(icon_bg.center(), vec2(21.0, 21.0)),
        if selected { k::pill_text() } else { k::accent() },
    );

    let tx = rect.left() + 64.0;
    let right_reserved = 190.0;
    let max_chars = ((rect.width() - tx + rect.left() - right_reserved) / 8.0).max(12.0) as usize;
    let title_str = k::ellipsize(name, max_chars);
    let title_galley = p.layout_no_wrap(
        title_str,
        FontId::new(15.5, k::semibold()),
        if selected { k::accent() } else { k::text() },
    );
    let title_y = rect.center().y - 10.0;
    let title_w = title_galley.size().x;
    p.galley(
        pos2(tx, title_y - title_galley.size().y * 0.5),
        title_galley,
        if selected { k::accent() } else { k::text() },
    );
    if is_new {
        p.circle_filled(pos2(tx + title_w + 8.0, title_y), 3.2, k::accent());
    }
    let path_chars = ((rect.width() - tx + rect.left() - right_reserved) / 6.6).max(16.0) as usize;
    p.text(
        pos2(tx, rect.center().y + 11.0),
        Align2::LEFT_CENTER,
        k::ellipsize(path_hint, path_chars),
        FontId::proportional(12.0),
        k::text2(),
    );
    p.text(
        pos2(rect.right() - 36.0, rect.center().y),
        Align2::RIGHT_CENTER,
        meta,
        FontId::proportional(12.5),
        k::text2(),
    );
    if selection_mode {
        let chk_center = pos2(rect.right() - 16.0, rect.center().y);
        if selected {
            p.circle_filled(chk_center, 9.5, k::accent());
            k::paint_icon(
                p,
                Icon::Check,
                Rect::from_center_size(chk_center, vec2(11.0, 11.0)),
                k::pill_text(),
            );
        } else {
            p.circle_stroke(chk_center, 9.5, Stroke::new(1.5, k::text3()));
        }
    } else {
        k::paint_icon(
            p,
            Icon::Chevron,
            Rect::from_center_size(pos2(rect.right() - 16.0, rect.center().y), vec2(10.0, 12.0)),
            k::mix(k::text3(), k::accent(), hover),
        );
    }
    resp
}

#[allow(dead_code)]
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
        k::accent(),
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
    let th_h = if width < 200.0 { 82.0 } else { 96.0 };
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
    p.rect_filled(
        rect,
        14.0,
        k::mix(k::card(), k::card_hi(), hover * 0.65),
    );

    let th = Rect::from_min_size(
        rect.min + vec2(4.0, 4.0),
        vec2(rect.width() - 8.0, th_h - 6.0),
    );
    k::paint_rounded_thumb(ui, th, 12.0, thumb, 18.0);
    let p = ui.painter();
    if hover > 0.04 {
        let play_r = 14.5 + 1.5 * hover;
        p.circle_filled(
            th.center(),
            play_r,
            Color32::from_black_alpha((155.0 * hover) as u8),
        );
        k::paint_icon(
            p,
            Icon::Play,
            Rect::from_center_size(th.center() + vec2(1.0, 0.0), vec2(11.0, 11.0)),
            Color32::WHITE.gamma_multiply(hover),
        );
    }

    if progress > 0.0 {
        let bar_bg = Rect::from_min_size(
            pos2(th.left() + 6.0, th.bottom() - 6.0),
            vec2((th.width() - 12.0).max(20.0), 3.0),
        );
        p.rect_filled(bar_bg, 1.5, Color32::from_black_alpha(135));
        let bar = Rect::from_min_size(
            bar_bg.min,
            vec2(bar_bg.width() * progress.clamp(0.05, 1.0), 3.0),
        );
        p.rect_filled(bar, 1.5, k::accent());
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
    let is_mono_dark = k::is_dark()
        && matches!(k::accent_color_argb(), 0 | 0xFFA1_A1A6 | 0xFF3A_3A3C);
    let pill_bg = if is_mono_dark {
        Color32::from_rgba_unmultiplied(255, 255, 255, 38)
    } else if k::is_dark() {
        k::accent().gamma_multiply(0.20)
    } else {
        k::accent_fill()
    };
    p.rect_filled(pill, 18.0, pill_bg);
    if k::is_dark() {
        let rim = if is_mono_dark {
            Color32::from_rgba_unmultiplied(255, 255, 255, 30)
        } else {
            k::accent().gamma_multiply(0.35)
        };
        p.rect_stroke(pill, 18.0, Stroke::new(1.0, rim), egui::StrokeKind::Inside);
    }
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
            k::accent(),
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
            HomeViewTab::StatusSaver => Icon::Camera,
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
    let row_h = if collapsed { 38.0 } else { 32.0 };
    let (rect, resp) = ui.allocate_exact_size(vec2(w, row_h), Sense::click());
    k::paint_focus_ring(ui, &resp, 9.0);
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

    // Clean pill highlight without harsh vertical edge bar.
    let hover_bg = k::sidebar_row_hover().gamma_multiply(hover);
    let active_bg = k::sidebar_row_active();
    let bg = k::mix(hover_bg, active_bg, sel);
    if bg.a() > 1 {
        p.rect_filled(rect, 9.0, bg);
    }

    if collapsed {
        let ic_col = k::mix(k::mix(k::text2(), k::text(), hover), k::accent(), sel);
        k::paint_icon_themed(
            p,
            icon,
            Rect::from_center_size(rect.center(), vec2(19.0, 19.0)),
            ic_col,
            dark,
        );
        return resp.on_hover_text(label);
    }

    let ic_col = k::mix(k::mix(k::text2(), k::text(), hover), k::accent(), sel);
    k::paint_icon_themed(
        p,
        icon,
        Rect::from_center_size(pos2(rect.left() + 16.0, rect.center().y), vec2(15.0, 15.0)),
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
        pos2(rect.left() + 34.0, rect.center().y),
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
    p.rect_filled(badge, 10.0, k::accent_fill());
    k::paint_icon(
        p,
        Icon::Drive,
        Rect::from_center_size(pos2(badge.center().x, badge.top() + 13.0), vec2(13.0, 13.0)),
        k::accent(),
    );
    p.text(
        pos2(badge.center().x, badge.bottom() - 10.0),
        Align2::CENTER_CENTER,
        tag,
        FontId::new(10.5, k::semibold()),
        k::accent(),
    );
    if is_new {
        k::paint_badge_pill(
            p,
            pos2(rect.right() - 12.0, rect.top() + 14.0),
            Align2::RIGHT_TOP,
            "NEW",
            k::accent(),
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

fn drive_list_row(
    ui: &mut Ui,
    tag: &str,
    title: &str,
    meta: &str,
    share: f32,
    is_new: bool,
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
    p.rect_filled(rect, 12.0, k::mix(k::card(), k::card_hi(), hover));

    let badge = Rect::from_center_size(pos2(rect.left() + 26.0, rect.center().y), vec2(42.0, 38.0));
    p.rect_filled(badge, 10.0, k::accent_fill());
    k::paint_icon(
        p,
        Icon::Drive,
        Rect::from_center_size(pos2(badge.center().x, badge.top() + 13.0), vec2(12.0, 12.0)),
        k::accent(),
    );
    p.text(
        pos2(badge.center().x, badge.bottom() - 10.0),
        Align2::CENTER_CENTER,
        tag,
        FontId::new(10.0, k::semibold()),
        k::accent(),
    );
    if is_new {
        p.circle_filled(
            pos2(badge.right() - 2.0, badge.top() + 2.0),
            4.0,
            k::accent(),
        );
    }

    let tx = rect.left() + 58.0;
    let right_reserved = 112.0;
    let max_chars = ((rect.width() - 58.0 - right_reserved) / 7.8).max(12.0) as usize;
    p.text(
        pos2(tx, rect.center().y - 9.0),
        Align2::LEFT_CENTER,
        k::ellipsize(title, max_chars),
        FontId::new(14.5, k::semibold()),
        k::text(),
    );
    p.text(
        pos2(tx, rect.center().y + 10.0),
        Align2::LEFT_CENTER,
        k::ellipsize(meta, max_chars + 12),
        FontId::proportional(12.0),
        k::text2(),
    );

    let bar_w = 52.0;
    let bar_track =
        Rect::from_center_size(pos2(rect.right() - 54.0, rect.center().y), vec2(bar_w, 4.0));
    p.rect_filled(bar_track, 2.0, k::track_neutral());
    let bar_fill = Rect::from_min_size(bar_track.min, vec2(bar_track.width() * share, 4.0));
    p.rect_filled(bar_fill, 2.0, k::pill_fill());
    k::paint_icon(
        p,
        Icon::Chevron,
        Rect::from_center_size(pos2(rect.right() - 14.0, rect.center().y), vec2(10.0, 12.0)),
        k::mix(k::text3(), k::text(), hover),
    );
    resp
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
                    // 0: Settings, 1: Theme, 2: Jam (if configured), 3/2: Refresh, 4/3: Plus
                    let count = if jam_on { 5 } else { 4 };
                    for idx in 0..count {
                        centers.push(pos2(right_x - 17.0 - idx as f32 * 40.0, row_y));
                    }
                    app.home_ui(ui, true);
                });
            },
        );
        warm_out.textures_delta.clear();

        let (plus_pos, jam_pos) = if jam_on {
            (centers[4], Some(centers[2]))
        } else {
            (centers[3], None)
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

        // 2. Jam (Groups) opens and closes on repeated clicks before switching tabs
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

        // 3. Filter & sort on the Videos tab opens, closes on second click, and dismisses cleanly
        app.set_home_tab_for_test(super::HomeViewTab::AllVideos);
        let cur_t = ctx.input(|i| i.time);
        let sort_out = run_frame_timed(&ctx, &mut app, cur_t + 0.05, vec![]);
        let filter_pos = find_text_center(&sort_out.shapes, "Filter & sort")
            .expect("Filter & sort button should render on the Videos tab header");
        click_at(&ctx, &mut app, filter_pos);
        assert!(
            app.show_sort_menu,
            "Filter & sort button should open Filter & sort popover"
        );
        click_at(&ctx, &mut app, filter_pos);
        assert!(
            !app.show_sort_menu,
            "Clicking Filter & sort again should close the popover"
        );

        click_at(&ctx, &mut app, filter_pos);
        assert!(
            app.show_sort_menu,
            "Filter & sort button should reopen popover"
        );
        click_at(&ctx, &mut app, pos2(600.0, 400.0));
        assert!(
            !app.show_sort_menu,
            "Clicking outside Filter & sort should dismiss it"
        );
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

    #[test]
    fn filter_and_sort_popover_renders_clean_labeled_controls() {
        let ctx = egui::Context::default();
        super::k::setup_style(&ctx);
        super::k::apply_theme(&ctx, true);
        let mut app = crate::app::PlayerApp::new_for_test(&ctx);
        app.seed_snapshot_items_for_test();
        app.set_home_tab_for_test(super::HomeViewTab::AllVideos);
        app.s.sort = crate::settings::SortMode::Date;
        app.s.sort_desc = false;
        app.show_sort_menu = true;

        let _ = run_frame_timed(&ctx, &mut app, 0.1, vec![]);
        let out = run_frame_timed(&ctx, &mut app, 0.2, vec![]);

        for expected in [
            "Filter & sort",
            "All",
            "Watching",
            "Favorites",
            "Name",
            "Date",
            "Size",
            "Duration",
            "List",
            "Grid",
            "Show folders first",
        ] {
            assert!(
                find_text_center(&out.shapes, expected).is_some(),
                "Expected clean labeled control '{expected}' inside Filter & sort popover"
            );
        }
        for removed in ["Folder Count", "Added this week", "Display Density"] {
            assert!(
                find_text_center(&out.shapes, removed).is_none(),
                "Cluttered control '{removed}' should be removed from Filter & sort popover"
            );
        }
    }

    #[test]
    fn universal_downloader_and_explorer_render_preview_and_multi_qualities() {
        use crate::link_downloader::{
            AudioQualityOption, DetectedPlaylistEntry, DownloadMode, PlatformKind,
            UrlInspectionResult, VideoQualityOption,
        };

        let ctx = egui::Context::default();
        super::k::setup_style(&ctx);
        super::k::apply_theme(&ctx, true);
        let mut app = crate::app::PlayerApp::new_for_test(&ctx);
        app.set_home_tab_for_test(super::HomeViewTab::Explorer);
        app.downloader_clip_candidate = Some("https://vimeo.com/123456789".to_string());
        let _ = run_frame_timed(&ctx, &mut app, 0.02, vec![]);
        let out_explorer = run_frame_timed(&ctx, &mut app, 0.05, vec![]);
        // Scroll Explorer down to OPEN MEDIA section
        let scroll_pt = pos2(640.0, 360.0);
        let _ = run_frame_timed(
            &ctx,
            &mut app,
            0.06,
            vec![
                egui::Event::PointerMoved(scroll_pt),
                egui::Event::MouseWheel {
                    unit: egui::MouseWheelUnit::Point,
                    delta: vec2(0.0, -400.0),
                    modifiers: Modifiers::NONE,
                    phase: egui::TouchPhase::Move,
                },
            ],
        );
        let out_explorer_scrolled = run_frame_timed(&ctx, &mut app, 0.08, vec![]);
        assert!(
            find_text_center(&out_explorer.shapes, "Universal Link Downloader").is_some()
                || find_text_center(&out_explorer_scrolled.shapes, "Universal Link Downloader")
                    .is_some(),
            "Explorer should display the Universal Link Downloader entry card"
        );

        app.set_home_tab_for_test(super::HomeViewTab::Downloader);
        app.downloader_clip_candidate = Some("https://vimeo.com/123456789".to_string());
        app.detected_playlist = Some(UrlInspectionResult {
            source_url: "https://www.youtube.com/watch?v=dQw4w9WgXcQ".to_string(),
            platform: PlatformKind::YouTube,
            title: "Desktop Universal Test Video".to_string(),
            is_playlist: false,
            direct_media_url: Some("https://cdn.example.com/v1080.mp4".to_string()),
            entries: vec![DetectedPlaylistEntry {
                title: "Desktop Universal Test Video".to_string(),
                url: "https://cdn.example.com/v1080.mp4".to_string(),
                duration_s: Some(125.0),
                quality_label: Some("1080p60".to_string()),
                selected: true,
                thumbnail_url: None,
                author: Some("Creator".to_string()),
            }],
            note: None,
            author: Some("Creator".to_string()),
            duration_s: Some(125.0),
            thumbnail_url: None,
            preview_audio_url: Some("https://cdn.example.com/a192.m4a".to_string()),
            http_headers: Vec::new(),
            video_qualities: vec![
                VideoQualityOption {
                    id: "137".to_string(),
                    label: "1080p60".to_string(),
                    width: Some(1920),
                    height: Some(1080),
                    fps: Some(60),
                    bitrate_kbps: Some(4500),
                    codec: Some("H.264".to_string()),
                    ext: "mp4".to_string(),
                    file_size_bytes: Some(25_000_000),
                    stream_url: "https://cdn.example.com/v1080.mp4".to_string(),
                    audio_stream_url: Some("https://cdn.example.com/a192.m4a".to_string()),
                    requires_muxing: true,
                    is_ytdlp_format_id: false,
                    http_headers: Vec::new(),
                },
                VideoQualityOption {
                    id: "136".to_string(),
                    label: "720p".to_string(),
                    width: Some(1280),
                    height: Some(720),
                    fps: Some(30),
                    bitrate_kbps: Some(2000),
                    codec: Some("H.264".to_string()),
                    ext: "mp4".to_string(),
                    file_size_bytes: Some(12_000_000),
                    stream_url: "https://cdn.example.com/v720.mp4".to_string(),
                    audio_stream_url: None,
                    requires_muxing: false,
                    is_ytdlp_format_id: false,
                    http_headers: Vec::new(),
                },
            ],
            audio_qualities: vec![AudioQualityOption {
                id: "140".to_string(),
                label: "192 kbps".to_string(),
                bitrate_kbps: Some(192),
                codec: Some("AAC".to_string()),
                ext: "m4a".to_string(),
                file_size_bytes: None,
                stream_url: Some("https://cdn.example.com/a192.m4a".to_string()),
                language: None,
                is_ytdlp_format_id: false,
                http_headers: Vec::new(),
            }],
            extractor_badge: "YouTube Native".to_string(),
            detected_assets: Vec::new(),
        });

        let has_text_substr = |shapes: &[egui::epaint::ClippedShape], needle: &str| {
            shapes.iter().any(|c| match &c.shape {
                egui::Shape::Text(t) => t.galley.text().contains(needle),
                _ => false,
            })
        };

        let _ = run_frame_timed(&ctx, &mut app, 0.1, vec![]);
        let out_video = run_frame_timed(&ctx, &mut app, 0.2, vec![]);
        for expected in [
            "Clipboard Link Detected · Vimeo",
            "Desktop Universal Test Video",
            "Inline Preview",
            "Watch in Player",
            "1080p60",
            "720p",
            "320 kbps",
            "MP4",
            "MKV",
            "WEBM",
        ] {
            assert!(
                has_text_substr(&out_video.shapes, expected),
                "Expected Downloader video-mode UI text containing '{expected}'"
            );
        }

        // Verify Audio Only mode displays audio formats & presets cleanly
        app.downloader_mode = DownloadMode::AudioOnly;
        let _ = run_frame_timed(&ctx, &mut app, 0.3, vec![]);
        let out_audio = run_frame_timed(&ctx, &mut app, 0.4, vec![]);
        for expected in [
            "Audio Bitrate Quality:",
            "MP3",
            "Opus",
            "FLAC",
            "M4A",
            "192 kbps",
        ] {
            assert!(
                has_text_substr(&out_audio.shapes, expected),
                "Expected Downloader audio-mode UI text containing '{expected}'"
            );
        }

        // Verify URL quick-open dialog shows auto-detected platform & clipboard suggestion
        let dlg_ctx = egui::Context::default();
        super::k::setup_style(&dlg_ctx);
        super::k::apply_theme(&dlg_ctx, true);
        let mut dlg_app = crate::app::PlayerApp::new_for_test(&dlg_ctx);
        dlg_app.set_home_tab_for_test(super::HomeViewTab::Explorer);
        dlg_app.downloader_clip_candidate = Some("https://vimeo.com/123456789".to_string());
        dlg_app.url = "https://youtu.be/dQw4w9WgXcQ".to_string();
        dlg_app.show_url = true;
        let _ = run_frame_timed(&dlg_ctx, &mut dlg_app, 0.1, vec![]);
        let out_dialog = run_frame_timed(&dlg_ctx, &mut dlg_app, 0.2, vec![]);
        for expected in [
            "Universal Stream & Link",
            "Auto-detected: YouTube",
            "Use Clipboard Link",
            "Preview & Qualities",
        ] {
            assert!(
                has_text_substr(&out_dialog.shapes, expected),
                "Expected URL dialog UI text containing '{expected}'"
            );
        }

        // Verify Status Saver renders on its own dedicated page separate from Hidden Media
        app.set_home_tab_for_test(super::HomeViewTab::StatusSaver);
        let _ = run_frame_timed(&ctx, &mut app, 0.5, vec![]);
        let out_status = run_frame_timed(&ctx, &mut app, 0.6, vec![]);
        assert!(
            has_text_substr(&out_status.shapes, "Status Saver"),
            "Expected separate Status Saver page title"
        );
        assert!(
            has_text_substr(&out_status.shapes, "STATUS SAVER ("),
            "Expected STATUS SAVER section on StatusSaver page"
        );
        assert!(
            !has_text_substr(&out_status.shapes, "HIDDEN MEDIA ("),
            "StatusSaver page should be separate from Hidden Media"
        );
    }

    #[test]
    fn downloader_renders_browser_sniffer_and_all_asset_categories() {
        use crate::link_downloader::{
            DetectedAsset, MediaAssetKind, PlatformKind, UrlInspectionResult,
        };

        let ctx = egui::Context::default();
        super::k::setup_style(&ctx);
        super::k::apply_theme(&ctx, true);
        let mut app = crate::app::PlayerApp::new_for_test(&ctx);
        app.set_home_tab_for_test(super::HomeViewTab::Downloader);
        app.detected_playlist = Some(UrlInspectionResult {
            source_url: "https://gallery.example.com/post".to_string(),
            platform: PlatformKind::WebPage,
            title: "Mixed Page Assets".to_string(),
            is_playlist: false,
            direct_media_url: Some("https://cdn.example.com/clip.mp4".to_string()),
            entries: vec![],
            note: None,
            author: None,
            duration_s: None,
            thumbnail_url: None,
            preview_audio_url: None,
            http_headers: Vec::new(),
            video_qualities: vec![],
            audio_qualities: vec![],
            extractor_badge: "Page · 1 video · 1 img · 1 audio · 1 files".to_string(),
            detected_assets: vec![
                DetectedAsset {
                    id: "a1".into(),
                    kind: MediaAssetKind::Video,
                    title: "Hero Clip".into(),
                    url: "https://cdn.example.com/clip.mp4".into(),
                    ext: "mp4".into(),
                    mime_type: None,
                    size_bytes: None,
                    width: Some(1920),
                    height: Some(1080),
                    thumbnail_url: None,
                    source: "HTML Video".into(),
                    http_headers: vec![],
                    selected: true,
                },
                DetectedAsset {
                    id: "a2".into(),
                    kind: MediaAssetKind::Image,
                    title: "Cover Wallpaper".into(),
                    url: "https://cdn.example.com/wall.webp".into(),
                    ext: "webp".into(),
                    mime_type: None,
                    size_bytes: None,
                    width: Some(3840),
                    height: Some(2160),
                    thumbnail_url: None,
                    source: "HTML <img>".into(),
                    http_headers: vec![],
                    selected: true,
                },
                DetectedAsset {
                    id: "a3".into(),
                    kind: MediaAssetKind::Audio,
                    title: "Soundtrack".into(),
                    url: "https://cdn.example.com/track.mp3".into(),
                    ext: "mp3".into(),
                    mime_type: None,
                    size_bytes: None,
                    width: None,
                    height: None,
                    thumbnail_url: None,
                    source: "HTML <audio>".into(),
                    http_headers: vec![],
                    selected: true,
                },
                DetectedAsset {
                    id: "a4".into(),
                    kind: MediaAssetKind::File,
                    title: "Archive Bundle".into(),
                    url: "https://cdn.example.com/pack.zip".into(),
                    ext: "zip".into(),
                    mime_type: None,
                    size_bytes: None,
                    width: None,
                    height: None,
                    thumbnail_url: None,
                    source: "HTML Link".into(),
                    http_headers: vec![],
                    selected: true,
                },
            ],
        });

        let has_text_substr = |shapes: &[egui::epaint::ClippedShape], needle: &str| {
            shapes.iter().any(|c| match &c.shape {
                egui::Shape::Text(t) => t.galley.text().contains(needle),
                _ => false,
            })
        };

        let run_tall_frame = |app: &mut PlayerApp, time_s: f64| -> egui::FullOutput {
            let mut out = ctx.run_ui(
                RawInput {
                    screen_rect: Some(Rect::from_min_size(Pos2::ZERO, vec2(1360.0, 1800.0))),
                    time: Some(time_s),
                    ..Default::default()
                },
                |ui| {
                    egui::Panel::left("home-rail")
                        .exact_size(248.0)
                        .resizable(false)
                        .show(ui, |ui| app.home_rail_ui(ui));
                    egui::CentralPanel::default().show(ui, |ui| app.home_ui(ui, true));
                },
            );
            out.textures_delta.clear();
            out
        };

        let _ = run_tall_frame(&mut app, 0.05);
        let out_link = run_tall_frame(&mut app, 0.1);
        for expected in [
            "Link / Paste URL",
            "In-App Browser",
            "DETECTED PAGE MEDIA & FILES",
            "All (4)",
            "Videos (1)",
            "Images (1)",
            "Audio (1)",
            "Files (1)",
            "Download Selected (4)",
            "Download All (4)",
            "Cover Wallpaper",
            "Archive Bundle",
        ] {
            assert!(
                has_text_substr(&out_link.shapes, expected),
                "Expected all-assets UI text containing '{expected}'"
            );
        }

        // Switch to In-App Browser tab and seed captured browser assets
        app.downloader_tab_browser = true;
        app.browser_captured_assets = vec![DetectedAsset {
            id: "br1".into(),
            kind: MediaAssetKind::Image,
            title: "Browser Sniffed Photo".into(),
            url: "https://images.example.com/sniffed.png".into(),
            ext: "png".into(),
            mime_type: Some("image/png".into()),
            size_bytes: None,
            width: Some(1200),
            height: Some(800),
            thumbnail_url: Some("https://images.example.com/sniffed.png".into()),
            source: "DOM <img>".into(),
            http_headers: vec![],
            selected: true,
        }];
        let _ = run_tall_frame(&mut app, 0.15);
        let out_browser = run_tall_frame(&mut app, 0.2);
        for expected in [
            "In-App Browser (1)",
            "Scan Page",
            "CAPTURED IN BROWSER",
            "Browser Sniffed Photo",
            "Download All (1)",
        ] {
            assert!(
                has_text_substr(&out_browser.shapes, expected),
                "Expected browser-mode UI text containing '{expected}'"
            );
        }
    }

    #[test]
    fn drives_explorer_supports_folder_sort_and_view_modes() {
        let has_text = |shapes: &[egui::epaint::ClippedShape], pat: &str| {
            shapes
                .iter()
                .any(|c| matches!(&c.shape, egui::Shape::Text(t) if t.galley.text().contains(pat)))
        };
        let ctx = egui::Context::default();
        super::k::setup_style(&ctx);
        super::k::apply_theme(&ctx, true);
        let mut app = crate::app::PlayerApp::new_for_test(&ctx);
        app.items.push(crate::app::MediaItem {
            key: r"C:\Alpha\a.mp4".into(),
            path: std::path::PathBuf::from(r"C:\Alpha\a.mp4"),
            folder: std::path::PathBuf::from(r"C:\Alpha"),
            name: "Alpha Clip".into(),
            size: 500,
            modified: std::time::SystemTime::UNIX_EPOCH,
            has_subs: false,
            info: None,
            thumb: None,
            requested: false,
        });
        app.items.push(crate::app::MediaItem {
            key: r"C:\Zeta\z.mp4".into(),
            path: std::path::PathBuf::from(r"C:\Zeta\z.mp4"),
            folder: std::path::PathBuf::from(r"C:\Zeta"),
            name: "Zeta Clip".into(),
            size: 50_000,
            modified: std::time::SystemTime::UNIX_EPOCH,
            has_subs: false,
            info: None,
            thumb: None,
            requested: false,
        });
        app.set_home_tab_for_test(super::HomeViewTab::Explorer);

        // Drives root renders STORAGE header with Filter & sort and view toggle chip
        let _ = run_frame_timed(&ctx, &mut app, 0.1, vec![]);
        let out_root = run_frame_timed(&ctx, &mut app, 0.2, vec![]);
        assert!(has_text(&out_root.shapes, "STORAGE ("));
        assert!(has_text(&out_root.shapes, "Filter & sort"));

        // Enter drive C:\ and verify subfolders sort by Name, descending Name, and Size
        app.explorer_dir = Some(std::path::PathBuf::from(r"C:\"));
        app.set_sort_mode(super::SortMode::Name);
        app.s.sort_desc = false;
        let (subs_asc, _) = app.explorer_children(std::path::Path::new(r"C:\"));
        assert_eq!(
            subs_asc.iter().map(|s| s.name.as_str()).collect::<Vec<_>>(),
            vec!["Alpha", "Zeta"]
        );

        app.toggle_sort_dir();
        let (subs_desc, _) = app.explorer_children(std::path::Path::new(r"C:\"));
        assert_eq!(
            subs_desc
                .iter()
                .map(|s| s.name.as_str())
                .collect::<Vec<_>>(),
            vec!["Zeta", "Alpha"]
        );

        app.s.sort_desc = false;
        app.set_sort_mode(super::SortMode::Size);
        let (subs_size, _) = app.explorer_children(std::path::Path::new(r"C:\"));
        assert_eq!(
            subs_size
                .iter()
                .map(|s| s.name.as_str())
                .collect::<Vec<_>>(),
            vec!["Zeta", "Alpha"]
        );

        // Switch between List and Grid inside the drive cleanly
        app.s.set_view_mode(super::VideoViewMode::Grid);
        let out_grid = run_frame_timed(&ctx, &mut app, 0.3, vec![]);
        assert!(has_text(&out_grid.shapes, "Grid"));
        assert!(has_text(&out_grid.shapes, "Filter & sort"));

        app.s.set_view_mode(super::VideoViewMode::List);
        let out_list = run_frame_timed(&ctx, &mut app, 0.4, vec![]);
        assert!(has_text(&out_list.shapes, "List"));
        assert!(has_text(&out_list.shapes, "Filter & sort"));
    }
}
