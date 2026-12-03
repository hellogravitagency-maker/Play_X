//! Desktop Home Workspace, Explorer, Favorites, Recent, and System Settings (GRAVIT × Apple).

use crate::app::{ExplorerSubfolder, FolderSummary, PlayerApp};
use crate::demo;
use crate::mechanics as m;
use crate::media;
use crate::settings::{HomeViewTab, LoopMode, SortMode, ThemeMode, VideoDisplayMode, VideoViewMode};
use crate::ui_kit::{self as k, Icon};
use eframe::egui::{
    self, pos2, vec2, Align, Align2, Color32, FontId, Layout, Rect, RichText, Sense, Stroke, StrokeKind,
    TextureHandle, Ui, UiBuilder,
};
use std::path::{Path, PathBuf};

#[derive(Clone, Copy, PartialEq, Eq)]
enum VideoAction {
    Play,
    PlayStart,
    ToggleFav,
    CopyPath,
    Reveal,
}

impl PlayerApp {
    pub(crate) fn home_rail_ui(&mut self, ui: &mut Ui) {
        let drives = self.drive_summaries();
        let quick = self.quick_access_dirs();
        let total_n = self.items.len();
        let folders_n = self.folder_summaries().len();
        let fav_n = self.items.iter().filter(|it| self.s.favorites.contains(&it.key)).count();

        ui.horizontal(|ui| {
            ui.spacing_mut().item_spacing.x = 8.0;
            let (badge_rect, _) = ui.allocate_exact_size(vec2(22.0, 22.0), Sense::hover());
            let p = ui.painter();
            p.rect_filled(badge_rect, 6.0, k::pill_fill());
            k::paint_icon(p, Icon::Play, Rect::from_center_size(badge_rect.center() + vec2(0.8, 0.0), vec2(11.0, 11.0)), k::pill_text());
            ui.label(RichText::new("GX PLAYER").size(15.0).family(k::semibold()).color(k::text()));
            ui.label(RichText::new("STUDIO").size(11.0).monospace().color(k::text3()));
        });
        ui.label(
            RichText::new(format!(
                "{total_n} video{}  ·  {} drive{}",
                if total_n == 1 { "" } else { "s" },
                drives.len(),
                if drives.len() == 1 { "" } else { "s" }
            ))
            .size(11.5)
            .color(k::text3()),
        );
        ui.add_space(10.0);

        let footer_h = 44.0;
        let scroll_h = (ui.available_height() - footer_h).max(120.0);
        ui.allocate_ui_with_layout(vec2(ui.available_width(), scroll_h), Layout::top_down(Align::LEFT), |ui| {
            egui::ScrollArea::vertical()
                .id_salt("home-rail-scroll")
                .auto_shrink([false, false])
                .show(ui, |ui| {
                    k::section(ui, "WORKSPACE");
                    if rail_nav_row(ui, Icon::Folder, "Explorer", "", self.s.home_view == HomeViewTab::Explorer).clicked() {
                        self.s.home_view = HomeViewTab::Explorer;
                        self.s.save();
                    }
                    if rail_nav_row(ui, Icon::Sidebar, "Folders", &folders_n.to_string(), self.s.home_view == HomeViewTab::Folders).clicked() {
                        self.s.home_view = HomeViewTab::Folders;
                        self.folder_filter = None;
                        self.flat_limit = 240;
                        self.s.save();
                    }
                    if rail_nav_row(ui, Icon::Play, "All Videos", &total_n.to_string(), self.s.home_view == HomeViewTab::AllVideos).clicked() {
                        self.s.home_view = HomeViewTab::AllVideos;
                        self.folder_filter = None;
                        self.flat_limit = 240;
                        self.s.save();
                    }
                    if rail_nav_row(ui, Icon::Clock, "Recent", "", self.s.home_view == HomeViewTab::Recent).clicked() {
                        self.s.home_view = HomeViewTab::Recent;
                        self.folder_filter = None;
                        self.s.save();
                    }
                    if rail_nav_row(ui, Icon::Star, "Favorites", &fav_n.to_string(), self.s.home_view == HomeViewTab::Favorites).clicked() {
                        self.s.home_view = HomeViewTab::Favorites;
                        self.folder_filter = None;
                        self.s.save();
                    }
                    if rail_nav_row(ui, Icon::Tune, "Settings", "", self.s.home_view == HomeViewTab::Settings).clicked() {
                        self.s.home_view = HomeViewTab::Settings;
                        self.s.save();
                    }

                    ui.add_space(6.0);
                    k::section(ui, "DRIVE LOCATIONS");
                    let at_pc = (self.s.home_view == HomeViewTab::Explorer && self.explorer_dir.is_none())
                        || (self.s.home_view != HomeViewTab::Explorer && self.drive_filter.is_none());
                    if rail_nav_row(ui, Icon::Home, "This PC", &total_n.to_string(), at_pc).clicked() {
                        self.drive_filter = None;
                        if self.s.home_view == HomeViewTab::Explorer {
                            self.explorer_dir = None;
                        } else if matches!(self.s.home_view, HomeViewTab::Settings | HomeViewTab::Recent | HomeViewTab::Favorites) {
                            self.s.home_view = HomeViewTab::Explorer;
                            self.explorer_dir = None;
                        }
                        self.folder_filter = None;
                        self.flat_limit = 240;
                    }
                    for d in &drives {
                        let active = if self.s.home_view == HomeViewTab::Explorer {
                            self.explorer_dir.as_ref().is_some_and(|cur| media::path_drive_root(cur) == d.root)
                        } else {
                            self.drive_filter.as_ref() == Some(&d.root)
                        };
                        if rail_nav_row(ui, Icon::Folder, &d.label, &d.video_count.to_string(), active).clicked() {
                            if self.s.home_view == HomeViewTab::Explorer {
                                self.explorer_dir = Some(d.root.clone());
                            } else {
                                self.drive_filter = Some(d.root.clone());
                                self.folder_filter = None;
                                self.flat_limit = 240;
                            }
                        }
                    }

                    if !quick.is_empty() {
                        ui.add_space(6.0);
                        k::section(ui, "PINNED FOLDERS");
                        for (label, path, count) in quick {
                            let active = self.s.home_view == HomeViewTab::Explorer && self.explorer_dir.as_ref() == Some(&path);
                            if rail_nav_row(ui, Icon::Folder, &label, &count.to_string(), active).clicked() {
                                self.go_explorer_dir(Some(path));
                            }
                        }
                    }
                });
        });

        ui.add_space(6.0);
        let sep_y = ui.cursor().top();
        ui.painter().line_segment(
            [pos2(ui.available_rect_before_wrap().left(), sep_y), pos2(ui.available_rect_before_wrap().right(), sep_y)],
            Stroke::new(0.8_f32, k::border_subtle()),
        );
        ui.add_space(8.0);
        let btn_w = ((ui.available_width() - 8.0) * 0.5).floor();
        ui.horizontal(|ui| {
            ui.spacing_mut().item_spacing.x = 8.0;
            if k::chip_fixed(ui, "+ Folder", btn_w, false).clicked() {
                if let Some(dir) = rfd::FileDialog::new().pick_folder() {
                    self.open_path(&dir);
                }
            }
            if k::chip_fixed(ui, if self.scan_rx.is_some() { "Scanning…" } else { "Rescan" }, btn_w, self.scan_rx.is_some()).clicked() {
                self.rescan();
            }
        });
    }

    fn new_folder_dialog_card(&mut self, ui: &mut Ui) {
        if !self.show_new_folder {
            return;
        }
        let base_label = self
            .explorer_dir
            .as_ref()
            .or_else(|| self.s.folders.first())
            .map(|p| p.display().to_string())
            .unwrap_or_else(|| "Library".into());
        k::bento_frame().show(ui, |ui| {
            ui.horizontal(|ui| {
                ui.label(RichText::new("New Folder").size(13.5).family(k::semibold()).color(k::text()));
                ui.label(RichText::new(format!("in {base_label}")).size(11.5).color(k::text3()));
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    if k::chip(ui, "Cancel", false).clicked() {
                        self.show_new_folder = false;
                        self.new_folder_name.clear();
                    }
                    if k::chip(ui, "Create", true).clicked() && !self.new_folder_name.trim().is_empty() {
                        let name = self.new_folder_name.clone();
                        self.create_new_folder(&name);
                        self.show_new_folder = false;
                        self.new_folder_name.clear();
                    }
                });
            });
            ui.add_space(6.0);
            let edit_resp = ui.add(
                egui::TextEdit::singleline(&mut self.new_folder_name)
                    .hint_text(RichText::new("Folder name…").color(k::text3()))
                    .desired_width(ui.available_width())
                    .margin(vec2(12.0, 8.0)),
            );
            if edit_resp.lost_focus() && ui.input(|i| i.key_pressed(egui::Key::Enter)) && !self.new_folder_name.trim().is_empty() {
                let name = self.new_folder_name.clone();
                self.create_new_folder(&name);
                self.show_new_folder = false;
                self.new_folder_name.clear();
            }
        });
        ui.add_space(8.0);
    }

    fn advanced_sort_panel(&mut self, ui: &mut Ui, anchor: egui::Pos2) {
        if !self.show_sort_menu {
            return;
        }
        if ui.input(|i| i.key_pressed(egui::Key::Escape)) {
            self.show_sort_menu = false;
            return;
        }
        let view_mode = self.s.view_mode();
        let display_mode = self.s.home_display_mode;
        let area_resp = egui::Area::new(egui::Id::new("home-view-arrange-popover"))
            .order(egui::Order::Foreground)
            .pivot(Align2::RIGHT_TOP)
            .fixed_pos(anchor)
            .show(ui.ctx(), |ui| {
                egui::Frame::new()
                    .fill(k::card_max())
                    .stroke(Stroke::new(0.8_f32, k::border()))
                    .corner_radius(16.0)
                    .inner_margin(egui::Margin::same(14))
                    .shadow(k::soft_shadow())
                    .show(ui, |ui| {
                        ui.set_width(344.0);
                        ui.horizontal(|ui| {
                            ui.label(RichText::new("VIEW MODE").size(10.5).monospace().color(k::text3()));
                            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                if k::chip(ui, "Done", true).clicked() {
                                    self.show_sort_menu = false;
                                }
                            });
                        });
                        ui.add_space(6.0);
                        egui::Frame::new()
                            .fill(k::card())
                            .stroke(Stroke::new(0.8_f32, k::border_subtle()))
                            .corner_radius(14.0)
                            .inner_margin(egui::Margin::same(3))
                            .show(ui, |ui| {
                                ui.horizontal(|ui| {
                                    ui.spacing_mut().item_spacing.x = 4.0;
                                    let btn_w = (344.0 - 6.0 - 8.0) / 3.0;
                                    for d_mode in VideoDisplayMode::ALL {
                                        if k::chip_fixed(ui, d_mode.label(), btn_w, display_mode == d_mode).clicked() {
                                            self.s.home_display_mode = d_mode;
                                            self.s.save();
                                        }
                                    }
                                });
                            });

                        ui.add_space(10.0);
                        ui.label(RichText::new("LAYOUT").size(10.5).monospace().color(k::text3()));
                        ui.add_space(6.0);
                        egui::Frame::new()
                            .fill(k::card())
                            .stroke(Stroke::new(0.8_f32, k::border_subtle()))
                            .corner_radius(14.0)
                            .inner_margin(egui::Margin::same(3))
                            .show(ui, |ui| {
                                ui.horizontal(|ui| {
                                    ui.spacing_mut().item_spacing.x = 4.0;
                                    let btn_w = (344.0 - 6.0 - 12.0) * 0.25;
                                    for mode in VideoViewMode::ALL {
                                        if k::chip_fixed(ui, mode.label(), btn_w, view_mode == mode).clicked() {
                                            self.s.set_view_mode(mode);
                                            self.s.save();
                                        }
                                    }
                                });
                            });

                        ui.add_space(10.0);
                        ui.horizontal(|ui| {
                            ui.label(RichText::new("SORT").size(10.5).monospace().color(k::text3()));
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

                        ui.add_space(10.0);
                        ui.painter().line_segment(
                            [pos2(ui.available_rect_before_wrap().left(), ui.cursor().top()), pos2(ui.available_rect_before_wrap().right(), ui.cursor().top())],
                            Stroke::new(0.8_f32, k::border_subtle()),
                        );
                        ui.add_space(8.0);
                        ui.horizontal(|ui| {
                            ui.spacing_mut().item_spacing.x = 6.0;
                            if k::chip(ui, "Folders First", self.s.home_folders_first).clicked() {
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
        if area_resp.response.clicked_elsewhere() {
            self.show_sort_menu = false;
        }
    }

    pub(crate) fn home_ui(&mut self, ui: &mut Ui, has_rail: bool) {
        let drives = self.drive_summaries();
        let folders = self.folder_summaries();
        let total_videos = self.items.len();
        let avail = ui.available_rect_before_wrap();
        let pad_x = if has_rail { 28.0 } else { ((avail.width() - 1080.0) * 0.5).max(20.0) };
        let content_w = (avail.width() - pad_x * 2.0).max(320.0);
        let content_rect = Rect::from_min_size(
            pos2(avail.left() + pad_x, avail.top() + 14.0),
            vec2(content_w, (avail.height() - 18.0).max(200.0)),
        );

        ui.scope_builder(UiBuilder::new().max_rect(content_rect), |ui| {
            ui.set_width(content_w);

            let mut tune_anchor = pos2(content_rect.right(), content_rect.top() + 44.0);
            // Row 1: Single Unified Search + Source / Demo / View & Arrange / Refresh / Theme Bar
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = 8.0;
                if !has_rail {
                    ui.label(RichText::new("GX PLAYER").size(13.0).family(k::semibold()).color(k::text()));
                }
                if self.s.home_view != HomeViewTab::Settings {
                    let right_reserved = if has_rail { 316.0 } else { 404.0 } + if self.search.is_empty() { 0.0 } else { 64.0 };
                    let search_w = (content_w - right_reserved - 12.0).clamp(150.0, 680.0);
                    ui.add(
                        egui::TextEdit::singleline(&mut self.search)
                            .hint_text(RichText::new("Search videos, folders, or drives…").color(k::text3()))
                            .desired_width(search_w)
                            .margin(vec2(14.0, 8.0)),
                    );
                    if !self.search.is_empty() && k::chip(ui, "Clear", false).clicked() {
                        self.search.clear();
                    }
                } else {
                    ui.label(RichText::new("Settings  ·  Engine & Physics").size(14.0).family(k::semibold()).color(k::text()));
                }

                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    ui.spacing_mut().item_spacing.x = 6.0;
                    let theme_icon = if k::is_dark() { Icon::Sun } else { Icon::Moon };
                    let theme_tip = if k::is_dark() { "Switch to White theme" } else { "Switch to Dark theme" };
                    if k::icon_button(ui, theme_icon, 34.0, false, theme_tip).clicked() {
                        self.s.theme_mode = if k::is_dark() { ThemeMode::White } else { ThemeMode::Dark };
                        self.s.save();
                    }
                    let spin = if self.scan_rx.is_some() && !self.s.reduce_motion {
                        (ui.input(|i| i.time) as f32 * 5.0) % (2.0 * std::f32::consts::PI)
                    } else {
                        -1.0
                    };
                    if k::icon_button_live(ui, Icon::Refresh, 34.0, self.scan_rx.is_some(), "Rescan device", spin).clicked() {
                        self.rescan();
                    }
                    if self.s.home_view != HomeViewTab::Settings {
                        let tune_resp = k::icon_button(ui, Icon::Tune, 34.0, self.show_sort_menu, "View & Arrange");
                        tune_anchor = pos2(tune_resp.rect.right(), tune_resp.rect.bottom() + 6.0);
                        if tune_resp.clicked() {
                            self.show_sort_menu = !self.show_sort_menu;
                        }
                    }
                    if !has_rail && k::icon_button(ui, Icon::Plus, 34.0, false, "Add folder").clicked() {
                        if let Some(dir) = rfd::FileDialog::new().pick_folder() {
                            self.open_path(&dir);
                        }
                    }
                    if k::pill_button(ui, Some(Icon::Play), "Demo Reel", false).on_hover_text("Play 60s built-in 720p showcase").clicked() {
                        self.open_demo();
                    }
                    egui::Frame::new()
                        .fill(k::card())
                        .stroke(Stroke::new(0.8_f32, k::border_subtle()))
                        .corner_radius(17.0)
                        .inner_margin(egui::Margin::symmetric(5, 3))
                        .show(ui, |ui| {
                            ui.horizontal(|ui| {
                                ui.spacing_mut().item_spacing.x = 4.0;
                                if k::icon_button(ui, Icon::Folder, 28.0, false, "Open File").clicked() {
                                    self.pick_open_file();
                                }
                                if k::icon_button(ui, Icon::Link, 28.0, self.show_url, "Stream URL (HTTP / HLS / DASH)").clicked() {
                                    self.show_url = !self.show_url;
                                }
                            });
                        });
                });
            });

            if self.s.home_view != HomeViewTab::Settings {
                self.advanced_sort_panel(ui, tune_anchor);
                if self.show_url {
                    ui.add_space(8.0);
                    self.url_dialog_card(ui);
                }
                if self.show_new_folder {
                    ui.add_space(8.0);
                    self.new_folder_dialog_card(ui);
                }

                // Row 2: Unified Quick Filters / Breadcrumb Strip + Quiet Status Summary
                ui.add_space(10.0);
                ui.horizontal(|ui| {
                    ui.spacing_mut().item_spacing.x = 6.0;
                    if self.s.home_view == HomeViewTab::Explorer {
                        if let Some(dir) = self.explorer_dir.clone() {
                            ui.horizontal_wrapped(|ui| {
                                ui.spacing_mut().item_spacing = vec2(6.0, 4.0);
                                if ui.add(egui::Label::new(RichText::new("‹ Up").size(12.5).color(k::text())).sense(Sense::click())).on_hover_text("Parent folder (Esc)").clicked() {
                                    let root = media::path_drive_root(&dir);
                                    self.explorer_dir = if dir == root { None } else { dir.parent().map(Path::to_path_buf) };
                                }
                                ui.label(RichText::new("·").size(12.5).color(k::text3()));
                                if ui.add(egui::Label::new(RichText::new("This PC").size(12.5).color(k::text2())).sense(Sense::click())).clicked() {
                                    self.explorer_dir = None;
                                }
                                let crumbs = media::explorer_breadcrumbs(&dir);
                                let last = crumbs.len().saturating_sub(1);
                                for (i, (label, path)) in crumbs.into_iter().enumerate() {
                                    ui.label(RichText::new("›").size(12.5).color(k::text3()));
                                    let col = if i == last { k::text() } else { k::text2() };
                                    if ui.add(egui::Label::new(RichText::new(&label).size(12.5).color(col)).sense(Sense::click())).clicked() {
                                        self.explorer_dir = Some(path);
                                    }
                                }
                            });
                        } else {
                            let all_tab = HomeViewTab::Explorer;
                            if k::chip(ui, "All", self.s.home_view == HomeViewTab::Explorer).clicked() {
                                self.s.home_view = all_tab;
                                self.s.save();
                            }
                            if k::chip(ui, "Recent", false).clicked() {
                                self.s.home_view = HomeViewTab::Recent;
                                self.s.save();
                            }
                            let fav_n = self.items.iter().filter(|it| self.s.favorites.contains(&it.key)).count();
                            let fav_lbl = if fav_n > 0 { format!("Favorites ({fav_n})") } else { "Favorites".into() };
                            if k::chip(ui, &fav_lbl, false).clicked() {
                                self.s.home_view = HomeViewTab::Favorites;
                                self.s.save();
                            }
                        }
                    } else if matches!(self.s.home_view, HomeViewTab::AllVideos | HomeViewTab::Recent | HomeViewTab::Favorites)
                        && self.folder_filter.is_none()
                    {
                        if k::chip(ui, "All", self.s.home_view == HomeViewTab::AllVideos).clicked() {
                            self.s.home_view = HomeViewTab::AllVideos;
                            self.s.save();
                        }
                        if k::chip(ui, "Recent", self.s.home_view == HomeViewTab::Recent).clicked() {
                            self.s.home_view = HomeViewTab::Recent;
                            self.s.save();
                        }
                        let fav_n = self.items.iter().filter(|it| self.s.favorites.contains(&it.key)).count();
                        let fav_lbl = if fav_n > 0 { format!("Favorites ({fav_n})") } else { "Favorites".into() };
                        if k::chip(ui, &fav_lbl, self.s.home_view == HomeViewTab::Favorites).clicked() {
                            self.s.home_view = HomeViewTab::Favorites;
                            self.s.save();
                        }
                    }

                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        let d_s = if drives.len() == 1 { "" } else { "s" };
                        let f_s = if folders.len() == 1 { "" } else { "s" };
                        let v_s = if total_videos == 1 { "" } else { "s" };
                        let summary = match self.s.home_view {
                            HomeViewTab::Explorer => {
                                if self.scan_rx.is_some() {
                                    format!("{total_videos} video{v_s}  ·  Indexing…")
                                } else {
                                    format!("{total_videos} video{v_s}  ·  {} folder{f_s}  ·  {} drive{d_s}", folders.len(), drives.len())
                                }
                            }
                            HomeViewTab::Folders => format!("{} folders  ·  {}", folders.len(), self.s.sort.label()),
                            HomeViewTab::AllVideos => format!("{total_videos} videos  ·  {}", self.s.sort.label()),
                            HomeViewTab::Recent => "Latest additions".into(),
                            HomeViewTab::Favorites => {
                                let fav_n = self.items.iter().filter(|it| self.s.favorites.contains(&it.key)).count();
                                format!("{fav_n} starred")
                            }
                            HomeViewTab::Settings => String::new(),
                        };
                        if !summary.is_empty() {
                            ui.label(RichText::new(summary).size(11.5).monospace().color(k::text3()));
                        }
                    });
                });
            }

            if self.tools.is_none() {
                ui.add_space(8.0);
                k::bento_frame().show(ui, |ui| {
                    ui.label(RichText::new("FFmpeg video engine not detected — install FFmpeg (winget install Gyan.FFmpeg) to play local files. Reference Reel runs standalone.").color(k::text2()));
                });
            }

            ui.add_space(8.0);
            self.home_jam_card(ui);
            self.home_jam_modal_ui(ui.ctx());

            ui.add_space(10.0);

            let cur = self.current.as_ref().map(|c| c.source.clone()).unwrap_or_default();
            let mut open: Option<(String, String, bool)> = None;
            let mut open_folder_first: Option<PathBuf> = None;
            let mut action_to_run: Option<(String, VideoAction)> = None;

            let bottom_nav_h = if has_rail { 0.0 } else { 70.0 };
            let scroll_h = (ui.available_height() - bottom_nav_h).max(160.0);
            ui.allocate_ui_with_layout(vec2(content_w, scroll_h), Layout::top_down(Align::LEFT), |ui| {
                egui::ScrollArea::vertical()
                    .id_salt("mx-home-scroll")
                    .auto_shrink([false, false])
                    .show(ui, |ui| {
                    let at_root = (self.s.home_view == HomeViewTab::Explorer && self.explorer_dir.is_none())
                        || (self.s.home_view == HomeViewTab::AllVideos && self.folder_filter.is_none() && self.drive_filter.is_none());
                    if self.search.is_empty() && at_root {
                        let cw: Vec<usize> = (0..self.items.len())
                            .filter(|&i| self.s.resume.get(&self.items[i].key).copied().unwrap_or(0.0) > 1.0)
                            .take(8)
                            .collect();
                        if !cw.is_empty() {
                            k::section(ui, "CONTINUE WATCHING");
                            let cw_cols = if content_w >= 840.0 { 3 } else if content_w >= 520.0 { 2 } else { 1 };
                            let gap = 12.0;
                            let cw_w = ((content_w - gap * (cw_cols - 1) as f32) / cw_cols as f32).floor();
                            if cw.len() <= cw_cols * 2 {
                                for chunk in cw.chunks(cw_cols) {
                                    ui.horizontal(|ui| {
                                        ui.spacing_mut().item_spacing.x = gap;
                                        for &idx in chunk {
                                            self.request_item_meta(idx);
                                            let it = &self.items[idx];
                                            let pos = self.s.resume.get(&it.key).copied().unwrap_or(0.0);
                                            let dur = it.info.as_ref().map_or(0.0, |i| i.duration);
                                            let progress = if dur > 0.0 { (pos / dur) as f32 } else { 0.15 };
                                            if continue_card(ui, cw_w, &it.name, &format!("Resume {}", k::fmt_time(pos)), it.thumb.as_ref(), progress).clicked() {
                                                open = Some((it.key.clone(), it.name.clone(), false));
                                            }
                                        }
                                    });
                                    ui.add_space(10.0);
                                }
                            } else {
                                egui::ScrollArea::horizontal()
                                    .id_salt("mx-continue-strip")
                                    .max_height(186.0)
                                    .auto_shrink([false, true])
                                    .show(ui, |ui| {
                                        ui.horizontal(|ui| {
                                            ui.spacing_mut().item_spacing.x = gap;
                                            for idx in cw {
                                                self.request_item_meta(idx);
                                                let it = &self.items[idx];
                                                let pos = self.s.resume.get(&it.key).copied().unwrap_or(0.0);
                                                let dur = it.info.as_ref().map_or(0.0, |i| i.duration);
                                                let progress = if dur > 0.0 { (pos / dur) as f32 } else { 0.15 };
                                                if continue_card(ui, cw_w, &it.name, &format!("Resume {}", k::fmt_time(pos)), it.thumb.as_ref(), progress).clicked() {
                                                    open = Some((it.key.clone(), it.name.clone(), false));
                                                }
                                            }
                                        });
                                    });
                            }
                            ui.add_space(6.0);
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
                                    .unwrap_or_else(|| media::drive_display_name(&dir));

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
                                        });
                                    }
                                });
                                ui.add_space(8.0);

                                if subfolders.is_empty() && direct_videos.is_empty() {
                                    k::bento_frame().show(ui, |ui| {
                                        ui.label(RichText::new("No videos or subfolders match here. Clear search or go Up.").color(k::text2()));
                                    });
                                } else {
                                    let view_mode = self.s.view_mode();
                                    let grid = view_mode.is_card_layout();
                                    let folders_first = self.s.home_folders_first;
                                    let mut next_sub: Option<PathBuf> = None;

                                    if folders_first && !subfolders.is_empty() {
                                        render_subfolders_block(ui, &subfolders, grid, content_w, &mut next_sub);
                                    }

                                    if !direct_videos.is_empty() {
                                        k::section(ui, &format!("VIDEOS ({})", direct_videos.len()));
                                        self.render_video_indices(ui, &direct_videos, view_mode, content_w, &cur, &mut open, &mut action_to_run);
                                        ui.add_space(8.0);
                                    }

                                    if !folders_first && !subfolders.is_empty() {
                                        render_subfolders_block(ui, &subfolders, grid, content_w, &mut next_sub);
                                    }
                                    if let Some(p) = next_sub {
                                        self.explorer_dir = Some(p);
                                    }
                                }
                            } else {
                                k::section(ui, &format!("DRIVES & VOLUMES ({})", drives.len()));
                                if drives.is_empty() {
                                    k::bento_frame().show(ui, |ui| {
                                        let msg = if self.scan_rx.is_some() {
                                            "Scanning device drives and folders for videos…"
                                        } else {
                                            "No local drives indexed yet. Click + Folder or turn on All Drives."
                                        };
                                        ui.label(RichText::new(msg).color(k::text2()));
                                    });
                                } else {
                                    let cols = if content_w >= 840.0 { 3 } else if content_w >= 520.0 { 2 } else { 1 };
                                    let gap = 12.0;
                                    let card_w = ((content_w - gap * (cols - 1) as f32) / cols as f32).floor();
                                    for chunk in drives.chunks(cols) {
                                        ui.horizontal(|ui| {
                                            ui.spacing_mut().item_spacing.x = gap;
                                            for d in chunk {
                                                let share = if total_videos > 0 {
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
                                                if drive_card(ui, card_w, &d.short_tag, &d.label, &meta, share, d.has_new).clicked() {
                                                    self.explorer_dir = Some(d.root.clone());
                                                }
                                            }
                                        });
                                        ui.add_space(10.0);
                                    }
                                }

                                let quick = self.quick_access_dirs();
                                if !quick.is_empty() && self.search.is_empty() {
                                    ui.add_space(6.0);
                                    k::section(ui, "QUICK LIBRARY FOLDERS");
                                    let cols = if content_w >= 860.0 { 3 } else if content_w >= 540.0 { 2 } else { 1 };
                                    let gap = 12.0;
                                    let card_w = ((content_w - gap * (cols - 1) as f32) / cols as f32).floor();
                                    for chunk in quick.chunks(cols) {
                                        ui.horizontal(|ui| {
                                            ui.spacing_mut().item_spacing.x = gap;
                                            for (name, path, count) in chunk {
                                                let meta = format!("{count} video{}", if *count == 1 { "" } else { "s" });
                                                let pstr = path.to_string_lossy().to_string();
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
                                }
                            }
                        }

                        HomeViewTab::Folders => {
                            if self.folder_filter.is_none() {
                                ui.horizontal_wrapped(|ui| {
                                    ui.spacing_mut().item_spacing = vec2(6.0, 6.0);
                                    if k::chip(ui, &format!("All Drives ({total_videos})"), self.drive_filter.is_none()).clicked() {
                                        self.drive_filter = None;
                                        self.flat_limit = 240;
                                    }
                                    for d in &drives {
                                        if k::chip(ui, &format!("{} ({})", d.short_tag, d.video_count), self.drive_filter.as_ref() == Some(&d.root)).clicked() {
                                            self.drive_filter = Some(d.root.clone());
                                            self.flat_limit = 240;
                                        }
                                    }
                                    if k::chip(ui, "+ New Folder", self.show_new_folder).clicked() {
                                        self.show_new_folder = !self.show_new_folder;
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
                                    let cols = if content_w >= 860.0 { 3 } else if content_w >= 540.0 { 2 } else { 1 };
                                    let gap = 12.0;
                                    let card_w = ((content_w - gap * (cols - 1) as f32) / cols as f32).floor();
                                    for chunk in slice.chunks(cols) {
                                        ui.horizontal(|ui| {
                                            ui.spacing_mut().item_spacing.x = gap;
                                            for f in chunk {
                                                let meta = format!("{} video{}  ·  {}", f.count, if f.count == 1 { "" } else { "s" }, k::fmt_size(f.total_size));
                                                let path_hint = f.path.to_string_lossy().to_string();
                                                if folder_grid_card(ui, card_w, &f.name, &meta, &path_hint, f.has_new).clicked() {
                                                    self.folder_filter = Some(f.path.clone());
                                                }
                                            }
                                        });
                                        ui.add_space(10.0);
                                    }
                                } else {
                                    for f in slice {
                                        let meta = format!("{} video{}  ·  {}", f.count, if f.count == 1 { "" } else { "s" }, k::fmt_size(f.total_size));
                                        let sub_path = f.path.to_string_lossy().to_string();
                                        if folder_list_row(ui, &f.name, &sub_path, &meta, f.has_new).clicked() {
                                            self.folder_filter = Some(f.path.clone());
                                        }
                                        ui.add_space(4.0);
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
                                    if k::chip(ui, "Open in Explorer", false).clicked() {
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
                            ui.horizontal_wrapped(|ui| {
                                ui.spacing_mut().item_spacing = vec2(6.0, 6.0);
                                if k::chip(ui, &format!("All Drives ({total_videos})"), self.drive_filter.is_none()).clicked() {
                                    self.drive_filter = None;
                                    self.flat_limit = 240;
                                }
                                for d in &drives {
                                    if k::chip(ui, &format!("{} ({})", d.short_tag, d.video_count), self.drive_filter.as_ref() == Some(&d.root)).clicked() {
                                        self.drive_filter = Some(d.root.clone());
                                        self.flat_limit = 240;
                                    }
                                }
                            });
                            ui.add_space(8.0);

                            let list = self.visible_items();
                            let total_l = list.len();
                            if list.is_empty() && self.scan_rx.is_none() {
                                ui.add_space(16.0);
                                k::bento_frame().show(ui, |ui| {
                                    ui.label(RichText::new("No matching videos found. Try another search or drive filter.").color(k::text2()));
                                });
                            } else {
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
                        }

                        HomeViewTab::Recent => {
                            let mut indices: Vec<usize> = (0..self.items.len()).collect();
                            indices.sort_by(|&a, &b| self.items[b].modified.cmp(&self.items[a].modified));
                            let q = self.search.to_lowercase();
                            if !q.is_empty() {
                                indices.retain(|&i| self.items[i].name.to_lowercase().contains(&q));
                            }
                            indices.truncate(60);
                            if indices.is_empty() {
                                k::bento_frame().show(ui, |ui| {
                                    ui.label(RichText::new("No recent videos found yet.").color(k::text2()));
                                });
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
                                k::bento_frame().show(ui, |ui| {
                                    ui.label(RichText::new("No favorite videos yet. Click the star icon or right-click any video to add it to Favorites.").color(k::text2()));
                                });
                            } else {
                                let view_mode = self.s.view_mode();
                                self.render_video_indices(ui, &favs, view_mode, content_w, &cur, &mut open, &mut action_to_run);
                            }
                        }

                        HomeViewTab::Settings => {
                            self.home_settings_workspace(ui, content_w);
                        }
                    }
                });
            });

            if !has_rail {
                let dock_w = (content_w - 24.0).clamp(280.0, 480.0);
                let dock_pos = pos2(avail.center().x, avail.bottom() - 14.0);
                let tabs = [
                    (HomeViewTab::Explorer, "Explorer"),
                    (HomeViewTab::Folders, "Folders"),
                    (HomeViewTab::AllVideos, "Videos"),
                    (HomeViewTab::Favorites, "Favorites"),
                    (HomeViewTab::Settings, "Settings"),
                ];
                egui::Area::new(egui::Id::new("home-floating-bottom-nav"))
                    .order(egui::Order::Foreground)
                    .pivot(Align2::CENTER_BOTTOM)
                    .fixed_pos(dock_pos)
                    .show(ui.ctx(), |ui| {
                        egui::Frame::new()
                            .fill(k::glass())
                            .stroke(Stroke::new(0.8_f32, k::border()))
                            .corner_radius(22.0)
                            .inner_margin(egui::Margin::same(4))
                            .shadow(k::soft_shadow())
                            .show(ui, |ui| {
                                ui.set_width(dock_w);
                                if let Some(next_tab) = home_pill_bar(ui, self.s.home_view, &tabs) {
                                    self.s.home_view = next_tab;
                                    self.folder_filter = None;
                                    self.flat_limit = 240;
                                    self.s.save();
                                }
                            });
                    });
            }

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
                    VideoAction::CopyPath => {
                        ui.ctx().copy_text(key);
                        self.toast("Path copied to clipboard".into());
                    }
                    VideoAction::Reveal => {
                        let p = PathBuf::from(&key);
                        if let Some(parent) = p.parent() {
                            self.go_explorer_dir(Some(parent.to_path_buf()));
                        }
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
        let gap_y = if display_mode == VideoDisplayMode::Compact { 2.0 } else { 4.0 };
        match view_mode {
            VideoViewMode::Grid => {
                let cols = if content_w >= 860.0 { 3 } else if content_w >= 540.0 { 2 } else { 1 };
                let gap = if display_mode == VideoDisplayMode::Compact { 9.0 } else { 12.0 };
                let card_w = ((content_w - gap * (cols - 1) as f32) / cols as f32).floor();
                for chunk in indices.chunks(cols) {
                    ui.horizontal(|ui| {
                        ui.spacing_mut().item_spacing.x = gap;
                        for &idx in chunk {
                            self.request_item_meta(idx);
                            let it = &self.items[idx];
                            let dur = it.info.as_ref().map_or(0.0, |i| i.duration);
                            let ext_tag = it.path.extension().map(|e| e.to_string_lossy().to_uppercase()).unwrap_or_default();
                            let meta = if is_clean {
                                String::new()
                            } else if dur > 0.0 {
                                format!("{}  ·  {}  ·  {}", k::fmt_time(dur), k::fmt_size(it.size), ext_tag)
                            } else {
                                format!("{}  ·  {}", k::fmt_size(it.size), ext_tag)
                            };
                            let res = if is_clean { None } else { it.info.as_ref().and_then(|i| i.resolution_label()) };
                            let cc = !is_clean && (it.has_subs || it.info.as_ref().is_some_and(|i| !i.subtitles.is_empty()));
                            let progress = if is_clean { 0.0 } else { self.s.resume.get(&it.key).map_or(0.0, |p| if dur > 0.0 { (p / dur) as f32 } else { 0.0 }) };
                            let is_fav = self.s.favorites.contains(&it.key);
                            let (resp, fav_clicked) = video_grid_card(
                                ui,
                                card_w,
                                &it.name,
                                &meta,
                                res.as_deref(),
                                cc,
                                is_fav,
                                it.thumb.as_ref(),
                                progress,
                                it.key == cur,
                            );
                            if fav_clicked {
                                *action_to_run = Some((it.key.clone(), VideoAction::ToggleFav));
                            } else if resp.clicked() {
                                *open = Some((it.key.clone(), it.name.clone(), false));
                            }
                            attach_video_context_menu(&resp, &it.key, is_fav, action_to_run);
                        }
                    });
                    ui.add_space(if display_mode == VideoDisplayMode::Compact { 7.0 } else { 10.0 });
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
                                let is_hero = (g_idx % 2 == 0 && pos_in_row == 0) || (g_idx % 2 == 1 && pos_in_row == items_ordered.len() - 1);
                                let w = if is_hero { hero_w } else { tile_w };
                                self.request_item_meta(idx);
                                let it = &self.items[idx];
                                let dur = it.info.as_ref().map_or(0.0, |i| i.duration);
                                let ext_tag = it.path.extension().map(|e| e.to_string_lossy().to_uppercase()).unwrap_or_default();
                                let folder_name = it.folder.file_name().map(|n| n.to_string_lossy().to_string()).unwrap_or_default();
                                let meta = if is_hero {
                                    if dur > 0.0 {
                                        format!("{}  ·  {}  ·  {}  ·  {}", folder_name, k::fmt_time(dur), k::fmt_size(it.size), ext_tag)
                                    } else {
                                        format!("{}  ·  {}  ·  {}", folder_name, k::fmt_size(it.size), ext_tag)
                                    }
                                } else if dur > 0.0 {
                                    format!("{}  ·  {}  ·  {}", k::fmt_time(dur), k::fmt_size(it.size), ext_tag)
                                } else {
                                    format!("{}  ·  {}", k::fmt_size(it.size), ext_tag)
                                };
                                let res = it.info.as_ref().and_then(|i| i.resolution_label());
                                let cc = it.has_subs || it.info.as_ref().is_some_and(|i| !i.subtitles.is_empty());
                                let progress = self.s.resume.get(&it.key).map_or(0.0, |p| if dur > 0.0 { (p / dur) as f32 } else { 0.0 });
                                let is_fav = self.s.favorites.contains(&it.key);
                                let (resp, fav_clicked) = video_flex_card(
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
                                    it.key == cur,
                                );
                                if fav_clicked {
                                    *action_to_run = Some((it.key.clone(), VideoAction::ToggleFav));
                                } else if resp.clicked() {
                                    *open = Some((it.key.clone(), it.name.clone(), false));
                                }
                                attach_video_context_menu(&resp, &it.key, is_fav, action_to_run);
                            }
                        });
                    } else {
                        let hero_idx = group[0];
                        self.request_item_meta(hero_idx);
                        {
                            let it = &self.items[hero_idx];
                            let dur = it.info.as_ref().map_or(0.0, |i| i.duration);
                            let ext_tag = it.path.extension().map(|e| e.to_string_lossy().to_uppercase()).unwrap_or_default();
                            let folder_name = it.folder.file_name().map(|n| n.to_string_lossy().to_string()).unwrap_or_default();
                            let meta = format!("{}  ·  {}  ·  {}", folder_name, k::fmt_size(it.size), ext_tag);
                            let res = it.info.as_ref().and_then(|i| i.resolution_label());
                            let cc = it.has_subs || it.info.as_ref().is_some_and(|i| !i.subtitles.is_empty());
                            let progress = self.s.resume.get(&it.key).map_or(0.0, |p| if dur > 0.0 { (p / dur) as f32 } else { 0.0 });
                            let is_fav = self.s.favorites.contains(&it.key);
                            let (resp, fav_clicked) = video_flex_card(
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
                            );
                            if fav_clicked {
                                *action_to_run = Some((it.key.clone(), VideoAction::ToggleFav));
                            } else if resp.clicked() {
                                *open = Some((it.key.clone(), it.name.clone(), false));
                            }
                            attach_video_context_menu(&resp, &it.key, is_fav, action_to_run);
                        }
                        if group.len() > 1 {
                            ui.add_space(10.0);
                            let idx = group[1];
                            self.request_item_meta(idx);
                            let it = &self.items[idx];
                            let dur = it.info.as_ref().map_or(0.0, |i| i.duration);
                            let ext_tag = it.path.extension().map(|e| e.to_string_lossy().to_uppercase()).unwrap_or_default();
                            let meta = if dur > 0.0 {
                                format!("{}  ·  {}  ·  {}", k::fmt_time(dur), k::fmt_size(it.size), ext_tag)
                            } else {
                                format!("{}  ·  {}", k::fmt_size(it.size), ext_tag)
                            };
                            let res = it.info.as_ref().and_then(|i| i.resolution_label());
                            let cc = it.has_subs || it.info.as_ref().is_some_and(|i| !i.subtitles.is_empty());
                            let progress = self.s.resume.get(&it.key).map_or(0.0, |p| if dur > 0.0 { (p / dur) as f32 } else { 0.0 });
                            let is_fav = self.s.favorites.contains(&it.key);
                            let (resp, fav_clicked) = video_grid_card(ui, content_w, &it.name, &meta, res.as_deref(), cc, is_fav, it.thumb.as_ref(), progress, it.key == cur);
                            if fav_clicked {
                                *action_to_run = Some((it.key.clone(), VideoAction::ToggleFav));
                            } else if resp.clicked() {
                                *open = Some((it.key.clone(), it.name.clone(), false));
                            }
                            attach_video_context_menu(&resp, &it.key, is_fav, action_to_run);
                        }
                    }
                    ui.add_space(10.0);
                }
            }

            VideoViewMode::Details => {
                video_details_header(ui, content_w);
                ui.add_space(4.0);
                for &idx in indices {
                    self.request_item_meta(idx);
                    let it = &self.items[idx];
                    let dur = it.info.as_ref().map_or(0.0, |i| i.duration);
                    let ext_tag = it.path.extension().map(|e| e.to_string_lossy().to_uppercase()).unwrap_or_else(|| "VIDEO".into());
                    let folder_name = it.folder.file_name().map(|n| n.to_string_lossy().to_string()).unwrap_or_else(|| it.folder.to_string_lossy().to_string());
                    let res_str = it.info.as_ref().map_or_else(
                        || "—".into(),
                        |i| if i.width > 0 && i.height > 0 { format!("{}×{}", i.width, i.height) } else { i.resolution_label().unwrap_or_else(|| "—".into()) },
                    );
                    let dur_str = if dur > 0.0 { k::fmt_time(dur) } else { "—".into() };
                    let size_str = k::fmt_size(it.size);
                    let mod_str = fmt_modified_age(it.modified);
                    let cc = it.has_subs || it.info.as_ref().is_some_and(|i| !i.subtitles.is_empty());
                    let progress = self.s.resume.get(&it.key).map_or(0.0, |p| if dur > 0.0 { (p / dur) as f32 } else { 0.0 });
                    let is_fav = self.s.favorites.contains(&it.key);
                    let (resp, fav_clicked) = video_details_row(
                        ui,
                        content_w,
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
                        it.key == cur,
                    );
                    if fav_clicked {
                        *action_to_run = Some((it.key.clone(), VideoAction::ToggleFav));
                    } else if resp.clicked() {
                        *open = Some((it.key.clone(), it.name.clone(), false));
                    }
                    attach_video_context_menu(&resp, &it.key, is_fav, action_to_run);
                    ui.add_space(4.0);
                }
            }

            VideoViewMode::List => {
                for &idx in indices {
                    self.request_item_meta(idx);
                    let it = &self.items[idx];
                    let dur = it.info.as_ref().map_or(0.0, |i| i.duration);
                    let ext_tag = it.path.extension().map(|e| e.to_string_lossy().to_uppercase()).unwrap_or_default();
                    let meta = if is_clean {
                        String::new()
                    } else if dur > 0.0 {
                        format!("{}  ·  {}  ·  {}", k::fmt_time(dur), k::fmt_size(it.size), ext_tag)
                    } else {
                        format!("{}  ·  {}", k::fmt_size(it.size), ext_tag)
                    };
                    let res = if is_clean { None } else { it.info.as_ref().and_then(|i| i.resolution_label()) };
                    let cc = !is_clean && (it.has_subs || it.info.as_ref().is_some_and(|i| !i.subtitles.is_empty()));
                    let progress = if is_clean { 0.0 } else { self.s.resume.get(&it.key).map_or(0.0, |p| if dur > 0.0 { (p / dur) as f32 } else { 0.0 }) };
                    let is_fav = self.s.favorites.contains(&it.key);
                    let (resp, fav_clicked) = media_row_fav(
                        ui,
                        &it.name,
                        &meta,
                        res.as_deref(),
                        cc,
                        is_fav,
                        it.thumb.as_ref(),
                        progress,
                        it.key == cur,
                    );
                    if fav_clicked {
                        *action_to_run = Some((it.key.clone(), VideoAction::ToggleFav));
                    } else if resp.clicked() {
                        *open = Some((it.key.clone(), it.name.clone(), false));
                    }
                    attach_video_context_menu(&resp, &it.key, is_fav, action_to_run);
                    ui.add_space(gap_y);
                }
            }
        }
    }

    fn home_settings_workspace(&mut self, ui: &mut Ui, content_w: f32) {
        let mut save = false;
        let active_tab = ui.ctx().data_mut(|d| *d.get_temp_mut_or(egui::Id::new("home-settings-tab"), 0u8));
        if let Some(next_tab) = k::segmented_tabs(
            ui,
            egui::Id::new("home-settings-tabs"),
            active_tab,
            &[(0u8, "Playback"), (1u8, "Display & Files"), (2u8, "Gestures")],
            34.0,
        ) {
            ui.ctx().data_mut(|d| d.insert_temp(egui::Id::new("home-settings-tab"), next_tab));
        }
        ui.add_space(12.0);
        ui.vertical(|ui| {
            ui.set_width(content_w.min(760.0));
            match active_tab {
                0 => save |= self.settings_playback_card(ui),
                1 => save |= self.settings_appearance_card(ui),
                _ => save |= self.settings_gestures_card(ui),
            }
        });
        if save {
            self.s.save();
        }
    }

    fn settings_playback_card(&mut self, ui: &mut Ui) -> bool {
        let mut save = false;
        k::bento_frame().show(ui, |ui| {
            let w = ui.available_width();
            ui.spacing_mut().slider_width = (w * 0.44).clamp(130.0, 210.0);
            ui.label(RichText::new("PLAYBACK & DECODER").size(11.5).monospace().color(k::text3()));
            ui.add_space(8.0);
            save |= ui.add(egui::Slider::new(&mut self.s.seek_step, 1.0..=60.0).text("Jump step").suffix(" s").step_by(1.0)).changed();
            save |= ui.add(egui::Slider::new(&mut self.s.fast_speed, 1.25..=m::SPEED_MAX).text("Hold speed").suffix("×").step_by(0.25)).changed();
            let mut idx = self.s.auto_hide_index as f32;
            let label = format!("Auto-hide HUD ({:.1} s)", m::auto_hide_ms(self.s.auto_hide_index) as f64 / 1000.0);
            if ui.add(egui::Slider::new(&mut idx, 0.0..=m::AUTO_HIDE_MAX_INDEX as f32).step_by(1.0).show_value(false).text(label)).changed() {
                self.s.auto_hide_index = idx as u32;
                save = true;
            }
            ui.add_space(8.0);
            ui.label(RichText::new("Decoder").size(12.5).color(k::text2()));
            ui.add_space(2.0);
            let hw_w = ((w - 8.0) * 0.5).floor();
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = 8.0;
                for (hw, name) in [(false, "Software (SW)"), (true, "Hardware (HW)")] {
                    if k::chip_fixed(ui, name, hw_w, self.s.hw_decode == hw).clicked() && self.s.hw_decode != hw {
                        self.s.hw_decode = hw;
                        save = true;
                    }
                }
            });
            ui.add_space(8.0);
            ui.label(RichText::new("Loop Mode").size(12.5).color(k::text2()));
            ui.add_space(2.0);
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
            save |= k::switch(ui, &mut self.s.resume_enabled, "Resume playback position").changed();
            save |= k::switch(ui, &mut self.s.shuffle, "Shuffle playlist").changed();
            save |= k::switch(ui, &mut self.s.sleep_finish_current, "Sleep timer: finish current video").changed();
        });
        save
    }

    fn settings_appearance_card(&mut self, ui: &mut Ui) -> bool {
        let mut save = false;
        k::bento_frame().show(ui, |ui| {
            let w = ui.available_width();
            ui.label(RichText::new("APPEARANCE & STORAGE").size(11.5).monospace().color(k::text3()));
            ui.add_space(8.0);
            ui.label(RichText::new("Theme").size(12.5).color(k::text2()));
            ui.add_space(2.0);
            let mode_w = ((w - 16.0) / 3.0).floor();
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = 8.0;
                for mode in ThemeMode::ALL {
                    if k::chip_fixed(ui, mode.label(), mode_w, self.s.theme_mode == mode).clicked() {
                        self.s.theme_mode = mode;
                        save = true;
                    }
                }
            });
            ui.add_space(6.0);
            save |= k::switch(ui, &mut self.s.ambient_light, "Ambient video edge lighting").changed();
            save |= k::switch(ui, &mut self.s.seek_preview, "Timeline hover thumbnail previews").changed();
            save |= k::switch(ui, &mut self.s.hq_scaling, "High-quality Lanczos scaling").changed();
            save |= k::switch(ui, &mut self.s.reduce_motion, "Reduce motion (instant transitions)").changed();
            if k::switch(ui, &mut self.s.show_hidden, "Show hidden files & folders").changed() {
                save = true;
                self.rescan();
            }
            ui.add_space(6.0);
            ui.label(RichText::new("GX Player v2.0  ·  GRAVIT × Apple × MX Player").size(11.5).color(k::text3()));
        });
        save
    }

    fn settings_gestures_card(&mut self, ui: &mut Ui) -> bool {
        let mut save = false;
        k::bento_frame().show(ui, |ui| {
            ui.horizontal(|ui| {
                ui.label(RichText::new("MX GESTURE ENGINE (0x33F9)").size(11.5).monospace().color(k::text3()));
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    if k::chip(ui, "Restore Defaults", false).clicked() {
                        self.s.gestures = m::DEFAULT_GESTURES;
                        save = true;
                    }
                });
            });
            ui.add_space(6.0);
            for (bit, name, how) in m::GESTURES {
                let mut on = self.s.gestures & bit != 0;
                if k::switch(ui, &mut on, name).on_hover_text(how).changed() {
                    if on {
                        self.s.gestures |= bit;
                    } else {
                        self.s.gestures &= !bit;
                    }
                    save = true;
                }
            }
        });
        save
    }
}

fn render_subfolders_block(
    ui: &mut Ui,
    subfolders: &[ExplorerSubfolder],
    grid: bool,
    content_w: f32,
    next_sub: &mut Option<PathBuf>,
) {
    k::section(ui, &format!("FOLDERS ({})", subfolders.len()));
    if grid {
        let cols = if content_w >= 860.0 { 3 } else if content_w >= 540.0 { 2 } else { 1 };
        let gap = 12.0;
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
                    if folder_grid_card(ui, card_w, &sf.name, &meta, &k::fmt_size(sf.total_size), sf.has_new).clicked() {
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
            } else {
                sf.path.to_string_lossy().to_string()
            };
            if folder_list_row(ui, &sf.name, &hint, &meta, sf.has_new).clicked() {
                *next_sub = Some(sf.path.clone());
            }
            ui.add_space(4.0);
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
    let hover = k::spring_bool(ui.ctx(), resp.id.with("hover"), resp.hovered(), 0.14, 1.0, false);
    let sel = k::spring_bool(ui.ctx(), resp.id.with("sel"), selected, 0.22, 1.0, false);
    let press = if resp.is_pointer_button_down_on() { 0.99 } else { 1.0 };
    let rect = Rect::from_center_size(slot.center(), slot.size() * press);
    let p = ui.painter();
    let bg = k::mix(k::mix(k::card(), k::card_hi(), hover), k::card_max(), sel);
    p.rect_filled(rect, 14.0, bg);
    let border_col = if sel > 0.05 {
        k::border()
    } else {
        k::mix(k::border_subtle(), k::border(), hover)
    };
    p.rect_stroke(rect, 14.0, Stroke::new(1.0_f32, border_col), StrokeKind::Inside);

    let th = Rect::from_min_size(rect.min + vec2(8.0, 8.0), vec2(92.0, 52.0));
    match thumb {
        Some(t) => {
            p.image(t.id(), th, Rect::from_min_max(pos2(0.0, 0.0), pos2(1.0, 1.0)), Color32::WHITE);
        }
        None => {
            p.rect_filled(th, 10.0, k::track_neutral());
            k::paint_icon(p, Icon::Play, Rect::from_center_size(th.center(), vec2(16.0, 16.0)), k::text3());
        }
    }
    p.rect_stroke(th, 10.0, Stroke::new(0.8_f32, k::border_subtle()), StrokeKind::Inside);
    if progress > 0.0 {
        let bar = Rect::from_min_size(pos2(th.left(), th.bottom() - 3.0), vec2(th.width() * progress.min(1.0), 3.0));
        p.rect_filled(bar, 1.5, k::pill_fill());
    }

    let tx = th.right() + 14.0;
    let avail = rect.right() - 62.0 - tx;
    let max_chars = (avail / 7.8).max(6.0) as usize;
    p.text(pos2(tx, rect.top() + 22.0), Align2::LEFT_CENTER, k::ellipsize(title, max_chars), FontId::new(14.5, k::semibold()), k::text());
    let g = p.layout_no_wrap(meta.to_string(), FontId::proportional(12.0), k::text2());
    let y = rect.top() + 45.0;
    let mut x = tx + g.size().x + 8.0;
    p.galley(pos2(tx, y - g.size().y / 2.0), g, k::text2());
    if let Some(c) = chip {
        let cg = p.layout_no_wrap(c.to_string(), FontId::new(11.0, k::semibold()), k::text2());
        let r = Rect::from_min_size(pos2(x, y - 9.0), cg.size() + vec2(10.0, 4.0));
        p.rect_filled(r, 5.0, k::track_neutral());
        p.galley(r.center() - cg.size() / 2.0, cg, k::text2());
        x = r.right() + 6.0;
    }
    if cc {
        k::paint_icon(p, Icon::Subs, Rect::from_center_size(pos2(x + 9.0, y), vec2(15.0, 15.0)), k::text2());
    }

    let fav_rect = Rect::from_center_size(pos2(rect.right() - 38.0, rect.center().y), vec2(26.0, 26.0));
    let fav_resp = ui.interact(fav_rect, resp.id.with("fav"), Sense::click());
    let fav_col = if is_fav {
        k::text()
    } else if fav_resp.hovered() || hover > 0.2 {
        k::text2()
    } else {
        k::text3().gamma_multiply(0.55)
    };
    k::paint_icon(
        ui.painter(),
        if is_fav { Icon::Star } else { Icon::StarOutline },
        Rect::from_center_size(fav_rect.center(), vec2(14.0, 14.0)),
        fav_col,
    );

    if hover > 0.05 || selected {
        k::paint_icon(ui.painter(), Icon::Chevron, Rect::from_center_size(pos2(rect.right() - 14.0, rect.center().y), vec2(10.0, 12.0)), k::text2());
    }
    (resp, fav_resp.clicked())
}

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
    let hover = k::spring_bool(ui.ctx(), resp.id.with("hover"), resp.hovered(), 0.14, 1.0, false);
    let p = ui.painter();
    if hover > 0.02 {
        p.rect_filled(rect, 12.0, k::mix(k::card(), k::card_hi(), hover));
    }
    k::paint_icon(p, Icon::Folder, Rect::from_center_size(pos2(rect.left() + 24.0, rect.center().y), vec2(20.0, 20.0)), k::text());
    p.text(pos2(rect.left() + 48.0, rect.center().y - 9.0), Align2::LEFT_CENTER, k::ellipsize(name, 30), FontId::new(14.0, k::semibold()), k::text());
    p.text(pos2(rect.left() + 48.0, rect.center().y + 10.0), Align2::LEFT_CENTER, meta, FontId::proportional(12.0), k::text2());
    k::paint_icon(p, Icon::Chevron, Rect::from_center_size(pos2(rect.right() - 14.0, rect.center().y), vec2(10.0, 12.0)), k::text3());
    resp
}

fn folder_list_row(ui: &mut Ui, name: &str, path_hint: &str, meta: &str, _is_new: bool) -> egui::Response {
    let w = ui.available_width();
    let (slot, resp) = ui.allocate_exact_size(vec2(w, 60.0), Sense::click());
    let hover = k::spring_bool(ui.ctx(), resp.id.with("hover"), resp.hovered(), 0.14, 1.0, false);
    let press = if resp.is_pointer_button_down_on() { 0.99 } else { 1.0 };
    let rect = Rect::from_center_size(slot.center(), slot.size() * press);
    let p = ui.painter();
    p.rect_filled(rect, 14.0, k::mix(k::card(), k::card_hi(), hover));
    p.rect_stroke(rect, 14.0, Stroke::new(1.0_f32, k::mix(k::border_subtle(), k::border(), hover)), StrokeKind::Inside);

    let icon_bg = Rect::from_center_size(pos2(rect.left() + 30.0, rect.center().y), vec2(38.0, 38.0));
    p.rect_filled(icon_bg, 10.0, k::card_max());
    p.rect_stroke(icon_bg, 10.0, Stroke::new(1.0_f32, k::border_subtle()), StrokeKind::Inside);
    k::paint_icon(p, Icon::Folder, Rect::from_center_size(icon_bg.center(), vec2(20.0, 20.0)), k::text());

    let tx = rect.left() + 60.0;
    let right_reserved = 190.0;
    let max_chars = ((rect.width() - tx + rect.left() - right_reserved) / 7.8).max(12.0) as usize;
    p.text(pos2(tx, rect.center().y - 9.0), Align2::LEFT_CENTER, k::ellipsize(name, max_chars), FontId::new(14.5, k::semibold()), k::text());
    let path_chars = ((rect.width() - tx + rect.left() - right_reserved) / 6.6).max(16.0) as usize;
    p.text(pos2(tx, rect.center().y + 10.0), Align2::LEFT_CENTER, k::ellipsize(path_hint, path_chars), FontId::proportional(11.5), k::text3());
    p.text(pos2(rect.right() - 32.0, rect.center().y), Align2::RIGHT_CENTER, meta, FontId::proportional(12.0), k::text2());
    k::paint_icon(p, Icon::Chevron, Rect::from_center_size(pos2(rect.right() - 16.0, rect.center().y), vec2(10.0, 12.0)), k::text3());
    resp
}

fn folder_grid_card(ui: &mut Ui, width: f32, name: &str, meta: &str, path_hint: &str, _is_new: bool) -> egui::Response {
    let (slot, resp) = ui.allocate_exact_size(vec2(width, 94.0), Sense::click());
    let hover = k::spring_bool(ui.ctx(), resp.id.with("hover"), resp.hovered(), 0.14, 1.0, false);
    let press = if resp.is_pointer_button_down_on() { 0.975 } else { 1.0 };
    let rect = Rect::from_center_size(slot.center(), slot.size() * press);
    let p = ui.painter();
    p.rect_filled(rect, 18.0, k::mix(k::card(), k::card_hi(), hover));
    p.rect_stroke(rect, 18.0, Stroke::new(1.0_f32, k::mix(k::border_subtle(), k::border(), hover)), StrokeKind::Inside);

    let icon_bg = Rect::from_min_size(rect.min + vec2(14.0, 14.0), vec2(38.0, 38.0));
    p.rect_filled(icon_bg, 10.0, k::card_max());
    p.rect_stroke(icon_bg, 10.0, Stroke::new(1.0_f32, k::border_subtle()), StrokeKind::Inside);
    k::paint_icon(p, Icon::Folder, Rect::from_center_size(icon_bg.center(), vec2(20.0, 20.0)), k::text());

    let tx = rect.left() + 62.0;
    let max_chars = ((width - 94.0) / 7.8).max(10.0) as usize;
    p.text(pos2(tx, rect.top() + 24.0), Align2::LEFT_CENTER, k::ellipsize(name, max_chars), FontId::new(14.5, k::semibold()), k::text());
    p.text(pos2(tx, rect.top() + 43.0), Align2::LEFT_CENTER, meta, FontId::proportional(12.0), k::text2());
    let p_chars = ((width - 28.0) / 6.4).max(16.0) as usize;
    p.text(pos2(rect.left() + 14.0, rect.bottom() - 16.0), Align2::LEFT_CENTER, k::ellipsize(path_hint, p_chars), FontId::monospace(10.5), k::text3());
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
    let hover = k::spring_bool(ui.ctx(), resp.id.with("hover"), resp.hovered(), 0.14, 1.0, false);
    let press = if resp.is_pointer_button_down_on() { 0.975 } else { 1.0 };
    let rect = Rect::from_center_size(slot.center(), slot.size() * press);
    let p = ui.painter();
    let bg = if selected { k::card_max() } else { k::mix(k::card(), k::card_hi(), hover) };
    p.rect_filled(rect, 18.0, bg);
    p.rect_stroke(
        rect,
        18.0,
        Stroke::new(if selected { 1.4_f32 } else { 1.0_f32 }, if selected { k::border() } else { k::mix(k::border_subtle(), k::border(), hover) }),
        StrokeKind::Inside,
    );

    let th = Rect::from_min_size(rect.min + vec2(8.0, 8.0), vec2(rect.width() - 16.0, thumb_h - 10.0));
    match thumb {
        Some(t) => {
            p.image(t.id(), th, Rect::from_min_max(pos2(0.0, 0.0), pos2(1.0, 1.0)), Color32::WHITE);
        }
        None => {
            p.rect_filled(th, 12.0, k::track_neutral());
            k::paint_icon(p, Icon::Play, Rect::from_center_size(th.center(), vec2(24.0, 24.0)), k::text3());
        }
    }
    if progress > 0.0 {
        let bar = Rect::from_min_size(pos2(th.left(), th.bottom() - 3.5), vec2(th.width() * progress.min(1.0), 3.5));
        p.rect_filled(bar, 1.5, Color32::WHITE);
    }
    if let Some(c) = chip {
        let cg = p.layout_no_wrap(c.to_string(), FontId::new(10.5, k::semibold()), Color32::WHITE);
        let r = Rect::from_min_size(pos2(th.right() - cg.size().x - 16.0, th.top() + 8.0), cg.size() + vec2(10.0, 5.0));
        p.rect_filled(r, 6.0, Color32::from_black_alpha(195));
        p.galley(r.center() - cg.size() / 2.0, cg, Color32::WHITE);
    }

    let fav_rect = Rect::from_center_size(pos2(th.left() + 18.0, th.top() + 18.0), vec2(24.0, 24.0));
    let fav_resp = ui.interact(fav_rect, resp.id.with("gfav"), Sense::click());
    ui.painter().circle_filled(fav_rect.center(), 12.0, Color32::from_black_alpha(165));
    k::paint_icon(
        ui.painter(),
        if is_fav { Icon::Star } else { Icon::StarOutline },
        Rect::from_center_size(fav_rect.center(), vec2(12.0, 12.0)),
        Color32::WHITE,
    );

    let max_chars = ((width - 30.0) / 7.8).max(10.0) as usize;
    ui.painter().text(pos2(rect.left() + 13.0, th.bottom() + 19.0), Align2::LEFT_CENTER, k::ellipsize(title, max_chars), FontId::new(14.0, k::semibold()), k::text());
    ui.painter().text(pos2(rect.left() + 13.0, th.bottom() + 39.0), Align2::LEFT_CENTER, meta, FontId::proportional(11.5), k::text2());
    if cc {
        k::paint_icon(ui.painter(), Icon::Subs, Rect::from_center_size(pos2(rect.right() - 20.0, th.bottom() + 39.0), vec2(15.0, 15.0)), k::text2());
    }
    (resp, fav_resp.clicked())
}

fn continue_card(ui: &mut Ui, width: f32, title: &str, meta: &str, thumb: Option<&TextureHandle>, progress: f32) -> egui::Response {
    let th_h = 104.0;
    let (slot, resp) = ui.allocate_exact_size(vec2(width, th_h + 48.0), Sense::click());
    let hover = k::spring_bool(ui.ctx(), resp.id.with("hover"), resp.hovered(), 0.14, 1.0, false);
    let press = if resp.is_pointer_button_down_on() { 0.975 } else { 1.0 };
    let rect = Rect::from_center_size(slot.center(), slot.size() * press);
    let p = ui.painter();
    p.rect_filled(rect, 15.0, k::mix(k::card(), k::card_hi(), hover));
    p.rect_stroke(rect, 15.0, Stroke::new(0.8_f32, k::mix(k::border_subtle(), k::border(), hover)), StrokeKind::Inside);

    let th = Rect::from_min_size(rect.min + vec2(6.0, 6.0), vec2(rect.width() - 12.0, th_h - 6.0));
    match thumb {
        Some(t) => {
            p.image(t.id(), th, Rect::from_min_max(pos2(0.0, 0.0), pos2(1.0, 1.0)), Color32::WHITE);
        }
        None => {
            p.rect_filled(th, 10.0, k::track_neutral());
            let play_bg = Rect::from_center_size(th.center(), vec2(34.0, 34.0));
            p.circle_filled(play_bg.center(), 17.0, k::mix(k::card_max(), k::pill_fill(), hover * 0.35));
            k::paint_icon(p, Icon::Play, Rect::from_center_size(th.center() + vec2(1.2, 0.0), vec2(14.0, 14.0)), k::text());
        }
    }
    let bar_bg = Rect::from_min_size(pos2(th.left() + 8.0, th.bottom() - 7.0), vec2((th.width() - 16.0).max(20.0), 3.0));
    p.rect_filled(bar_bg, 1.5, k::border());
    let bar = Rect::from_min_size(bar_bg.min, vec2(bar_bg.width() * progress.clamp(0.05, 1.0), 3.0));
    p.rect_filled(bar, 1.5, k::pill_fill());

    let max_chars = ((width - 28.0) / 7.8).max(12.0) as usize;
    p.text(pos2(rect.left() + 13.0, th.bottom() + 15.0), Align2::LEFT_CENTER, k::ellipsize(title, max_chars), FontId::new(13.5, k::semibold()), k::text());
    let pct = (progress.clamp(0.0, 1.0) * 100.0).round() as u32;
    p.text(pos2(rect.left() + 13.0, th.bottom() + 33.0), Align2::LEFT_CENTER, format!("{meta}  ·  {pct}%"), FontId::monospace(10.5), k::text2());
    resp
}

fn home_pill_bar(ui: &mut Ui, active: HomeViewTab, tabs: &[(HomeViewTab, &str)]) -> Option<HomeViewTab> {
    let w = ui.available_width().max(160.0);
    let (rect, _) = ui.allocate_exact_size(vec2(w, 48.0), Sense::hover());
    let p = ui.painter().clone();
    let idx = tabs.iter().position(|(t, _)| *t == active).unwrap_or(0);
    let smooth_idx = k::spring_f32(ui.ctx(), ui.id().with("home-pill-spring"), idx as f32, 0.22, 1.0, false);
    let cell_w = w / tabs.len().max(1) as f32;
    let pill = Rect::from_min_size(pos2(rect.left() + smooth_idx * cell_w, rect.top()), vec2(cell_w, rect.height())).shrink(2.0);
    p.rect_filled(pill, 18.0, k::pill_fill());
    let mut picked = None;
    for (i, (tab, label)) in tabs.iter().enumerate() {
        let cell = Rect::from_min_size(pos2(rect.left() + i as f32 * cell_w, rect.top()), vec2(cell_w, rect.height()));
        let resp = ui.interact(cell, ui.id().with(("hpill", i)), Sense::click());
        if resp.clicked() {
            picked = Some(*tab);
        }
        let sel = k::spring_bool(ui.ctx(), ui.id().with(("hpill-sel", i)), i == idx, 0.18, 1.0, false);
        let col = k::mix(if resp.hovered() { k::text() } else { k::text2() }, k::pill_text(), sel);
        let icon = match tab {
            HomeViewTab::Explorer => Icon::Home,
            HomeViewTab::Folders => Icon::Folder,
            HomeViewTab::AllVideos => Icon::Play,
            HomeViewTab::Favorites => if i == idx { Icon::Star } else { Icon::StarOutline },
            HomeViewTab::Recent => Icon::Clock,
            HomeViewTab::Settings => Icon::Tune,
        };
        let icon_s = 13.0 + 1.5 * sel;
        k::paint_icon(&p, icon, Rect::from_center_size(pos2(cell.center().x, cell.top() + 15.0), vec2(icon_s, icon_s)), col);
        let font = if i == idx { FontId::new(10.5, k::semibold()) } else { FontId::proportional(10.5) };
        p.text(pos2(cell.center().x, cell.bottom() - 11.0), Align2::CENTER_CENTER, *label, font, col);
    }
    picked
}

fn rail_nav_row(ui: &mut Ui, icon: Icon, label: &str, count_badge: &str, active: bool) -> egui::Response {
    let w = ui.available_width();
    let (rect, resp) = ui.allocate_exact_size(vec2(w, 32.0), Sense::click());
    let hover = k::spring_bool(ui.ctx(), resp.id.with("hover"), resp.hovered(), 0.14, 1.0, false);
    let sel = k::spring_bool(ui.ctx(), resp.id.with("sel"), active, 0.2, 1.0, false);
    let p = ui.painter();
    let hover_bg = k::card_hi().gamma_multiply(hover * 0.75);
    let active_bg = if k::is_dark() { k::card_max() } else { k::card_max() };
    let bg = k::mix(hover_bg, active_bg, sel);
    if bg.a() > 2 {
        p.rect_filled(rect, 9.0, bg);
    }
    if sel > 0.1 && !k::is_dark() {
        p.rect_stroke(rect, 9.0, Stroke::new(0.8_f32, k::border_subtle().gamma_multiply(sel)), StrokeKind::Inside);
    }
    let ic_col = k::mix(k::text2(), k::text(), sel);
    k::paint_icon(p, icon, Rect::from_center_size(pos2(rect.left() + 16.0, rect.center().y), vec2(14.0, 14.0)), ic_col);
    let tx_col = k::mix(k::text2(), k::text(), sel);
    let font = if active { FontId::new(13.0, k::semibold()) } else { FontId::proportional(13.0) };
    p.text(pos2(rect.left() + 34.0, rect.center().y), Align2::LEFT_CENTER, k::ellipsize(label, 18), font, tx_col);
    if !count_badge.is_empty() {
        let col = if active { k::text() } else { k::text3() };
        let cg = p.layout_no_wrap(count_badge.to_string(), FontId::monospace(10.5), col);
        p.galley(pos2(rect.right() - cg.size().x - 10.0, rect.center().y - cg.size().y / 2.0), cg, col);
    }
    resp
}

fn drive_card(ui: &mut Ui, width: f32, tag: &str, title: &str, meta: &str, share: f32, _is_new: bool) -> egui::Response {
    let (slot, resp) = ui.allocate_exact_size(vec2(width, 102.0), Sense::click());
    let hover = k::spring_bool(ui.ctx(), resp.id.with("hover"), resp.hovered(), 0.14, 1.0, false);
    let press = if resp.is_pointer_button_down_on() { 0.975 } else { 1.0 };
    let rect = Rect::from_center_size(slot.center(), slot.size() * press);
    let p = ui.painter();
    p.rect_filled(rect, 16.0, k::mix(k::card(), k::card_hi(), hover));
    p.rect_stroke(rect, 16.0, Stroke::new(0.8_f32, k::mix(k::border_subtle(), k::border(), hover)), StrokeKind::Inside);

    let badge = Rect::from_min_size(rect.min + vec2(14.0, 14.0), vec2(40.0, 36.0));
    p.rect_filled(badge, 9.0, k::card_max());
    p.text(badge.center(), Align2::CENTER_CENTER, tag, FontId::new(13.0, k::semibold()), k::text());

    let tx = badge.right() + 12.0;
    let max_chars = ((width - 96.0) / 7.8).max(10.0) as usize;
    p.text(pos2(tx, rect.top() + 23.0), Align2::LEFT_CENTER, k::ellipsize(title, max_chars), FontId::new(14.0, k::semibold()), k::text());
    p.text(pos2(tx, rect.top() + 43.0), Align2::LEFT_CENTER, meta, FontId::proportional(11.5), k::text2());

    let share_pct = (share * 100.0).round() as u32;
    let bar_w = (rect.width() - 62.0).max(40.0);
    let bar_track = Rect::from_min_size(pos2(rect.left() + 14.0, rect.bottom() - 18.0), vec2(bar_w, 3.5));
    p.rect_filled(bar_track, 1.75, k::track_neutral());
    let bar_fill = Rect::from_min_size(bar_track.min, vec2(bar_track.width() * share, 3.5));
    p.rect_filled(bar_fill, 1.75, k::pill_fill());
    p.text(pos2(rect.right() - 14.0, rect.bottom() - 16.0), Align2::RIGHT_CENTER, format!("{share_pct}%"), FontId::monospace(10.5), k::text3());
    resp
}

fn attach_video_context_menu(
    resp: &egui::Response,
    key: &str,
    is_fav: bool,
    action_to_run: &mut Option<(String, VideoAction)>,
) {
    resp.context_menu(|ui| {
        if ui.button("Play").clicked() {
            *action_to_run = Some((key.to_string(), VideoAction::Play));
            ui.close_menu();
        }
        if ui.button("Play from Beginning").clicked() {
            *action_to_run = Some((key.to_string(), VideoAction::PlayStart));
            ui.close_menu();
        }
        if ui.button(if is_fav { "Remove from Favorites" } else { "Add to Favorites" }).clicked() {
            *action_to_run = Some((key.to_string(), VideoAction::ToggleFav));
            ui.close_menu();
        }
        if ui.button("Show in Explorer").clicked() {
            *action_to_run = Some((key.to_string(), VideoAction::Reveal));
            ui.close_menu();
        }
        if ui.button("Copy File Path").clicked() {
            *action_to_run = Some((key.to_string(), VideoAction::CopyPath));
            ui.close_menu();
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

fn video_details_header(ui: &mut Ui, width: f32) {
    let (rect, _) = ui.allocate_exact_size(vec2(width, 24.0), Sense::hover());
    let p = ui.painter();
    let show_mod = width >= 760.0;
    let show_type = width >= 660.0;
    let mod_x = rect.right() - 54.0;
    let size_x = if show_mod { mod_x - 76.0 } else { rect.right() - 54.0 };
    let dur_x = size_x - 72.0;
    let res_x = dur_x - 84.0;
    let type_x = res_x - 62.0;
    p.text(pos2(rect.left() + 86.0, rect.center().y), Align2::LEFT_CENTER, "NAME & FOLDER", FontId::monospace(10.0), k::text3());
    if show_type {
        p.text(pos2(type_x, rect.center().y), Align2::RIGHT_CENTER, "TYPE", FontId::monospace(10.0), k::text3());
    }
    p.text(pos2(res_x, rect.center().y), Align2::RIGHT_CENTER, "RES", FontId::monospace(10.0), k::text3());
    p.text(pos2(dur_x, rect.center().y), Align2::RIGHT_CENTER, "TIME", FontId::monospace(10.0), k::text3());
    p.text(pos2(size_x, rect.center().y), Align2::RIGHT_CENTER, "SIZE", FontId::monospace(10.0), k::text3());
    if show_mod {
        p.text(pos2(mod_x, rect.center().y), Align2::RIGHT_CENTER, "MODIFIED", FontId::monospace(10.0), k::text3());
    }
    p.line_segment([pos2(rect.left(), rect.bottom()), pos2(rect.right(), rect.bottom())], Stroke::new(0.8_f32, k::border_subtle()));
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
    let (slot, resp) = ui.allocate_exact_size(vec2(width, 56.0), Sense::click());
    let hover = k::spring_bool(ui.ctx(), resp.id.with("hover"), resp.hovered(), 0.14, 1.0, false);
    let sel = k::spring_bool(ui.ctx(), resp.id.with("sel"), selected, 0.22, 1.0, false);
    let press = if resp.is_pointer_button_down_on() { 0.992 } else { 1.0 };
    let rect = Rect::from_center_size(slot.center(), slot.size() * press);
    let p = ui.painter();
    let bg = k::mix(k::mix(k::card(), k::card_hi(), hover), k::card_max(), sel);
    p.rect_filled(rect, 12.0, bg);
    p.rect_stroke(rect, 12.0, Stroke::new(0.8_f32, k::mix(k::border_subtle(), k::border(), hover.max(sel))), StrokeKind::Inside);

    let th = Rect::from_min_size(rect.min + vec2(8.0, 7.0), vec2(70.0, 42.0));
    match thumb {
        Some(t) => {
            p.image(t.id(), th, Rect::from_min_max(pos2(0.0, 0.0), pos2(1.0, 1.0)), Color32::WHITE);
        }
        None => {
            p.rect_filled(th, 8.0, k::track_neutral());
            k::paint_icon(p, Icon::Play, Rect::from_center_size(th.center(), vec2(14.0, 14.0)), k::text3());
        }
    }
    if progress > 0.0 {
        let bar = Rect::from_min_size(pos2(th.left(), th.bottom() - 2.5), vec2(th.width() * progress.min(1.0), 2.5));
        p.rect_filled(bar, 1.0, k::pill_fill());
    }

    let show_mod = width >= 760.0;
    let show_type = width >= 660.0;
    let mod_x = rect.right() - 54.0;
    let size_x = if show_mod { mod_x - 76.0 } else { rect.right() - 54.0 };
    let dur_x = size_x - 72.0;
    let res_x = dur_x - 84.0;
    let type_x = res_x - 62.0;
    let left_limit = if show_type { type_x - 42.0 } else { res_x - 70.0 };

    let tx = th.right() + 12.0;
    let avail = (left_limit - tx).max(70.0);
    let max_chars = (avail / 7.4).max(8.0) as usize;
    p.text(pos2(tx, rect.top() + 19.0), Align2::LEFT_CENTER, k::ellipsize(title, max_chars), FontId::new(13.5, k::semibold()), k::text());
    let sub = if cc { format!("{folder_name}  ·  CC") } else { folder_name.to_string() };
    p.text(pos2(tx, rect.top() + 38.0), Align2::LEFT_CENTER, k::ellipsize(&sub, max_chars), FontId::proportional(11.5), k::text2());

    if show_type {
        p.text(pos2(type_x, rect.center().y), Align2::RIGHT_CENTER, ext_tag, FontId::monospace(11.0), k::text2());
    }
    p.text(pos2(res_x, rect.center().y), Align2::RIGHT_CENTER, res_str, FontId::monospace(11.0), k::text());
    p.text(pos2(dur_x, rect.center().y), Align2::RIGHT_CENTER, dur_str, FontId::monospace(11.0), k::text2());
    p.text(pos2(size_x, rect.center().y), Align2::RIGHT_CENTER, size_str, FontId::monospace(11.0), k::text2());
    if show_mod {
        p.text(pos2(mod_x, rect.center().y), Align2::RIGHT_CENTER, mod_str, FontId::monospace(11.0), k::text3());
    }

    let fav_rect = Rect::from_center_size(pos2(rect.right() - 24.0, rect.center().y), vec2(26.0, 26.0));
    let fav_resp = ui.interact(fav_rect, resp.id.with("dfav"), Sense::click());
    let fav_col = if is_fav { k::text() } else if fav_resp.hovered() || hover > 0.2 { k::text2() } else { k::text3().gamma_multiply(0.55) };
    k::paint_icon(ui.painter(), if is_fav { Icon::Star } else { Icon::StarOutline }, Rect::from_center_size(fav_rect.center(), vec2(13.0, 13.0)), fav_col);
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
    let hover = k::spring_bool(ui.ctx(), resp.id.with("hover"), resp.hovered(), 0.14, 1.0, false);
    let press = if resp.is_pointer_button_down_on() { 0.975 } else { 1.0 };
    let rect = Rect::from_center_size(slot.center(), slot.size() * press);
    let p = ui.painter();
    let bg = if selected { k::card_max() } else { k::mix(k::card(), k::card_hi(), hover) };
    p.rect_filled(rect, 18.0, bg);
    p.rect_stroke(
        rect,
        18.0,
        Stroke::new(if selected { 1.4_f32 } else { 1.0_f32 }, if selected { k::border() } else { k::mix(k::border_subtle(), k::border(), hover) }),
        StrokeKind::Inside,
    );

    let th = Rect::from_min_size(rect.min + vec2(8.0, 8.0), vec2(rect.width() - 16.0, thumb_h - 10.0));
    match thumb {
        Some(t) => {
            p.image(t.id(), th, Rect::from_min_max(pos2(0.0, 0.0), pos2(1.0, 1.0)), Color32::WHITE);
        }
        None => {
            p.rect_filled(th, 12.0, k::track_neutral());
            k::paint_icon(p, Icon::Play, Rect::from_center_size(th.center(), vec2(26.0, 26.0)), k::text3());
        }
    }
    if progress > 0.0 {
        let bar = Rect::from_min_size(pos2(th.left(), th.bottom() - 3.5), vec2(th.width() * progress.min(1.0), 3.5));
        p.rect_filled(bar, 1.5, Color32::WHITE);
    }
    if let Some(c) = chip {
        let cg = p.layout_no_wrap(c.to_string(), FontId::new(10.5, k::semibold()), Color32::WHITE);
        let r = Rect::from_min_size(pos2(th.right() - cg.size().x - 16.0, th.top() + 8.0), cg.size() + vec2(10.0, 5.0));
        p.rect_filled(r, 6.0, Color32::from_black_alpha(195));
        p.galley(r.center() - cg.size() / 2.0, cg, Color32::WHITE);
    }

    let fav_rect = Rect::from_center_size(pos2(th.left() + 18.0, th.top() + 18.0), vec2(24.0, 24.0));
    let fav_resp = ui.interact(fav_rect, resp.id.with("ffav"), Sense::click());
    ui.painter().circle_filled(fav_rect.center(), 12.0, Color32::from_black_alpha(165));
    k::paint_icon(ui.painter(), if is_fav { Icon::Star } else { Icon::StarOutline }, Rect::from_center_size(fav_rect.center(), vec2(12.0, 12.0)), Color32::WHITE);

    let max_chars = ((width - 30.0) / 7.8).max(10.0) as usize;
    ui.painter().text(pos2(rect.left() + 13.0, th.bottom() + 19.0), Align2::LEFT_CENTER, k::ellipsize(title, max_chars), FontId::new(14.0, k::semibold()), k::text());
    ui.painter().text(pos2(rect.left() + 13.0, th.bottom() + 39.0), Align2::LEFT_CENTER, meta, FontId::proportional(11.5), k::text2());
    if cc {
        k::paint_icon(ui.painter(), Icon::Subs, Rect::from_center_size(pos2(rect.right() - 20.0, th.bottom() + 39.0), vec2(15.0, 15.0)), k::text2());
    }
    (resp, fav_resp.clicked())
}
