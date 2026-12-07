//! Simple Apple-level White & Black monochrome UI for GX Jam on Desktop (`gx-player`).

use crate::app::{PlayerApp, Sheet};
use crate::jam::{
    format_safety_number, DesktopJamController, FileMatchResult, FriendSaveStatus, JamCmd, JamControlMode,
    JamPhaseView, MAX_PARTICIPANTS,
};
use crate::settings::HomeViewTab;
use crate::ui_kit::{self as k, Icon};
use eframe::egui::{self, pos2, vec2, Align, Align2, Color32, FontId, Layout, Rect, RichText, Sense, Stroke, StrokeKind, Ui};
use qrcode::{EcLevel, QrCode};
use std::path::PathBuf;
use std::time::Instant;

const QUICK_REACTIONS: [&str; 6] = ["♥", "★", "👏", "😂", "😮", "🔥"];

pub(crate) fn paint_qr_card(ui: &mut Ui, content: &str, size_px: f32) {
    let Ok(code) = QrCode::with_error_correction_level(content.as_bytes(), EcLevel::M) else { return };
    let w = code.width();
    let pad = 10.0;
    let total = size_px + pad * 2.0;
    let (rect, _) = ui.allocate_exact_size(vec2(total, total), Sense::hover());
    let p = ui.painter();
    p.rect_filled(rect, 14.0, Color32::WHITE);
    let cell = size_px / (w as f32);
    let origin = rect.min + vec2(pad, pad);
    for y in 0..w {
        for x in 0..w {
            if code[(x, y)] == qrcode::Color::Dark {
                let r = Rect::from_min_size(
                    pos2(origin.x + x as f32 * cell, origin.y + y as f32 * cell),
                    vec2(cell + 0.3, cell + 0.3),
                );
                p.rect_filled(r, 0.0, Color32::BLACK);
            }
        }
    }
}

impl PlayerApp {
    fn sync_jam_display_name(&mut self) {
        if self.s.jam_display_name != self.jam.display_name_input {
            self.s.jam_display_name = self.jam.display_name_input.clone();
            self.s.save();
        }
    }

    pub(crate) fn start_jam_host_for_path(&mut self, video_path: Option<PathBuf>) {
        let dur = (self.duration() * 1000.0) as i64;
        self.jam.send(JamCmd::StartHost {
            display_name: self.jam.display_name_input.clone(),
            video_path,
            duration_ms: dur,
            relay_only: self.s.jam_relay_only,
            host_stream_enabled: self.s.jam_host_stream,
        });
        if self.s.jam_default_host_only {
            self.jam.send(JamCmd::SetControlMode(JamControlMode::HOST_ONLY));
        }
    }

    #[allow(dead_code)]
    pub(crate) fn home_jam_card(&mut self, ui: &mut Ui) {
        if !DesktopJamController::is_configured() {
            return;
        }
        k::bento_frame().show(ui, |ui| {
            ui.horizontal(|ui| {
                let (tile_r, _) = ui.allocate_exact_size(vec2(38.0, 38.0), Sense::hover());
                k::paint_icon_tile(ui.painter(), tile_r, 10.0, Icon::Groups, k::text());
                ui.add_space(4.0);
                ui.vertical(|ui| {
                    ui.label(RichText::new("GX JAM  ·  E2EE WATCH TOGETHER").size(10.0).monospace().color(k::text3()));
                    ui.add_space(2.0);
                    ui.label(RichText::new("Watch local videos in sync").size(15.0).family(k::semibold()).color(k::text()));
                });
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    ui.spacing_mut().item_spacing.x = 6.0;
                    if k::pill_button(ui, Some(Icon::Groups), "Friends", false).clicked() {
                        self.jam.active_tab = 2;
                        self.jam.send(JamCmd::CheckPendingInvites);
                        self.show_home_jam_sheet = true;
                    }
                    if k::pill_button(ui, Some(Icon::Link), "Join", false).clicked() {
                        self.jam.active_tab = 0;
                        self.show_home_jam_sheet = true;
                    }
                    if k::pill_button(ui, Some(Icon::Play), "Start Jam", true).clicked() {
                        self.jam.active_tab = 0;
                        if let Some(cur) = &self.current {
                            let path = if cur.demo { None } else { Some(PathBuf::from(&cur.source)) };
                            self.start_jam_host_for_path(path);
                        } else if let Some(p) = rfd::FileDialog::new()
                            .add_filter("Video", &["mp4", "mkv", "mov", "webm", "avi"])
                            .pick_file()
                        {
                            self.open_path(&p);
                            self.start_jam_host_for_path(Some(p));
                        }
                        self.show_home_jam_sheet = true;
                    }
                });
            });
        });

        self.home_pending_invite_banner(ui);
    }

    pub(crate) fn home_pending_invite_banner(&mut self, ui: &mut Ui) {
        if !DesktopJamController::is_configured() {
            return;
        }
        if let Some(inv) = self.jam.pending_invite.clone() {
            let rem = 60_i64.saturating_sub(inv.received_at.elapsed().as_secs() as i64);
            k::bento_frame().show(ui, |ui| {
                ui.horizontal(|ui| {
                    ui.vertical(|ui| {
                        ui.label(RichText::new(format!("NOISE KK INVITE  ·  {rem}s")).size(10.0).monospace().color(k::text3()));
                        ui.label(
                            RichText::new(format!("{} invited you to watch {}", inv.friend_name, inv.video_title))
                                .size(13.5)
                                .family(k::semibold())
                                .color(k::text()),
                        );
                    });
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        if k::pill_button(ui, None, "Decline", false).clicked() {
                            self.jam.pending_invite = None;
                        }
                        if k::pill_button(ui, Some(Icon::Play), "Accept", true).clicked() {
                            self.jam.pending_invite = None;
                            self.jam.send(JamCmd::AcceptFriendInvite {
                                invite: inv,
                                display_name: self.jam.display_name_input.clone(),
                            });
                            self.show_home_jam_sheet = true;
                        }
                    });
                });
            });
        }
    }

    pub(crate) fn home_jam_modal_ui(&mut self, ctx: &egui::Context) {
        let mut open = self.show_home_jam_sheet;
        let action = self.jam_popup_modal_inner(
            ctx,
            "GX Jam",
            egui::Id::new("gx-jam-modal-was-open"),
            egui::Id::new("home-jam-tabs"),
            &mut open,
            Some("Full Page"),
            false,
        );
        self.show_home_jam_sheet = open;
        if action {
            self.show_home_jam_sheet = false;
            self.show_actions_menu = false;
            self.show_sort_menu = false;
            self.s.home_view = HomeViewTab::WatchTogether;
            self.s.save();
        }
    }

    pub(crate) fn player_jam_modal_ui(&mut self, ctx: &egui::Context) {
        let mut open = self.show_player_jam_popup;
        let action = self.jam_popup_modal_inner(
            ctx,
            "GX Jam Player",
            egui::Id::new("gx-player-jam-modal-was-open"),
            egui::Id::new("player-jam-tabs"),
            &mut open,
            Some("Inspector"),
            true,
        );
        self.show_player_jam_popup = open;
        if action {
            self.show_player_jam_popup = false;
            self.sheet = Some(Sheet::Jam);
        }
    }

    fn jam_popup_modal_inner(
        &mut self,
        ctx: &egui::Context,
        window_id: &str,
        state_id: egui::Id,
        tabs_id: egui::Id,
        open: &mut bool,
        secondary_btn: Option<&str>,
        player_mode: bool,
    ) -> bool {
        if !*open {
            ctx.data_mut(|d| d.insert_temp(state_id, false));
            return false;
        }
        if ctx.input(|i| i.key_pressed(egui::Key::Escape)) {
            *open = false;
            ctx.data_mut(|d| d.insert_temp(state_id, false));
            return false;
        }
        let was_open = ctx.data(|d| d.get_temp::<bool>(state_id)).unwrap_or(false);
        let scr = ctx.screen_rect();
        let modal_w = (scr.width() - 28.0).clamp(300.0, 456.0);
        let modal_h = (scr.height() - 128.0).clamp(260.0, 560.0);
        let mut secondary_clicked = false;
        let fill_col = if player_mode { k::sheet() } else { k::sheet() };
        let offset_y = if player_mode { 0.0 } else { 14.0 };
        let win_resp = egui::Window::new(window_id)
            .title_bar(false)
            .collapsible(false)
            .resizable(false)
            .order(egui::Order::Foreground)
            .anchor(Align2::CENTER_CENTER, vec2(0.0, offset_y))
            .fixed_size(vec2(modal_w, modal_h))
            .frame(
                egui::Frame::new()
                    .fill(fill_col)
                    .stroke(Stroke::new(0.9_f32, k::border()))
                    .corner_radius(18.0)
                    .inner_margin(egui::Margin::same(18))
                    .shadow(k::soft_shadow()),
            )
            .show(ctx, |ui| {
                ui.horizontal(|ui| {
                    let (tile_r, _) = ui.allocate_exact_size(vec2(34.0, 34.0), Sense::hover());
                    k::paint_icon_tile(ui.painter(), tile_r, 9.0, Icon::Groups, k::text());
                    ui.add_space(4.0);
                    ui.vertical(|ui| {
                        ui.label(RichText::new("Watch Together").size(15.5).family(k::semibold()).color(k::text()));
                        ui.label(RichText::new("GX JAM  ·  END-TO-END ENCRYPTED").size(10.0).monospace().color(k::text3()));
                    });
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        if k::icon_button(ui, Icon::Close, 28.0, false, "Close Watch Together").clicked() {
                            *open = false;
                        }
                        if let Some(sec_lbl) = secondary_btn {
                            if k::chip(ui, sec_lbl, false).clicked() {
                                secondary_clicked = true;
                            }
                        }
                    });
                });
                ui.add_space(10.0);
                let chat_lbl = if self.jam.unread_chat > 0 {
                    format!("Chat ({})", self.jam.unread_chat)
                } else {
                    "Chat".to_string()
                };
                if let Some(next_tab) = k::segmented_tabs_with_icons(
                    ui,
                    tabs_id,
                    self.jam.active_tab,
                    &[
                        (0_usize, Icon::Link, "Session"),
                        (1_usize, Icon::Sparkles, chat_lbl.as_str()),
                        (2_usize, Icon::Groups, "Friends"),
                    ],
                    34.0,
                ) {
                    self.jam.active_tab = next_tab;
                    if next_tab == 1 {
                        self.jam.unread_chat = 0;
                    } else if next_tab == 2 {
                        self.jam.send(JamCmd::CheckPendingInvites);
                    }
                }
                ui.add_space(10.0);
                egui::ScrollArea::vertical().show(ui, |ui| {
                    self.jam_panel_contents(ui);
                });
            });

        let clicked_outside = was_open
            && win_resp.as_ref().is_some_and(|ir| {
                ctx.input(|i| {
                    i.pointer.any_click()
                        && i.pointer
                            .interact_pos()
                            .is_none_or(|p| !ir.response.rect.contains(p))
                })
            });
        if clicked_outside {
            *open = false;
            ctx.data_mut(|d| d.insert_temp(state_id, false));
        } else {
            ctx.data_mut(|d| d.insert_temp(state_id, *open));
        }
        secondary_clicked
    }

    pub(crate) fn jam_inspector_ui(&mut self, ui: &mut Ui) {
        let chat_lbl = if self.jam.unread_chat > 0 {
            format!("Chat ({})", self.jam.unread_chat)
        } else {
            "Chat".to_string()
        };
        if let Some(next_tab) = k::segmented_tabs_with_icons(
            ui,
            egui::Id::new("insp-jam-tabs"),
            self.jam.active_tab,
            &[
                (0_usize, Icon::Link, "Session"),
                (1_usize, Icon::Sparkles, chat_lbl.as_str()),
                (2_usize, Icon::Groups, "Friends"),
            ],
            32.0,
        ) {
            self.jam.active_tab = next_tab;
            if next_tab == 1 {
                self.jam.unread_chat = 0;
            } else if next_tab == 2 {
                self.jam.send(JamCmd::CheckPendingInvites);
            }
        }
        ui.add_space(10.0);
        self.jam_panel_contents(ui);
    }

    fn jam_panel_contents(&mut self, ui: &mut Ui) {
        match self.jam.active_tab {
            1 => self.jam_chat_tab_ui(ui),
            2 => self.jam_friends_tab_ui(ui),
            _ => self.jam_session_tab_ui(ui),
        }
    }

    fn jam_session_tab_ui(&mut self, ui: &mut Ui) {
        let snap = self.jam.snap.clone();
        match &snap.phase {
            JamPhaseView::Idle => {
                let w = ui.available_width();
                ui.label(RichText::new("DISPLAY NAME (ENCRYPTED)").size(10.0).monospace().color(k::text3()));
                ui.add_space(4.0);
                if k::text_input_box(ui, &mut self.jam.display_name_input, "Your name", w).changed() {
                    self.sync_jam_display_name();
                }
                ui.add_space(10.0);
                ui.label(RichText::new("JOIN BY 12-CHARACTER CODE").size(10.0).monospace().color(k::text3()));
                ui.add_space(4.0);
                k::text_input_box(ui, &mut self.jam.join_code_input, "4821-K7P2-QM9X", w);
                ui.add_space(8.0);
                k::bento_frame().inner_margin(egui::Margin::same(10)).show(ui, |ui| {
                    if k::switch(ui, &mut self.s.jam_relay_only, "Hide my IP (relay only)").changed() {
                        self.s.save();
                    }
                    if k::switch(ui, &mut self.s.jam_host_stream, "Stream video directly to guests").changed() {
                        self.s.save();
                    }
                });
                ui.add_space(10.0);
                ui.horizontal_wrapped(|ui| {
                    if k::pill_button(ui, Some(Icon::Play), "Join Jam", true).clicked() {
                        self.jam.send(JamCmd::JoinCode {
                            raw_code: self.jam.join_code_input.clone(),
                            display_name: self.jam.display_name_input.clone(),
                            relay_only: self.s.jam_relay_only,
                        });
                    }
                    if k::pill_button(ui, None, "Host Video", false).clicked() {
                        if let Some(cur) = &self.current {
                            let path = if cur.demo { None } else { Some(PathBuf::from(&cur.source)) };
                            self.start_jam_host_for_path(path);
                        } else if let Some(p) = rfd::FileDialog::new()
                            .add_filter("Video", &["mp4", "mkv", "mov", "webm", "avi"])
                            .pick_file()
                        {
                            self.open_path(&p);
                            self.start_jam_host_for_path(Some(p));
                        }
                    }
                });
            }
            JamPhaseView::Creating | JamPhaseView::Connecting => {
                k::bento_frame().show(ui, |ui| {
                    let msg = if snap.safety_words.is_empty() {
                        "Setting up end-to-end encrypted session…"
                    } else {
                        "Authenticated! Connecting fast E2EE stream from host…"
                    };
                    ui.label(RichText::new(msg).size(13.5).color(k::text()));
                    if !snap.safety_words.is_empty() {
                        ui.add_space(4.0);
                        ui.label(
                            RichText::new(format!("Safety words: {}", snap.safety_words.join(" · ")))
                                .size(11.0)
                                .monospace()
                                .color(k::text2()),
                        );
                    }
                    ui.add_space(8.0);
                    ui.horizontal(|ui| {
                        if k::pill_button(ui, None, "Cancel", false).clicked() {
                            self.jam.send(JamCmd::Leave);
                        }
                        if !snap.is_host && !snap.safety_words.is_empty() && k::chip(ui, "Use Local File", false).clicked() {
                            if let Some(p) = rfd::FileDialog::new()
                                .add_filter("Video", &["mp4", "mkv", "mov", "webm", "avi"])
                                .pick_file()
                            {
                                self.open_path(&p);
                                let dur = (self.duration() * 1000.0) as i64;
                                self.jam.send(JamCmd::SelectGuestVideo { path: p, duration_ms: dur });
                            }
                        }
                    });
                });
            }
            JamPhaseView::HostingLobby | JamPhaseView::InSession => {
                k::bento_frame().show(ui, |ui| {
                    ui.label(RichText::new("VERIFIED E2EE CODE").size(10.0).monospace().color(k::text3()));
                    ui.label(RichText::new(&snap.formatted_code).size(20.0).monospace().color(k::text()));
                    if let Some(exp) = snap.expires_at {
                        let secs = exp.saturating_duration_since(Instant::now()).as_secs();
                        ui.label(
                            RichText::new(format!("EXPIRES IN {:02}:{:02}", secs / 60, secs % 60))
                                .size(10.5)
                                .monospace()
                                .color(k::text3()),
                        );
                    }
                    if !snap.deep_link.is_empty() {
                        ui.add_space(8.0);
                        ui.horizontal(|ui| {
                            paint_qr_card(ui, &snap.deep_link, 128.0);
                        });
                        ui.add_space(6.0);
                        if k::pill_button(ui, None, "Copy Invite Link", false).clicked() {
                            ui.ctx().copy_text(snap.deep_link.clone());
                            self.toast("Copied GX Jam invite link".into());
                        }
                    }
                    if !snap.safety_words.is_empty() {
                        ui.add_space(6.0);
                        ui.label(
                            RichText::new(format!("Safety words: {}", snap.safety_words.join(" · ")))
                                .size(11.5)
                                .monospace()
                                .color(k::text()),
                        );
                    }
                    ui.label(
                        RichText::new(format!("{}  ·  Drift {} ms  ·  RTT {} ms", snap.connection_label, snap.drift_ms, snap.rtt_ms))
                            .size(11.0)
                            .monospace()
                            .color(k::text2()),
                    );
                });

                if snap.is_host {
                    ui.add_space(8.0);
                    k::bento_frame().show(ui, |ui| {
                        ui.label(RichText::new("PLAYBACK CONTROL").size(10.0).monospace().color(k::text3()));
                        ui.horizontal(|ui| {
                            if k::chip(ui, "Everyone", snap.control_mode == JamControlMode::EVERYONE).clicked() {
                                self.jam.send(JamCmd::SetControlMode(JamControlMode::EVERYONE));
                            }
                            if k::chip(ui, "Only Host", snap.control_mode == JamControlMode::HOST_ONLY).clicked() {
                                self.jam.send(JamCmd::SetControlMode(JamControlMode::HOST_ONLY));
                            }
                            if snap.participants.len() < MAX_PARTICIPANTS && k::chip(ui, "Invite More", false).clicked() {
                                self.jam.send(JamCmd::InviteMore);
                            }
                        });
                        ui.add_space(4.0);
                        ui.horizontal(|ui| {
                            ui.label(
                                RichText::new("Viewers with control can change video:")
                                    .size(11.5)
                                    .color(k::text2()),
                            );
                            if k::chip(
                                ui,
                                if snap.allow_viewer_video_change { "Allowed ✓" } else { "Host Only" },
                                snap.allow_viewer_video_change,
                            )
                            .clicked()
                            {
                                self.jam.send(JamCmd::SetAllowViewerVideoChange(!snap.allow_viewer_video_change));
                            }
                        });
                    });
                }

                ui.add_space(8.0);
                k::bento_frame().show(ui, |ui| {
                    ui.label(
                        RichText::new(format!("PARTICIPANTS ({}/{})", snap.participants.len(), MAX_PARTICIPANTS))
                            .size(10.0)
                            .monospace()
                            .color(k::text3()),
                    );
                    for p in &snap.participants {
                        ui.horizontal(|ui| {
                            let tag = if p.is_host { format!("{} (Host)", p.display_name) } else { p.display_name.clone() };
                            ui.label(RichText::new(tag).size(13.0).color(k::text()));
                            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                if snap.is_host && !p.is_host && snap.control_mode == JamControlMode::HOST_ONLY {
                                    let label = if p.can_control { "Control ✓" } else { "Allow Control" };
                                    if k::chip(ui, label, p.can_control).clicked() {
                                        self.jam.send(JamCmd::SetPeerControl {
                                            peer_id: p.id.clone(),
                                            allowed: !p.can_control,
                                        });
                                    }
                                }
                                if p.is_host != snap.is_host && !p.ed_pub_hex.is_empty() {
                                    let label = match p.friend_save {
                                        FriendSaveStatus::None => "Save Friend",
                                        FriendSaveStatus::LocalRequested => "Pending…",
                                        FriendSaveStatus::PeerRequested => "Accept Friend",
                                        FriendSaveStatus::MutualSaved => "Friend ✓",
                                    };
                                    if k::chip(ui, label, p.friend_save == FriendSaveStatus::PeerRequested).clicked()
                                        && matches!(p.friend_save, FriendSaveStatus::None | FriendSaveStatus::PeerRequested)
                                    {
                                        self.jam.send(JamCmd::SaveFriend(p.id.clone()));
                                    }
                                }
                                let st = if p.is_buffering {
                                    "Buffering"
                                } else if !p.is_host && p.can_control && snap.control_mode == JamControlMode::HOST_ONLY {
                                    "Controller"
                                } else if p.file_matched {
                                    "Synced"
                                } else if p.is_host {
                                    "Host"
                                } else {
                                    "Streaming"
                                };
                                ui.label(RichText::new(st).size(10.5).monospace().color(k::text3()));
                            });
                        });
                    }
                });

                ui.add_space(8.0);
                ui.horizontal_wrapped(|ui| {
                    if matches!(snap.phase, JamPhaseView::HostingLobby)
                        && k::pill_button(ui, Some(Icon::Play), "Open Player", true).clicked()
                    {
                        self.jam.send(JamCmd::EnterPlayer);
                        self.show_home_jam_sheet = false;
                        self.show_player_jam_popup = false;
                        self.in_player = true;
                        self.sheet = Some(Sheet::Jam);
                    }
                    if snap.can_change_video && k::pill_button(ui, Some(Icon::Folder), "Change Video", false).clicked() {
                        if let Some(p) = rfd::FileDialog::new()
                            .add_filter("Video", &["mp4", "mkv", "mov", "webm", "avi"])
                            .pick_file()
                        {
                            self.open_path(&p);
                            let dur = (self.duration() * 1000.0) as i64;
                            self.jam.send(JamCmd::ChangeVideo { path: p, duration_ms: dur });
                        }
                    }
                    if !snap.is_host && k::chip(ui, "Use Local File", false).clicked() {
                        if let Some(p) = rfd::FileDialog::new()
                            .add_filter("Video", &["mp4", "mkv", "mov", "webm", "avi"])
                            .pick_file()
                        {
                            self.open_path(&p);
                            let dur = (self.duration() * 1000.0) as i64;
                            self.jam.send(JamCmd::SelectGuestVideo { path: p, duration_ms: dur });
                        }
                    }
                    if k::pill_button(ui, None, if snap.is_host { "End Jam" } else { "Leave Jam" }, false).clicked() {
                        self.jam.send(JamCmd::Leave);
                    }
                });
            }
            JamPhaseView::NeedsVideo => {
                k::bento_frame().show(ui, |ui| {
                    ui.label(RichText::new("PICK YOUR LOCAL COPY").size(10.5).monospace().color(k::text3()));
                    ui.label(RichText::new("Select the video file on this PC to verify sync.").size(13.0).color(k::text2()));
                    ui.add_space(8.0);
                    if k::pill_button(ui, Some(Icon::Folder), "Choose Video File", true).clicked() {
                        if let Some(p) = rfd::FileDialog::new()
                            .add_filter("Video", &["mp4", "mkv", "mov", "webm", "avi"])
                            .pick_file()
                        {
                            self.open_path(&p);
                            let dur = (self.duration() * 1000.0) as i64;
                            self.jam.send(JamCmd::SelectGuestVideo { path: p, duration_ms: dur });
                        }
                    }
                    self.mode_b_stream_offer_ui(ui, &snap);
                });
            }
            JamPhaseView::FileCheckReady(res, diff_ms) => {
                k::bento_frame().show(ui, |ui| {
                    let msg = match res {
                        FileMatchResult::MatchExact | FileMatchResult::Unset => "Exact file match · Ready to sync".to_string(),
                        FileMatchResult::MismatchSimilarDuration => {
                            format!("Different version, may drift (±{:.1}s)", (*diff_ms as f64) / 1000.0)
                        }
                        FileMatchResult::MismatchBlocked => "File mismatch — pick another copy or use Mode B stream.".to_string(),
                    };
                    ui.label(RichText::new(msg).size(13.5).color(k::text()));
                    ui.add_space(8.0);
                    if *res != FileMatchResult::MismatchBlocked
                        && k::pill_button(ui, Some(Icon::Play), "Start Watching Together", true).clicked()
                    {
                        self.jam.send(JamCmd::EnterPlayer);
                        self.show_home_jam_sheet = false;
                        self.show_player_jam_popup = false;
                        self.in_player = true;
                        self.sheet = Some(Sheet::Jam);
                    }
                    if k::pill_button(ui, None, "Pick Another File", false).clicked() {
                        if let Some(p) = rfd::FileDialog::new()
                            .add_filter("Video", &["mp4", "mkv", "mov", "webm", "avi"])
                            .pick_file()
                        {
                            self.open_path(&p);
                            let dur = (self.duration() * 1000.0) as i64;
                            self.jam.send(JamCmd::SelectGuestVideo { path: p, duration_ms: dur });
                        }
                    }
                    if *res == FileMatchResult::MismatchBlocked {
                        self.mode_b_stream_offer_ui(ui, &snap);
                    }
                });
            }
            JamPhaseView::Error(msg) => {
                k::bento_frame().show(ui, |ui| {
                    ui.label(RichText::new(msg).size(13.0).color(k::text()));
                    ui.add_space(8.0);
                    if k::pill_button(ui, None, "Close", false).clicked() {
                        self.jam.send(JamCmd::Leave);
                    }
                });
            }
        }
    }

    fn mode_b_stream_offer_ui(&mut self, ui: &mut Ui, snap: &crate::jam::JamUiSnapshot) {
        let Some(meta) = &snap.remote_stream_meta else {
            return;
        };
        ui.add_space(6.0);
        if meta.stream_limit_reached {
            ui.label(
                RichText::new("Host stream limit reached (4 guests max). Pick your own copy to join.")
                    .size(12.0)
                    .color(k::text2()),
            );
            return;
        }
        let streaming = snap.stream_progress_bytes > 0;
        let btn_label = if streaming {
            format!(
                "Streaming from Host · {:.1} / {:.1} MB buffered",
                snap.stream_progress_bytes as f64 / (1024.0 * 1024.0),
                meta.file_size_bytes as f64 / (1024.0 * 1024.0)
            )
        } else {
            format!(
                "Watch Host Stream ({:.1} MB)",
                meta.file_size_bytes as f64 / (1024.0 * 1024.0)
            )
        };
        if k::pill_button(ui, Some(Icon::Play), &btn_label, true).clicked() && !streaming {
            self.jam.send(JamCmd::StartModeBStream);
        }
    }

    fn jam_chat_tab_ui(&mut self, ui: &mut Ui) {
        ui.horizontal(|ui| {
            ui.spacing_mut().item_spacing.x = 6.0;
            for sym in QUICK_REACTIONS {
                if k::chip(ui, sym, false).clicked() {
                    self.jam.send(JamCmd::SendReaction(sym.into()));
                }
            }
        });
        ui.add_space(8.0);
        egui::ScrollArea::vertical().max_height(320.0).stick_to_bottom(true).show(ui, |ui| {
            if self.jam.chat.is_empty() {
                ui.label(RichText::new("Ephemeral E2EE chat cleared when Jam ends.").size(12.0).color(k::text3()));
            }
            for msg in &self.jam.chat {
                ui.horizontal(|ui| {
                    if msg.is_local {
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            k::chip(ui, &msg.text, true);
                        });
                    } else {
                        ui.label(RichText::new(format!("{}: {}", msg.sender_name, msg.text)).size(12.5).color(k::text()));
                    }
                });
            }
        });
        ui.add_space(8.0);
        ui.horizontal(|ui| {
            let resp = ui.add(
                egui::TextEdit::singleline(&mut self.jam.chat_draft)
                    .hint_text("Message room…")
                    .desired_width((ui.available_width() - 68.0).max(120.0)),
            );
            let enter = resp.lost_focus() && ui.input(|i| i.key_pressed(egui::Key::Enter));
            if (k::pill_button(ui, None, "Send", true).clicked() || enter) && !self.jam.chat_draft.trim().is_empty() {
                let text = std::mem::take(&mut self.jam.chat_draft);
                self.jam.send(JamCmd::SendChat(text));
            }
        });
    }

    fn jam_friends_tab_ui(&mut self, ui: &mut Ui) {
        let fid = self.jam.identity.friend_id();
        k::bento_frame().show(ui, |ui| {
            ui.horizontal(|ui| {
                ui.vertical(|ui| {
                    ui.label(RichText::new("MY FRIEND ID").size(10.0).monospace().color(k::text3()));
                    ui.label(RichText::new(&fid).size(14.0).monospace().color(k::text()));
                });
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    if k::chip(ui, "Refresh Invites", false).clicked() {
                        self.jam.send(JamCmd::CheckPendingInvites);
                    }
                    if k::chip(ui, if self.jam.show_my_qr { "Hide QR" } else { "My QR" }, self.jam.show_my_qr).clicked() {
                        self.jam.show_my_qr = !self.jam.show_my_qr;
                    }
                });
            });
            if self.jam.show_my_qr {
                ui.add_space(8.0);
                let qr = format!("gxplayer://verify#{}:{}", self.jam.identity.ed_pub_hex, self.jam.identity.x_pub_hex);
                paint_qr_card(ui, &qr, 128.0);
            }
        });
        ui.add_space(8.0);

        if let Some(sel_id) = self.jam.selected_friend_id.clone() {
            if let Some(f) = self.jam.friends.iter().find(|x| x.friend_id == sel_id).cloned() {
                if k::chip(ui, "← Back to Friends", false).clicked() {
                    self.jam.selected_friend_id = None;
                }
                ui.add_space(6.0);
                let safety = format_safety_number(&self.jam.identity.ed_pub_hex, &f.ed_pub_hex);
                k::bento_frame().show(ui, |ui| {
                    ui.label(RichText::new(&f.display_name).size(15.0).family(k::semibold()).color(k::text()));
                    ui.add_space(4.0);
                    let rename_id = ui.make_persistent_id(("friend-rename", &f.friend_id));
                    let mut draft = ui.ctx().data_mut(|d| d.get_temp::<String>(rename_id).unwrap_or_else(|| f.display_name.clone()));
                    ui.horizontal(|ui| {
                        ui.add(egui::TextEdit::singleline(&mut draft).desired_width(150.0).hint_text("Display name"));
                        ui.ctx().data_mut(|d| d.insert_temp(rename_id, draft.clone()));
                        if k::chip(ui, "Rename", false).clicked() && !draft.trim().is_empty() && draft.trim() != f.display_name {
                            self.jam.rename_friend(&f.friend_id, &draft);
                        }
                    });
                    ui.add_space(4.0);
                    ui.label(RichText::new("30-DIGIT SAFETY NUMBER").size(10.0).monospace().color(k::text3()));
                    ui.label(RichText::new(safety).size(13.0).monospace().color(k::text()));
                    ui.add_space(8.0);
                    ui.horizontal(|ui| {
                        if k::chip(ui, if f.verified { "Verified ✓" } else { "Mark Verified" }, f.verified).clicked() {
                            self.jam.toggle_verified(&f.friend_id);
                        }
                        if k::chip(ui, if f.blocked { "Unblock" } else { "Block" }, false).clicked() {
                            self.jam.toggle_blocked(&f.friend_id);
                        }
                        if k::chip(ui, "Remove", false).clicked() {
                            self.jam.remove_friend(&f.friend_id);
                            self.jam.selected_friend_id = None;
                        }
                    });
                });
                return;
            }
        }

        if self.jam.friends.is_empty() {
            ui.label(RichText::new("Save a peer inside an active Jam session to invite them via Noise KK.").size(12.5).color(k::text2()));
        } else {
            let friends = self.jam.friends.clone();
            for f in friends {
                k::bento_frame().show(ui, |ui| {
                    ui.horizontal(|ui| {
                        if ui.selectable_label(false, RichText::new(&f.display_name).size(13.5).color(k::text())).clicked() {
                            self.jam.selected_friend_id = Some(f.friend_id.clone());
                        }
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            if !f.blocked && k::pill_button(ui, Some(Icon::Play), "Jam", true).clicked() {
                                let picked = self
                                    .current
                                    .as_ref()
                                    .filter(|c| !c.demo)
                                    .map(|c| std::path::PathBuf::from(&c.source))
                                    .or_else(|| {
                                        let p = rfd::FileDialog::new()
                                            .add_filter("Video", &["mp4", "mkv", "mov", "webm", "avi"])
                                            .pick_file()?;
                                        self.open_path(&p);
                                        Some(p)
                                    });
                                if let Some(path) = picked {
                                    self.jam.active_tab = 0;
                                    self.jam.send(JamCmd::InviteFriend {
                                        friend: f.clone(),
                                        display_name: self.jam.display_name_input.clone(),
                                        video_path: Some(path),
                                        duration_ms: (self.duration() * 1000.0) as i64,
                                        host_stream_enabled: self.s.jam_host_stream,
                                    });
                                }
                            }
                        });
                    });
                });
                ui.add_space(4.0);
            }
        }
    }

    pub(crate) fn paint_player_jam_overlay(&mut self, ui: &mut Ui) {
        if !self.jam.snap.active {
            return;
        }
        let rect = self.canvas;
        let hud_pos = pos2(rect.left() + 18.0, rect.top() + if self.hud_visible { 72.0 } else { 18.0 });

        if self.s.jam_show_hud_chip {
            let chip_rect = Rect::from_min_size(hud_pos, vec2(174.0, 28.0));
            let chip_resp = ui.interact(chip_rect, egui::Id::new("player-jam-hud-chip"), Sense::click());
            let p = ui.painter();
            let fill = if chip_resp.hovered() {
                Color32::from_rgba_unmultiplied(36, 36, 40, 224)
            } else {
                Color32::from_black_alpha(200)
            };
            p.rect_filled(chip_rect, 14.0, fill);
            p.rect_stroke(chip_rect, 14.0, Stroke::new(0.8_f32, k::CINEMA_BORDER_SUBTLE), StrokeKind::Inside);
            let dot_color = if self.jam.snap.is_host || self.jam.snap.drift_ms.abs() <= 80 {
                k::CINEMA_INK
            } else {
                k::CINEMA_INK2
            };
            p.circle_filled(pos2(chip_rect.left() + 14.0, chip_rect.center().y), 4.0, dot_color);
            p.text(
                pos2(chip_rect.left() + 26.0, chip_rect.center().y),
                Align2::LEFT_CENTER,
                format!("JAM · {}  |  {}ms", self.jam.snap.participants.len(), self.jam.snap.drift_ms),
                FontId::monospace(10.5),
                k::CINEMA_INK,
            );
            if chip_resp.on_hover_text("Open Watch Together popup").clicked() {
                self.show_player_jam_popup = !self.show_player_jam_popup;
            }
        }

        let p = ui.painter();
        if let Some(wait) = &self.jam.snap.waiting_for {
            let wait_x = if self.s.jam_show_hud_chip { hud_pos.x + 182.0 } else { hud_pos.x };
            let wait_rect = Rect::from_min_size(pos2(wait_x, hud_pos.y), vec2(160.0, 28.0));
            p.rect_filled(wait_rect, 14.0, Color32::from_black_alpha(200));
            p.text(
                wait_rect.center(),
                Align2::CENTER_CENTER,
                format!("Waiting for {wait}…"),
                FontId::proportional(11.5),
                k::CINEMA_INK,
            );
        }

        // 1.5 s floating reactions in bottom-right
        if self.s.jam_show_reactions {
            for (i, r) in self.jam.reactions.iter().enumerate() {
                let t = (r.created_at.elapsed().as_secs_f32() / 1.5).clamp(0.0, 1.0);
                let alpha = if t < 0.7 { 230 } else { ((1.0 - t) / 0.3 * 230.0) as u8 };
                let rise = if self.s.reduce_motion { 0.0 } else { t * 90.0 };
                let rx = rect.right() - 120.0 - ((i % 3) as f32 * 44.0);
                let ry = rect.bottom() - 120.0 - rise;
                let pill = Rect::from_center_size(pos2(rx, ry), vec2(84.0, 28.0));
                p.rect_filled(pill, 14.0, Color32::from_rgba_unmultiplied(14, 14, 17, alpha));
                p.text(
                    pill.center(),
                    Align2::CENTER_CENTER,
                    format!("{} {}", r.symbol, r.sender_name.chars().take(8).collect::<String>()),
                    FontId::proportional(12.5),
                    Color32::from_rgba_unmultiplied(245, 245, 247, alpha),
                );
            }
        }
    }

    pub(crate) fn watch_together_settings_cards(&mut self, ui: &mut Ui) -> bool {
        let mut save = false;
        let w = ui.available_width();
        let fid = self.jam.identity.friend_id();

        ui.label(RichText::new("IDENTITY & APPEARANCE").size(11.0).monospace().color(k::text3()));
        ui.add_space(6.0);
        k::bento_frame().show(ui, |ui| {
            ui.label(RichText::new("Encrypted Display Name").size(13.0).family(k::semibold()).color(k::text()));
            ui.add_space(4.0);
            if k::text_input_box(ui, &mut self.jam.display_name_input, "Your name in Jam rooms", w - 4.0).changed() {
                self.s.jam_display_name = self.jam.display_name_input.clone();
                save = true;
            }
            ui.add_space(10.0);
            k::bento_divider(ui);
            ui.add_space(8.0);
            ui.horizontal(|ui| {
                ui.vertical(|ui| {
                    ui.label(RichText::new("MY FRIEND ID").size(10.0).monospace().color(k::text3()));
                    ui.label(RichText::new(&fid).size(13.5).monospace().color(k::text()));
                });
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    if k::chip(ui, if self.jam.show_my_qr { "Hide QR" } else { "My QR" }, self.jam.show_my_qr).clicked() {
                        self.jam.show_my_qr = !self.jam.show_my_qr;
                    }
                    if k::chip(ui, "Copy ID", false).clicked() {
                        ui.ctx().copy_text(fid.clone());
                        self.toast("Copied Friend ID".into());
                    }
                });
            });
            if self.jam.show_my_qr {
                ui.add_space(10.0);
                let qr = format!("gxplayer://verify#{}:{}", self.jam.identity.ed_pub_hex, self.jam.identity.x_pub_hex);
                paint_qr_card(ui, &qr, 128.0);
            }
        });

        ui.add_space(12.0);
        ui.label(RichText::new("NETWORK & STREAMING").size(11.0).monospace().color(k::text3()));
        ui.add_space(6.0);
        k::bento_frame().show(ui, |ui| {
            save |= k::switch(ui, &mut self.s.jam_relay_only, "Hide My IP (Relay Only)").changed();
            ui.label(
                RichText::new("Routes Watch Together traffic through relay servers so peers cannot see your IP address.")
                    .size(12.0)
                    .color(k::text2()),
            );
            ui.add_space(8.0);
            k::bento_divider(ui);
            ui.add_space(8.0);
            save |= k::switch(ui, &mut self.s.jam_host_stream, "Stream Video Directly to Guests (4K / Original)").changed();
            ui.label(
                RichText::new("Host streams encrypted video chunks directly to invited devices so guests watch immediately without downloading the file.")
                    .size(12.0)
                    .color(k::text2()),
            );
        });

        ui.add_space(12.0);
        ui.label(RichText::new("ROOM CONTROLS & PLAYER OVERLAYS").size(11.0).monospace().color(k::text3()));
        ui.add_space(6.0);
        k::bento_frame().show(ui, |ui| {
            save |= k::switch(ui, &mut self.s.jam_default_host_only, "Host-Only Playback Control by Default").changed();
            ui.label(
                RichText::new("Automatically restricts play, pause, and seek controls to the host when starting a room.")
                    .size(12.0)
                    .color(k::text2()),
            );
            ui.add_space(8.0);
            k::bento_divider(ui);
            ui.add_space(8.0);
            save |= k::switch(ui, &mut self.s.jam_show_reactions, "Show Floating Reactions in Player").changed();
            ui.add_space(4.0);
            k::bento_divider(ui);
            ui.add_space(4.0);
            save |= k::switch(ui, &mut self.s.jam_show_hud_chip, "Show Live Jam HUD Badge in Player").changed();
        });

        if !self.jam.friends.is_empty() {
            ui.add_space(12.0);
            ui.label(RichText::new("SAVED FRIENDS").size(11.0).monospace().color(k::text3()));
            ui.add_space(6.0);
            let friends = self.jam.friends.clone();
            k::bento_frame().show(ui, |ui| {
                ui.horizontal(|ui| {
                    ui.label(RichText::new(format!("{} verified friend(s) stored locally", friends.len())).size(12.5).color(k::text2()));
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        if k::chip(ui, "Refresh Invites", false).clicked() {
                            self.jam.send(JamCmd::CheckPendingInvites);
                        }
                    });
                });
            });
        }
        save
    }

    pub(crate) fn home_watch_together_workspace(&mut self, ui: &mut Ui, content_w: f32, has_rail: bool) {
        let configured = DesktopJamController::is_configured();
        ui.horizontal(|ui| {
            if k::pill_button(ui, Some(Icon::Back), "Library", false).clicked() {
                self.switch_home_view(HomeViewTab::Explorer);
            }
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                ui.spacing_mut().item_spacing.x = 6.0;
                if configured && k::pill_button(ui, Some(Icon::Groups), "Open Popup", false).clicked() {
                    self.show_home_jam_sheet = !self.show_home_jam_sheet;
                }
                if self.jam.snap.active && k::pill_button(ui, Some(Icon::Play), "Open Player", true).clicked() {
                    self.jam.send(JamCmd::EnterPlayer);
                    self.in_player = true;
                }
            });
        });
        ui.add_space(10.0);

        let bottom_pad = if has_rail { 24.0 } else { 84.0 };
        let w = content_w.min(1040.0);
        let pad_x = ((content_w - w) * 0.5).max(0.0);
        let mut save = false;

        egui::ScrollArea::vertical()
            .id_salt("home-watch-together-scroll")
            .auto_shrink([false, false])
            .show(ui, |ui| {
                ui.horizontal(|ui| {
                    if pad_x > 0.5 {
                        ui.add_space(pad_x);
                    }
                    ui.vertical(|ui| {
                        ui.set_width(w);
                        k::two_tone_heading(ui, "Watch Together.", "Encrypted sync & room preferences.", 26.0);
                        ui.add_space(10.0);

                        let snap = self.jam.snap.clone();
                        k::bento_frame().show(ui, |ui| {
                            ui.horizontal(|ui| {
                                let (tile_r, _) = ui.allocate_exact_size(vec2(42.0, 42.0), Sense::hover());
                                k::paint_icon_tile(ui.painter(), tile_r, 10.0, Icon::Groups, k::text());
                                ui.add_space(6.0);
                                ui.vertical(|ui| {
                                    let status_title = if snap.active {
                                        format!("Live Room · {} · {} participant(s)", snap.formatted_code, snap.participants.len())
                                    } else {
                                        "Ready to host or join a Watch Together room".to_string()
                                    };
                                    let status_sub = if snap.active {
                                        format!("{}  ·  Drift {} ms  ·  RTT {} ms", snap.connection_label, snap.drift_ms, snap.rtt_ms)
                                    } else if configured {
                                        "SPAKE2 + Noise KK End-to-End Encrypted · Up to 8 viewers".to_string()
                                    } else {
                                        "Supabase relay credentials not configured in this build".to_string()
                                    };
                                    ui.label(RichText::new(status_title).size(15.0).family(k::semibold()).color(k::text()));
                                    ui.label(RichText::new(status_sub).size(12.0).color(k::text2()));
                                });
                                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                    if configured && !snap.active && k::pill_button(ui, Some(Icon::Play), "Host Video", true).clicked() {
                                        if let Some(p) = rfd::FileDialog::new()
                                            .add_filter("Video", &["mp4", "mkv", "mov", "webm", "avi"])
                                            .pick_file()
                                        {
                                            self.open_path(&p);
                                            self.start_jam_host_for_path(Some(p));
                                        }
                                    }
                                });
                            });
                        });

                        if self.jam.pending_invite.is_some() {
                            ui.add_space(10.0);
                            self.home_pending_invite_banner(ui);
                        }
                        ui.add_space(12.0);

                        let two_col = w >= 780.0;
                        if two_col {
                            let col_gap = 16.0;
                            let left_w = ((w - col_gap) * 0.48).floor();
                            let right_w = w - col_gap - left_w;
                            ui.horizontal_top(|ui| {
                                ui.spacing_mut().item_spacing.x = col_gap;
                                ui.vertical(|ui| {
                                    ui.set_width(left_w);
                                    self.watch_together_room_card(ui, configured);
                                });
                                ui.vertical(|ui| {
                                    ui.set_width(right_w);
                                    save |= self.watch_together_settings_cards(ui);
                                });
                            });
                        } else {
                            self.watch_together_room_card(ui, configured);
                            ui.add_space(12.0);
                            save |= self.watch_together_settings_cards(ui);
                        }
                        ui.add_space(bottom_pad);
                    });
                });
            });

        if save {
            self.s.save();
        }
    }

    fn watch_together_room_card(&mut self, ui: &mut Ui, configured: bool) {
        ui.label(RichText::new("ROOM, CHAT & FRIENDS").size(11.0).monospace().color(k::text3()));
        ui.add_space(6.0);
        if !configured {
            k::empty_state_card(
                ui,
                Icon::Groups,
                "Watch Together Not Configured",
                "Set SUPABASE_URL / SUPABASE_ANON_KEY to connect encrypted Watch Together rooms.",
            );
            return;
        }
        k::bento_frame().show(ui, |ui| {
            let chat_lbl = if self.jam.unread_chat > 0 {
                format!("Chat ({})", self.jam.unread_chat)
            } else {
                "Chat".to_string()
            };
            if let Some(next_tab) = k::segmented_tabs_with_icons(
                ui,
                egui::Id::new("page-jam-tabs"),
                self.jam.active_tab,
                &[
                    (0_usize, Icon::Link, "Session"),
                    (1_usize, Icon::Sparkles, chat_lbl.as_str()),
                    (2_usize, Icon::Groups, "Friends"),
                ],
                34.0,
            ) {
                self.jam.active_tab = next_tab;
                if next_tab == 1 {
                    self.jam.unread_chat = 0;
                } else if next_tab == 2 {
                    self.jam.send(JamCmd::CheckPendingInvites);
                }
            }
            ui.add_space(10.0);
            self.jam_panel_contents(ui);
        });
    }
}
