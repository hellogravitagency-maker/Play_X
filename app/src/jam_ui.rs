//! Simple Apple-level White & Black monochrome UI for GX Jam on Desktop (`gx-player`).

use crate::app::{PlayerApp, Sheet};
use crate::jam::{
    format_safety_number, DesktopJamController, FileMatchResult, FriendSaveStatus, JamCmd,
    JamControlMode, JamPhaseView, MAX_PARTICIPANTS,
};
use crate::settings::HomeViewTab;
use crate::ui_kit::{self as k, Icon};
use eframe::egui::{
    self, pos2, vec2, Align, Align2, Color32, FontId, Layout, Rect, RichText, Sense, Stroke, Ui,
};
use qrcode::{EcLevel, QrCode};
use std::path::PathBuf;
use std::time::Instant;

const QUICK_REACTIONS: [&str; 6] = ["♥", "★", "👏", "😂", "😮", "🔥"];

pub(crate) fn paint_qr_card(ui: &mut Ui, content: &str, size_px: f32) {
    let Ok(code) = QrCode::with_error_correction_level(content.as_bytes(), EcLevel::M) else {
        return;
    };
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

fn role_badge(ui: &mut Ui, label: &str, prominent: bool) {
    let (fill, text_col) = if prominent {
        (k::accent_fill(), k::accent())
    } else {
        (k::card_hi(), k::text2())
    };
    egui::Frame::new()
        .fill(fill)
        .stroke(Stroke::NONE)
        .corner_radius(99.0)
        .inner_margin(egui::Margin::symmetric(8, 3))
        .show(ui, |ui| {
            ui.label(
                RichText::new(label)
                    .size(10.5)
                    .family(k::semibold())
                    .color(text_col),
            );
        });
}

fn host_highlight_frame() -> egui::Frame {
    egui::Frame::new()
        .fill(k::card())
        .stroke(if k::is_dark() {
            Stroke::NONE
        } else {
            Stroke::new(1.0, k::border_subtle().gamma_multiply(0.5))
        })
        .corner_radius(16.0)
        .inner_margin(egui::Margin::same(14))
        .shadow(k::card_shadow())
}

fn flat_section_frame() -> egui::Frame {
    egui::Frame::new()
        .fill(k::card())
        .stroke(if k::is_dark() {
            Stroke::NONE
        } else {
            Stroke::new(1.0, k::border_subtle().gamma_multiply(0.5))
        })
        .corner_radius(16.0)
        .inner_margin(egui::Margin::same(14))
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
        self.jam
            .send(JamCmd::SetPauseOnBuffer(self.s.jam_pause_on_buffer));
        self.jam.send(JamCmd::SetTightSync(self.s.jam_tight_sync));
        if self.in_player {
            self.jam.send(JamCmd::HostSyncInitial {
                pos_ms: (self.pos() * 1000.0) as i64,
                playing: self.playing,
                rate: self.effective_speed() as f32,
            });
            self.jam.send(JamCmd::EnterPlayer);
        }
        if self.s.jam_default_host_only {
            self.jam
                .send(JamCmd::SetControlMode(JamControlMode::HOST_ONLY));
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
                    ui.label(
                        RichText::new("GX JAM  ·  E2EE WATCH TOGETHER")
                            .size(10.0)
                            .monospace()
                            .color(k::text3()),
                    );
                    ui.add_space(2.0);
                    ui.label(
                        RichText::new("Watch local videos in sync")
                            .size(15.0)
                            .family(k::semibold())
                            .color(k::text()),
                    );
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
                            let path = if cur.demo {
                                None
                            } else {
                                Some(PathBuf::from(&cur.source))
                            };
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
                        ui.label(
                            RichText::new(format!("FRIEND INVITE  ·  {rem}s"))
                                .size(10.0)
                                .monospace()
                                .color(k::text3()),
                        );
                        ui.label(
                            RichText::new(format!(
                                "{} invited you to watch {}",
                                inv.friend_name, inv.video_title
                            ))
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

    pub(crate) fn join_code_boxes_ui(
        ui: &mut Ui,
        id_salt: &str,
        raw_code: &mut String,
        width: f32,
    ) -> bool {
        let mut submitted = false;
        let clean: Vec<char> = raw_code
            .chars()
            .filter(|c| c.is_ascii_alphanumeric())
            .map(|c| c.to_ascii_uppercase())
            .take(12)
            .collect();
        let mut slots = ['\0'; 12];
        for (i, ch) in clean.iter().enumerate() {
            slots[i] = *ch;
        }
        let gap_inner = crate::gx_tokens::spacing::S4;
        let gap_group = crate::gx_tokens::spacing::S8;
        let avail = width.max(240.0);
        let box_w = ((avail - gap_inner * 9.0 - gap_group * 2.0) / 12.0)
            .clamp(18.0, crate::gx_tokens::size::JOIN_CODE_BOX_WIDTH);
        let box_h = crate::gx_tokens::size::JOIN_CODE_BOX_HEIGHT;
        let layer = ui.layer_id();
        let slot_id = |i: usize| egui::Id::new((layer, id_salt, "join-box", i));

        ui.horizontal(|ui| {
            ui.spacing_mut().item_spacing.x = 0.0;
            for idx in 0..12 {
                if idx > 0 {
                    ui.add_space(if idx % 4 == 0 { gap_group } else { gap_inner });
                }
                let box_id = slot_id(idx);
                let mut buf = if slots[idx] == '\0' {
                    String::new()
                } else {
                    slots[idx].to_string()
                };
                let resp = ui.add_sized(
                    vec2(box_w, box_h),
                    egui::TextEdit::singleline(&mut buf)
                        .id(box_id)
                        .horizontal_align(Align::Center)
                        .vertical_align(Align::Center)
                        .font(FontId::new(
                            crate::gx_tokens::typography::TITLE.size.min(box_w * 0.72),
                            k::semibold(),
                        )),
                );
                k::paint_focus_ring(ui, &resp, crate::gx_tokens::radius::CHIP);

                let entered: Vec<char> = buf
                    .chars()
                    .filter(|c| c.is_ascii_alphanumeric())
                    .map(|c| c.to_ascii_uppercase())
                    .collect();
                if entered.len() > 1 {
                    let start = if idx == 0 || entered.len() >= 4 {
                        0
                    } else {
                        idx
                    };
                    for (offset, ch) in entered.into_iter().enumerate() {
                        if start + offset < 12 {
                            slots[start + offset] = ch;
                        }
                    }
                    let next_focus = (idx + 1).min(11);
                    ui.ctx().memory_mut(|m| {
                        m.request_focus(slot_id(next_focus));
                    });
                } else if entered.len() == 1
                    && Some(entered[0]) != (slots[idx] != '\0').then_some(slots[idx])
                {
                    slots[idx] = entered[0];
                    if idx + 1 < 12 {
                        ui.ctx().memory_mut(|m| {
                            m.request_focus(slot_id(idx + 1));
                        });
                    }
                } else if entered.is_empty() && slots[idx] != '\0' {
                    slots[idx] = '\0';
                }

                if resp.has_focus()
                    && ui.input(|i| i.key_pressed(egui::Key::Backspace))
                    && slots[idx] == '\0'
                    && idx > 0
                {
                    slots[idx - 1] = '\0';
                    ui.ctx().memory_mut(|m| {
                        m.request_focus(slot_id(idx - 1));
                    });
                }
                if resp.has_focus() && ui.input(|i| i.key_pressed(egui::Key::Enter)) {
                    submitted = true;
                }
            }
        });

        let compact: String = slots.iter().copied().filter(|&c| c != '\0').collect();
        let mut formatted = String::with_capacity(14);
        for (i, ch) in compact.chars().enumerate() {
            if i > 0 && i % 4 == 0 {
                formatted.push('-');
            }
            formatted.push(ch);
        }
        *raw_code = formatted;
        submitted
    }

    #[allow(clippy::too_many_arguments)]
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
        let scr = ctx.content_rect();
        let modal_w = (scr.width() - 28.0).clamp(320.0, 472.0);
        let modal_h = (scr.height() - 120.0).clamp(280.0, 584.0);
        let mut secondary_clicked = false;
        let fill_col = k::sheet();
        let offset_y = if player_mode { 0.0 } else { 14.0 };
        let snap_ref = self.jam.snap.clone();
        let has_loaded_video = self.current.is_some();
        let header_badge = if snap_ref.active {
            if snap_ref.is_host {
                Some(("HOST · LIVE", true))
            } else {
                Some(("SYNCED", false))
            }
        } else if player_mode || has_loaded_video {
            Some(("HOST THIS VIDEO", true))
        } else {
            None
        };
        let header_sub = if snap_ref.active && !snap_ref.formatted_code.is_empty() {
            format!(
                "ROOM {}  ·  {}/{} WATCHING",
                snap_ref.formatted_code,
                snap_ref.participants.len(),
                MAX_PARTICIPANTS
            )
        } else {
            "GX JAM  ·  END-TO-END ENCRYPTED".to_string()
        };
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
                    .stroke(Stroke::NONE)
                    .corner_radius(20.0)
                    .inner_margin(egui::Margin::same(16))
                    .shadow(k::soft_shadow()),
            )
            .show(ctx, |ui| {
                ui.horizontal(|ui| {
                    let (tile_r, _) = ui.allocate_exact_size(vec2(34.0, 34.0), Sense::hover());
                    k::paint_icon_tile(ui.painter(), tile_r, 10.0, Icon::Groups, k::text());
                    ui.add_space(6.0);
                    ui.vertical(|ui| {
                        ui.horizontal(|ui| {
                            ui.spacing_mut().item_spacing.x = 8.0;
                            ui.label(
                                RichText::new("Watch Together")
                                    .size(15.5)
                                    .family(k::semibold())
                                    .color(k::text()),
                            );
                            if let Some((badge_txt, prom)) = header_badge {
                                role_badge(ui, badge_txt, prom);
                            }
                        });
                        ui.label(
                            RichText::new(header_sub)
                                .size(10.0)
                                .monospace()
                                .color(k::text3()),
                        );
                    });
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        if k::icon_button(ui, Icon::Close, 28.0, false, "Close Watch Together")
                            .clicked()
                        {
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
                let friends_lbl = if self.jam.pending_invite.is_some() {
                    "Friends (!)".to_string()
                } else {
                    "Friends".to_string()
                };
                let queue_lbl = if snap_ref.queue.is_empty() {
                    "Queue".to_string()
                } else {
                    format!("Queue ({})", snap_ref.queue.len())
                };
                if let Some(next_tab) = k::segmented_tabs_with_icons(
                    ui,
                    tabs_id,
                    self.jam.active_tab,
                    &[
                        (0_usize, Icon::Link, "Session"),
                        (1_usize, Icon::Sparkles, chat_lbl.as_str()),
                        (3_usize, Icon::Play, queue_lbl.as_str()),
                        (2_usize, Icon::Groups, friends_lbl.as_str()),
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
                if let Some(banner) = &snap_ref.status_banner {
                    flat_section_frame().show(ui, |ui| {
                        ui.label(
                            RichText::new(banner)
                                .size(12.5)
                                .family(k::semibold())
                                .color(k::text()),
                        );
                    });
                    ui.add_space(8.0);
                }
                egui::ScrollArea::vertical()
                    .auto_shrink([false, false])
                    .show(ui, |ui| {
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
                (3_usize, Icon::Play, "Queue"),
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
            3 => self.jam_queue_tab_ui(ui),
            _ => self.jam_session_tab_ui(ui),
        }
    }

    fn jam_session_tab_ui(&mut self, ui: &mut Ui) {
        if self.jam.pending_invite.is_some() {
            self.home_pending_invite_banner(ui);
            ui.add_space(8.0);
        }
        let snap = self.jam.snap.clone();
        match &snap.phase {
            JamPhaseView::Idle => {
                let w = ui.available_width();
                if let Some((cur_title, cur_source, cur_demo, cur_res)) =
                    self.current.as_ref().map(|c| {
                        (
                            c.title.clone(),
                            c.source.clone(),
                            c.demo,
                            c.info.as_ref().and_then(|i| i.resolution_label()),
                        )
                    })
                {
                    // Highlighted Host Hero Card when opened from a loaded/playing video
                    host_highlight_frame().show(ui, |ui| {
                        ui.horizontal(|ui| {
                            role_badge(ui, "HOST THIS VIDEO", true);
                            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                let dur_s = self.duration();
                                let mut meta_parts = Vec::new();
                                if dur_s > 1.0 {
                                    meta_parts.push(k::fmt_time(dur_s));
                                }
                                if let Some(res) = &cur_res {
                                    meta_parts.push(res.clone());
                                }
                                if !meta_parts.is_empty() {
                                    ui.label(
                                        RichText::new(meta_parts.join(" · "))
                                            .size(10.5)
                                            .monospace()
                                            .color(k::text3()),
                                    );
                                }
                            });
                        });
                        ui.add_space(6.0);
                        ui.label(
                            RichText::new(&cur_title)
                                .size(15.5)
                                .family(k::semibold())
                                .color(k::text()),
                        );
                        ui.add_space(8.0);
                        ui.horizontal_wrapped(|ui| {
                            ui.spacing_mut().item_spacing.x = 6.0;
                            if k::chip(
                                ui,
                                if self.s.jam_host_stream {
                                    "Stream Direct"
                                } else {
                                    "Local Match Only"
                                },
                                self.s.jam_host_stream,
                            )
                            .clicked()
                            {
                                self.s.jam_host_stream = !self.s.jam_host_stream;
                                self.s.save();
                            }
                            if k::chip(
                                ui,
                                if self.s.jam_default_host_only {
                                    "Host Controls"
                                } else {
                                    "Everyone Controls"
                                },
                                self.s.jam_default_host_only,
                            )
                            .clicked()
                            {
                                self.s.jam_default_host_only = !self.s.jam_default_host_only;
                                self.s.save();
                            }
                            if k::chip(
                                ui,
                                if self.s.jam_relay_only {
                                    "Hide IP"
                                } else {
                                    "Direct P2P"
                                },
                                self.s.jam_relay_only,
                            )
                            .clicked()
                            {
                                self.s.jam_relay_only = !self.s.jam_relay_only;
                                self.s.save();
                            }
                        });
                        ui.add_space(10.0);
                        if k::pill_button(ui, Some(Icon::Play), "Start Hosting · Create Code", true)
                            .clicked()
                        {
                            let path = if cur_demo {
                                None
                            } else {
                                Some(PathBuf::from(&cur_source))
                            };
                            self.start_jam_host_for_path(path);
                        }
                        let active_friends: Vec<_> = self
                            .jam
                            .friends
                            .iter()
                            .filter(|f| !f.blocked)
                            .take(5)
                            .cloned()
                            .collect();
                        if !active_friends.is_empty() {
                            ui.add_space(8.0);
                            k::bento_divider(ui);
                            ui.add_space(6.0);
                            ui.label(
                                RichText::new("QUICK INVITE FRIEND")
                                    .size(10.0)
                                    .monospace()
                                    .color(k::text3()),
                            );
                            ui.add_space(4.0);
                            ui.horizontal_wrapped(|ui| {
                                ui.spacing_mut().item_spacing.x = 6.0;
                                for f in active_friends {
                                    if k::chip(ui, &format!("+ {}", f.display_name), false)
                                        .clicked()
                                        && !cur_demo
                                    {
                                        self.jam.active_tab = 0;
                                        self.jam.send(JamCmd::InviteFriend {
                                            friend: f,
                                            display_name: self.jam.display_name_input.clone(),
                                            video_path: Some(PathBuf::from(&cur_source)),
                                            duration_ms: (self.duration() * 1000.0) as i64,
                                            host_stream_enabled: self.s.jam_host_stream,
                                        });
                                        self.jam.send(JamCmd::SetPauseOnBuffer(
                                            self.s.jam_pause_on_buffer,
                                        ));
                                        self.jam.send(JamCmd::SetTightSync(self.s.jam_tight_sync));
                                        if self.in_player {
                                            self.jam.send(JamCmd::HostSyncInitial {
                                                pos_ms: (self.pos() * 1000.0) as i64,
                                                playing: self.playing,
                                                rate: self.effective_speed() as f32,
                                            });
                                            self.jam.send(JamCmd::EnterPlayer);
                                        }
                                        if self.s.jam_default_host_only {
                                            self.jam.send(JamCmd::SetControlMode(
                                                JamControlMode::HOST_ONLY,
                                            ));
                                        }
                                    }
                                }
                            });
                        }
                    });

                    ui.add_space(8.0);
                    self.jam_watch_link_card_ui(ui, "jam-idle-link-v", w, false);

                    ui.add_space(8.0);
                    let join_open_id = egui::Id::new("jam-idle-join-expanded");
                    let mut show_join = ui
                        .ctx()
                        .data(|d| d.get_temp::<bool>(join_open_id).unwrap_or(false));
                    flat_section_frame().show(ui, |ui| {
                        ui.horizontal(|ui| {
                            ui.label(
                                RichText::new("Or join a friend's room")
                                    .size(13.0)
                                    .family(k::semibold())
                                    .color(k::text2()),
                            );
                            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                if k::chip(
                                    ui,
                                    if show_join { "Hide" } else { "Enter Code" },
                                    show_join,
                                )
                                .clicked()
                                {
                                    show_join = !show_join;
                                    ui.ctx()
                                        .data_mut(|d| d.insert_temp(join_open_id, show_join));
                                }
                            });
                        });
                        if show_join {
                            ui.add_space(8.0);
                            ui.label(
                                RichText::new("DISPLAY NAME")
                                    .size(10.5)
                                    .monospace()
                                    .color(k::text3()),
                            );
                            ui.add_space(3.0);
                            if k::text_input_box(
                                ui,
                                &mut self.jam.display_name_input,
                                "Your name",
                                w - 28.0,
                            )
                            .changed()
                            {
                                self.sync_jam_display_name();
                            }
                            ui.add_space(6.0);
                            ui.label(
                                RichText::new("12-CHARACTER CODE")
                                    .size(10.5)
                                    .monospace()
                                    .color(k::text3()),
                            );
                            ui.add_space(3.0);
                            let enter_join = Self::join_code_boxes_ui(
                                ui,
                                "jam-modal-join",
                                &mut self.jam.join_code_input,
                                w - 28.0,
                            );
                            ui.add_space(8.0);
                            if (enter_join
                                || k::pill_button(ui, Some(Icon::Link), "Join Room", false)
                                    .clicked())
                                && !self.jam.join_code_input.trim().is_empty()
                            {
                                self.jam.send(JamCmd::JoinCode {
                                    raw_code: self.jam.join_code_input.clone(),
                                    display_name: self.jam.display_name_input.clone(),
                                    relay_only: self.s.jam_relay_only,
                                });
                                self.jam.send(JamCmd::SetTightSync(self.s.jam_tight_sync));
                            }
                        }
                    });
                } else {
                    // Home / no video loaded yet: clean Host + Join layout
                    host_highlight_frame().show(ui, |ui| {
                        ui.horizontal(|ui| {
                            role_badge(ui, "HOST A VIDEO", true);
                            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                ui.label(
                                    RichText::new("Up to 8 synced")
                                        .size(10.5)
                                        .monospace()
                                        .color(k::text3()),
                                );
                            });
                        });
                        ui.add_space(6.0);
                        ui.label(
                            RichText::new("Start an encrypted Watch Together room")
                                .size(14.5)
                                .family(k::semibold())
                                .color(k::text()),
                        );
                        ui.add_space(8.0);
                        ui.horizontal_wrapped(|ui| {
                            ui.spacing_mut().item_spacing.x = 6.0;
                            if k::chip(
                                ui,
                                if self.s.jam_host_stream {
                                    "Stream Direct"
                                } else {
                                    "Local Match"
                                },
                                self.s.jam_host_stream,
                            )
                            .clicked()
                            {
                                self.s.jam_host_stream = !self.s.jam_host_stream;
                                self.s.save();
                            }
                            if k::chip(
                                ui,
                                if self.s.jam_relay_only {
                                    "Hide IP"
                                } else {
                                    "Direct P2P"
                                },
                                self.s.jam_relay_only,
                            )
                            .clicked()
                            {
                                self.s.jam_relay_only = !self.s.jam_relay_only;
                                self.s.save();
                            }
                        });
                        ui.add_space(8.0);
                        if k::pill_button(ui, Some(Icon::Play), "Pick Video & Host", true).clicked()
                        {
                            if let Some(p) = rfd::FileDialog::new()
                                .add_filter("Video", &["mp4", "mkv", "mov", "webm", "avi"])
                                .pick_file()
                            {
                                self.open_path(&p);
                                self.start_jam_host_for_path(Some(p));
                            }
                        }
                    });
                    ui.add_space(8.0);
                    self.jam_watch_link_card_ui(ui, "jam-idle-link", w, false);
                    ui.add_space(8.0);
                    flat_section_frame().show(ui, |ui| {
                        ui.label(
                            RichText::new("JOIN BY CODE")
                                .size(10.5)
                                .monospace()
                                .color(k::text3()),
                        );
                        ui.add_space(4.0);
                        if k::text_input_box(
                            ui,
                            &mut self.jam.display_name_input,
                            "Your display name",
                            w - 28.0,
                        )
                        .changed()
                        {
                            self.sync_jam_display_name();
                        }
                        ui.add_space(6.0);
                        let enter_join = Self::join_code_boxes_ui(
                            ui,
                            "jam-home-join",
                            &mut self.jam.join_code_input,
                            w - 28.0,
                        );
                        ui.add_space(8.0);
                        if enter_join
                            || k::pill_button(ui, Some(Icon::Link), "Join Jam", false).clicked()
                        {
                            self.jam.send(JamCmd::JoinCode {
                                raw_code: self.jam.join_code_input.clone(),
                                display_name: self.jam.display_name_input.clone(),
                                relay_only: self.s.jam_relay_only,
                            });
                            self.jam.send(JamCmd::SetTightSync(self.s.jam_tight_sync));
                        }
                    });
                }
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
                            RichText::new(format!(
                                "Safety words: {}",
                                snap.safety_words.join(" · ")
                            ))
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
                        if !snap.is_host
                            && !snap.safety_words.is_empty()
                            && k::chip(ui, "Use Local File", false).clicked()
                        {
                            if let Some(p) = rfd::FileDialog::new()
                                .add_filter("Video", &["mp4", "mkv", "mov", "webm", "avi"])
                                .pick_file()
                            {
                                self.open_path(&p);
                                let dur = (self.duration() * 1000.0) as i64;
                                self.jam.send(JamCmd::SelectGuestVideo {
                                    path: p,
                                    duration_ms: dur,
                                });
                            }
                        }
                    });
                });
            }
            JamPhaseView::HostingLobby | JamPhaseView::InSession => {
                // Live Now Playing & Interactive Transport Card (highlighted border when Hosting)
                let frame = if snap.is_host {
                    host_highlight_frame()
                } else {
                    flat_section_frame()
                };
                frame.show(ui, |ui| {
                    ui.horizontal(|ui| {
                        ui.vertical(|ui| {
                            let vtitle = if snap.video_title.trim().is_empty() {
                                "No video loaded".to_string()
                            } else {
                                snap.video_title.clone()
                            };
                            ui.horizontal(|ui| {
                                ui.spacing_mut().item_spacing.x = 6.0;
                                role_badge(
                                    ui,
                                    if snap.is_host { "HOST" } else { "SYNCED" },
                                    snap.is_host,
                                );
                                ui.label(
                                    RichText::new("NOW PLAYING")
                                        .size(10.0)
                                        .monospace()
                                        .color(k::text3()),
                                );
                            });
                            ui.add_space(4.0);
                            ui.label(
                                RichText::new(vtitle)
                                    .size(14.5)
                                    .family(k::semibold())
                                    .color(k::text()),
                            );
                            if let Some(link_url) = &snap.active_link_url {
                                let plat = snap
                                    .active_link_platform
                                    .as_deref()
                                    .filter(|s| !s.is_empty())
                                    .unwrap_or("Web Link");
                                ui.horizontal(|ui| {
                                    role_badge(ui, plat, false);
                                    let short = if link_url.chars().count() > 42 {
                                        let cut: String = link_url.chars().take(42).collect();
                                        format!("{cut}…")
                                    } else {
                                        link_url.clone()
                                    };
                                    ui.label(RichText::new(short).size(11.0).color(k::text3()));
                                });
                            }
                            let time_s = k::fmt_time((snap.room_pos_ms as f64) / 1000.0);
                            let dur_s = if snap.room_duration_ms > 0 {
                                format!(
                                    " / {}",
                                    k::fmt_time((snap.room_duration_ms as f64) / 1000.0)
                                )
                            } else {
                                String::new()
                            };
                            let state_s = if snap.waiting_for.is_some() {
                                "Buffering"
                            } else if snap.room_playing {
                                "Playing"
                            } else {
                                "Paused"
                            };
                            let sync_s = if snap.is_host {
                                format!("{state_s} · {time_s}{dur_s} · {:.2}×", snap.room_rate)
                            } else if snap.clock_synced {
                                format!(
                                    "{state_s} · {time_s}{dur_s} · {:.2}× · {:+}ms · RTT {}ms",
                                    snap.room_rate, snap.drift_ms, snap.rtt_ms
                                )
                            } else {
                                format!("{state_s} · {time_s}{dur_s} · Syncing clock…")
                            };
                            ui.label(
                                RichText::new(sync_s)
                                    .size(11.0)
                                    .monospace()
                                    .color(k::text2()),
                            );
                        });
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            if (!snap.is_host
                                && k::chip(ui, "Sync Now", snap.drift_ms.abs() > 250).clicked())
                                || (snap.is_host && k::chip(ui, "Pulse", false).clicked())
                            {
                                self.jam.send(JamCmd::ForceResync);
                            }
                        });
                    });

                    // Slim interactive timeline scrubber inside the Jam popup/card
                    if snap.room_duration_ms > 0 {
                        ui.add_space(8.0);
                        let bar_w = ui.available_width();
                        let (bar_rect, bar_resp) = ui.allocate_exact_size(
                            vec2(bar_w, 16.0),
                            if snap.can_control_playback {
                                Sense::click_and_drag()
                            } else {
                                Sense::hover()
                            },
                        );
                        let track =
                            Rect::from_center_size(bar_rect.center(), vec2(bar_rect.width(), 4.0));
                        let frac = ((snap.room_pos_ms as f64)
                            / (snap.room_duration_ms.max(1) as f64))
                            .clamp(0.0, 1.0) as f32;
                        let p = ui.painter();
                        p.rect_filled(track, 2.0, k::track_neutral());
                        if frac > 0.002 {
                            let fill = Rect::from_min_max(
                                track.min,
                                pos2(track.left() + track.width() * frac, track.max.y),
                            );
                            p.rect_filled(fill, 2.0, k::text());
                        }
                        p.circle_filled(
                            pos2(track.left() + track.width() * frac, track.center().y),
                            5.0,
                            k::text(),
                        );
                        if snap.can_control_playback
                            && (bar_resp.clicked() || bar_resp.drag_stopped())
                        {
                            if let Some(pos_pt) = bar_resp.interact_pointer_pos() {
                                let target_frac =
                                    ((pos_pt.x - track.left()) / track.width().max(1.0))
                                        .clamp(0.0, 1.0) as f64;
                                self.seek(target_frac * ((snap.room_duration_ms as f64) / 1000.0));
                            }
                        }
                    }

                    if snap.can_control_playback && self.current.is_some() {
                        ui.add_space(8.0);
                        ui.horizontal_wrapped(|ui| {
                            ui.spacing_mut().item_spacing.x = 5.0;
                            if k::chip(ui, "-30s", false).clicked() {
                                self.seek((self.pos() - 30.0).max(0.0));
                            }
                            if k::chip(ui, "-10s", false).clicked() {
                                self.seek((self.pos() - 10.0).max(0.0));
                            }
                            let play_icon = if snap.room_playing {
                                Icon::Pause
                            } else {
                                Icon::Play
                            };
                            let play_lbl = if snap.room_playing { "Pause" } else { "Play" };
                            if k::pill_button(ui, Some(play_icon), play_lbl, true).clicked() {
                                self.toggle_play();
                            }
                            if k::chip(ui, "+10s", false).clicked() {
                                self.seek(self.pos() + 10.0);
                            }
                            if k::chip(ui, "+30s", false).clicked() {
                                self.seek(self.pos() + 30.0);
                            }
                        });
                        ui.add_space(6.0);
                        ui.horizontal_wrapped(|ui| {
                            ui.spacing_mut().item_spacing.x = 5.0;
                            for sp in [0.75_f64, 1.0, 1.25, 1.5, 2.0] {
                                let active_sp = (snap.room_rate as f64 - sp).abs() < 0.03;
                                let lbl = if (sp - sp.round()).abs() < 0.01 {
                                    format!("{:.0}×", sp)
                                } else {
                                    format!("{sp}×")
                                };
                                if k::chip(ui, &lbl, active_sp).clicked() {
                                    self.set_speed(sp, true);
                                }
                            }
                        });
                    }
                });

                // Compact Invite Code & Toggleable QR Card
                let qr_open_id = egui::Id::new("jam-qr-expanded");
                let mut show_qr = ui.ctx().data(|d| {
                    d.get_temp::<bool>(qr_open_id)
                        .unwrap_or(matches!(snap.phase, JamPhaseView::HostingLobby))
                });
                flat_section_frame().show(ui, |ui| {
                    ui.horizontal(|ui| {
                        ui.vertical(|ui| {
                            ui.label(
                                RichText::new("INVITE CODE")
                                    .size(10.0)
                                    .monospace()
                                    .color(k::text3()),
                            );
                            ui.label(
                                RichText::new(&snap.formatted_code)
                                    .size(17.5)
                                    .monospace()
                                    .color(k::text()),
                            );
                            if let Some(exp) = snap.expires_at {
                                let secs = exp.saturating_duration_since(Instant::now()).as_secs();
                                ui.label(
                                    RichText::new(format!(
                                        "Expires {:02}:{:02}",
                                        secs / 60,
                                        secs % 60
                                    ))
                                    .size(10.5)
                                    .monospace()
                                    .color(k::text3()),
                                );
                            }
                        });
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            if !snap.deep_link.is_empty()
                                && k::chip(ui, if show_qr { "Hide QR" } else { "QR" }, show_qr)
                                    .clicked()
                            {
                                show_qr = !show_qr;
                                ui.ctx().data_mut(|d| d.insert_temp(qr_open_id, show_qr));
                            }
                            if !snap.deep_link.is_empty()
                                && k::pill_button(ui, None, "Copy Link", false).clicked()
                            {
                                ui.ctx().copy_text(snap.deep_link.clone());
                                self.toast("Copied GX Jam invite link".into());
                            }
                            if !snap.formatted_code.is_empty()
                                && k::chip(ui, "Code", false)
                                    .on_hover_text("Copy 12-char code")
                                    .clicked()
                            {
                                ui.ctx().copy_text(snap.formatted_code.clone());
                                self.toast("Copied 12-char room code".into());
                            }
                        });
                    });
                    if show_qr && !snap.deep_link.is_empty() {
                        ui.add_space(8.0);
                        ui.horizontal(|ui| {
                            paint_qr_card(ui, &snap.deep_link, 112.0);
                            if !snap.safety_words.is_empty() {
                                ui.add_space(10.0);
                                ui.vertical(|ui| {
                                    ui.label(
                                        RichText::new("SAFETY WORDS")
                                            .size(10.0)
                                            .monospace()
                                            .color(k::text3()),
                                    );
                                    ui.label(
                                        RichText::new(snap.safety_words.join(" · "))
                                            .size(11.5)
                                            .monospace()
                                            .color(k::text()),
                                    );
                                });
                            }
                        });
                    } else if !snap.safety_words.is_empty() {
                        ui.add_space(4.0);
                        ui.label(
                            RichText::new(format!(
                                "Safety words: {}",
                                snap.safety_words.join(" · ")
                            ))
                            .size(11.0)
                            .monospace()
                            .color(k::text3()),
                        );
                    }
                });

                if snap.is_host {
                    ui.add_space(8.0);
                    flat_section_frame().show(ui, |ui| {
                        ui.label(
                            RichText::new("HOST CONTROLS")
                                .size(10.0)
                                .monospace()
                                .color(k::text3()),
                        );
                        ui.add_space(4.0);
                        ui.horizontal_wrapped(|ui| {
                            if k::chip(
                                ui,
                                "Everyone Controls",
                                snap.control_mode == JamControlMode::EVERYONE,
                            )
                            .clicked()
                            {
                                self.jam
                                    .send(JamCmd::SetControlMode(JamControlMode::EVERYONE));
                            }
                            if k::chip(
                                ui,
                                "Host Only",
                                snap.control_mode == JamControlMode::HOST_ONLY,
                            )
                            .clicked()
                            {
                                self.jam
                                    .send(JamCmd::SetControlMode(JamControlMode::HOST_ONLY));
                            }
                            if snap.participants.len() < MAX_PARTICIPANTS
                                && k::chip(ui, "+ Invite", false).clicked()
                            {
                                self.jam.send(JamCmd::InviteMore);
                            }
                            if k::chip(ui, "Auto-pause", snap.pause_on_buffer)
                                .on_hover_text("Pause everyone while someone buffers")
                                .clicked()
                            {
                                self.jam
                                    .send(JamCmd::SetPauseOnBuffer(!snap.pause_on_buffer));
                            }
                            if k::chip(
                                ui,
                                if snap.allow_viewer_video_change {
                                    "Viewers switch video"
                                } else {
                                    "Host switches video"
                                },
                                snap.allow_viewer_video_change,
                            )
                            .clicked()
                            {
                                self.jam.send(JamCmd::SetAllowViewerVideoChange(
                                    !snap.allow_viewer_video_change,
                                ));
                            }
                        });
                    });
                }

                ui.add_space(8.0);
                flat_section_frame().show(ui, |ui| {
                    ui.label(
                        RichText::new(format!(
                            "PARTICIPANTS ({}/{})",
                            snap.participants.len(),
                            MAX_PARTICIPANTS
                        ))
                        .size(10.0)
                        .monospace()
                        .color(k::text3()),
                    );
                    ui.add_space(4.0);
                    for p in &snap.participants {
                        ui.horizontal(|ui| {
                            ui.label(
                                RichText::new(&p.display_name)
                                    .size(13.0)
                                    .family(if p.is_host {
                                        k::semibold()
                                    } else {
                                        egui::FontFamily::Proportional
                                    })
                                    .color(k::text()),
                            );
                            if p.is_host {
                                role_badge(ui, "HOST", true);
                            }
                            if p.catching_up {
                                role_badge(ui, "Catching up", false);
                            }
                            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                if snap.is_host
                                    && !p.is_host
                                    && k::icon_button(
                                        ui,
                                        Icon::Close,
                                        24.0,
                                        false,
                                        "Remove from Jam",
                                    )
                                    .clicked()
                                {
                                    self.jam.send(JamCmd::KickPeer(p.id.clone()));
                                }
                                if snap.is_host
                                    && !p.is_host
                                    && snap.control_mode == JamControlMode::HOST_ONLY
                                {
                                    let label = if p.can_control { "Control" } else { "Allow" };
                                    if k::chip(ui, label, p.can_control).clicked() {
                                        self.jam.send(JamCmd::SetPeerControl {
                                            peer_id: p.id.clone(),
                                            allowed: !p.can_control,
                                        });
                                    }
                                }
                                if p.is_host != snap.is_host && !p.ed_pub_hex.is_empty() {
                                    let label = match p.friend_save {
                                        FriendSaveStatus::None => "Save",
                                        FriendSaveStatus::LocalRequested => "Pending…",
                                        FriendSaveStatus::PeerRequested => "Accept",
                                        FriendSaveStatus::MutualSaved => "Mutual Friend",
                                    };
                                    if k::chip(
                                        ui,
                                        label,
                                        p.friend_save == FriendSaveStatus::PeerRequested,
                                    )
                                    .clicked()
                                        && matches!(
                                            p.friend_save,
                                            FriendSaveStatus::None
                                                | FriendSaveStatus::PeerRequested
                                        )
                                    {
                                        self.jam.send(JamCmd::SaveFriend(p.id.clone()));
                                    }
                                }
                                let st = if p.catching_up {
                                    "Catching up"
                                } else if p.is_buffering {
                                    "Buffering"
                                } else if !p.is_host
                                    && p.can_control
                                    && snap.control_mode == JamControlMode::HOST_ONLY
                                {
                                    "Controller"
                                } else if p.file_matched {
                                    "Synced"
                                } else if p.is_host {
                                    ""
                                } else {
                                    "Streaming"
                                };
                                if !st.is_empty() {
                                    ui.label(
                                        RichText::new(st).size(10.5).monospace().color(k::text3()),
                                    );
                                }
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
                        self.sheet = None;
                    }
                    if snap.can_change_video
                        && k::pill_button(ui, Some(Icon::Folder), "Switch Video", false).clicked()
                    {
                        if let Some(p) = rfd::FileDialog::new()
                            .add_filter("Video", &["mp4", "mkv", "mov", "webm", "avi"])
                            .pick_file()
                        {
                            self.open_path(&p);
                        }
                    }
                    if !snap.is_host
                        && snap.active_link_url.is_none()
                        && k::chip(ui, "Local File", false).clicked()
                    {
                        if let Some(p) = rfd::FileDialog::new()
                            .add_filter("Video", &["mp4", "mkv", "mov", "webm", "avi"])
                            .pick_file()
                        {
                            self.open_path(&p);
                            let dur = (self.duration() * 1000.0) as i64;
                            self.jam.send(JamCmd::SelectGuestVideo {
                                path: p,
                                duration_ms: dur,
                            });
                        }
                    }
                    if k::chip(ui, "Share Subs", false)
                        .on_hover_text("Offer active or picked subtitle file")
                        .clicked()
                    {
                        self.share_active_subtitles_in_jam();
                    }
                    if let Some((shared_name, _)) = self.jam_shared_subtitle.clone() {
                        if k::chip(ui, &format!("Use: {shared_name}"), false).clicked() {
                            self.apply_shared_jam_subtitle();
                        }
                    }
                    if k::pill_button(
                        ui,
                        None,
                        if snap.is_host { "End Jam" } else { "Leave" },
                        false,
                    )
                    .clicked()
                    {
                        self.jam.send(JamCmd::Leave);
                    }
                });
                if snap.can_change_video {
                    ui.add_space(8.0);
                    self.jam_watch_link_card_ui(
                        ui,
                        "jam-active-switch-link",
                        ui.available_width(),
                        true,
                    );
                }
            }
            JamPhaseView::NeedsVideo => {
                k::bento_frame().show(ui, |ui| {
                    ui.label(
                        RichText::new("PICK YOUR LOCAL COPY")
                            .size(10.5)
                            .monospace()
                            .color(k::text3()),
                    );
                    ui.label(
                        RichText::new("Select the video file on this PC to verify sync.")
                            .size(13.0)
                            .color(k::text2()),
                    );
                    ui.add_space(8.0);
                    if k::pill_button(ui, Some(Icon::Folder), "Choose Video File", true).clicked() {
                        if let Some(p) = rfd::FileDialog::new()
                            .add_filter("Video", &["mp4", "mkv", "mov", "webm", "avi"])
                            .pick_file()
                        {
                            self.open_path(&p);
                            let dur = (self.duration() * 1000.0) as i64;
                            self.jam.send(JamCmd::SelectGuestVideo {
                                path: p,
                                duration_ms: dur,
                            });
                        }
                    }
                    self.mode_b_stream_offer_ui(ui, &snap);
                });
            }
            JamPhaseView::FileCheckReady(res, diff_ms) => {
                k::bento_frame().show(ui, |ui| {
                    let msg = match res {
                        FileMatchResult::MatchExact | FileMatchResult::Unset => {
                            "Exact file match · Ready to sync".to_string()
                        }
                        FileMatchResult::MismatchSimilarDuration => {
                            format!(
                                "Different version, may drift (±{:.1}s)",
                                (*diff_ms as f64) / 1000.0
                            )
                        }
                        FileMatchResult::MismatchBlocked => {
                            "File mismatch — pick another copy or stream from host.".to_string()
                        }
                    };
                    ui.label(RichText::new(msg).size(13.5).color(k::text()));
                    ui.add_space(8.0);
                    if *res != FileMatchResult::MismatchBlocked
                        && k::pill_button(ui, Some(Icon::Play), "Start Watching Together", true)
                            .clicked()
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
                            self.jam.send(JamCmd::SelectGuestVideo {
                                path: p,
                                duration_ms: dur,
                            });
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
        if let Some(reason) = &snap.stream_blocked_reason {
            ui.label(RichText::new(reason).size(12.5).color(k::text2()));
            return;
        }
        if meta.stream_limit_reached {
            ui.label(
                RichText::new(
                    "Host stream limit reached (4 guests max). Pick your own copy to join.",
                )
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

    fn extract_first_http_url(text: &str) -> Option<String> {
        text.split_whitespace().find_map(|tok| {
            let trimmed = tok.trim_matches(|c: char| {
                matches!(
                    c,
                    '(' | ')' | '[' | ']' | '<' | '>' | '"' | '\'' | ',' | '.'
                )
            });
            if crate::link_downloader::looks_like_http_url(trimmed) {
                crate::link_downloader::normalize_input_url(trimmed)
                    .or_else(|| Some(trimmed.to_string()))
            } else {
                None
            }
        })
    }

    fn fmt_chat_time(ms: i64) -> String {
        if ms <= 0 {
            return String::new();
        }
        let secs = (ms / 1000).rem_euclid(86_400);
        let h = secs / 3600;
        let m = (secs % 3600) / 60;
        format!("{h:02}:{m:02}")
    }

    fn jam_watch_link_card_ui(&mut self, ui: &mut Ui, id_salt: &str, w: f32, active_room: bool) {
        let resolving_link = self.jam.snap.resolving_link;
        flat_section_frame().show(ui, |ui| {
            ui.horizontal(|ui| {
                role_badge(
                    ui,
                    if active_room {
                        "SWITCH TO LINK"
                    } else {
                        "WATCH A LINK"
                    },
                    false,
                );
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    ui.label(
                        RichText::new("YouTube · Instagram · HLS · MP4")
                            .size(10.0)
                            .color(k::text3()),
                    );
                });
            });
            ui.add_space(6.0);
            ui.horizontal(|ui| {
                let btn_w = if active_room { 82.0 } else { 96.0 };
                let input_w = (w - btn_w - 40.0).max(140.0);
                let resp = ui.add_sized(
                    vec2(input_w, 34.0),
                    egui::TextEdit::singleline(&mut self.jam.link_input)
                        .id_salt((id_salt, "url"))
                        .hint_text("Paste video link (YouTube, Vimeo, .m3u8, .mp4)…"),
                );
                let enter = resp.lost_focus() && ui.input(|i| i.key_pressed(egui::Key::Enter));
                let has_url = crate::link_downloader::looks_like_http_url(&self.jam.link_input);
                let trigger_lbl = if resolving_link {
                    "Loading…"
                } else if active_room {
                    "Switch"
                } else {
                    "Watch"
                };
                if ui
                    .add_enabled(
                        has_url && !resolving_link,
                        egui::Button::new(
                            RichText::new(trigger_lbl)
                                .size(12.5)
                                .family(k::semibold())
                                .color(k::pill_text()),
                        )
                        .fill(k::pill_fill())
                        .corner_radius(crate::gx_tokens::radius::PILL)
                        .min_size(vec2(btn_w, 34.0)),
                    )
                    .clicked()
                    || (enter && has_url && !resolving_link)
                {
                    let url = crate::link_downloader::normalize_input_url(&self.jam.link_input)
                        .unwrap_or_else(|| self.jam.link_input.trim().to_string());
                    let ua = if self.s.http_user_agent.trim().is_empty() {
                        "GXPlayer (Windows)".to_string()
                    } else {
                        self.s.http_user_agent.clone()
                    };
                    if active_room {
                        self.jam.send(JamCmd::ChangeLinkVideo {
                            url,
                            user_agent: ua,
                            from_local_open: true,
                        });
                    } else {
                        self.jam.send(JamCmd::StartHostLink {
                            url,
                            user_agent: ua,
                            display_name: self.jam.display_name_input.clone(),
                            relay_only: self.s.jam_relay_only,
                        });
                        if self.s.jam_default_host_only {
                            self.jam
                                .send(JamCmd::SetControlMode(JamControlMode::HOST_ONLY));
                        }
                    }
                }
            });
            if resolving_link {
                ui.add_space(6.0);
                ui.horizontal(|ui| {
                    ui.add(egui::Spinner::new().size(13.0));
                    ui.label(
                        RichText::new("Resolving stream URL…")
                            .size(11.5)
                            .color(k::text2()),
                    );
                });
            } else if let Some(err) = &self.jam.link_error {
                ui.add_space(4.0);
                ui.label(RichText::new(err).size(11.5).color(k::sys_red()));
            }
        });
    }

    fn jam_chat_panel_ui(&mut self, ui: &mut Ui, id_salt: &str, max_h: f32, dark_glass: bool) {
        let can_change_video = self.jam.snap.can_change_video;
        let can_queue = self.jam.snap.local_can_add_queue;
        let mut pending_watch_url: Option<String> = None;
        let mut pending_queue_url: Option<String> = None;

        let scroll_h = (max_h - 86.0).max(120.0);
        egui::ScrollArea::vertical()
            .id_salt((id_salt, "chat-scroll"))
            .max_height(scroll_h)
            .stick_to_bottom(true)
            .show(ui, |ui| {
                ui.set_min_width(ui.available_width());
                if self.jam.chat.is_empty() {
                    ui.add_space(18.0);
                    ui.vertical_centered(|ui| {
                        ui.label(
                            RichText::new("Room Chat")
                                .size(13.5)
                                .family(k::semibold())
                                .color(if dark_glass { k::CINEMA_INK } else { k::text() }),
                        );
                        ui.add_space(3.0);
                        ui.label(
                            RichText::new(
                                "End-to-end encrypted messages vanish when Watch Together ends.",
                            )
                            .size(11.5)
                            .color(if dark_glass {
                                k::CINEMA_INK2
                            } else {
                                k::text3()
                            }),
                        );
                    });
                    ui.add_space(18.0);
                    return;
                }

                let len = self.jam.chat.len();
                let msgs = &self.jam.chat;
                for i in 0..len {
                    let msg = &msgs[i];
                    let prev_same = i > 0
                        && msgs[i - 1].is_local == msg.is_local
                        && if !msg.sender_id.is_empty() && !msgs[i - 1].sender_id.is_empty() {
                            msgs[i - 1].sender_id == msg.sender_id
                        } else {
                            msgs[i - 1].sender_name == msg.sender_name
                        }
                        && (msg.sent_at_ms - msgs[i - 1].sent_at_ms).abs() < 120_000;
                    let next_same = i + 1 < len
                        && msgs[i + 1].is_local == msg.is_local
                        && if !msg.sender_id.is_empty() && !msgs[i + 1].sender_id.is_empty() {
                            msgs[i + 1].sender_id == msg.sender_id
                        } else {
                            msgs[i + 1].sender_name == msg.sender_name
                        }
                        && (msgs[i + 1].sent_at_ms - msg.sent_at_ms).abs() < 120_000;

                    if i > 0 {
                        ui.add_space(if prev_same { 2.5 } else { 10.0 });
                    }

                    let max_bubble_w = (ui.available_width() * 0.78).clamp(130.0, 290.0);
                    let ink = if dark_glass { k::CINEMA_INK } else { k::text() };
                    let sub_ink = if dark_glass {
                        k::CINEMA_INK2
                    } else {
                        k::text3()
                    };
                    let link_url = Self::extract_first_http_url(&msg.text);
                    let time_str = if !next_same {
                        Self::fmt_chat_time(msg.sent_at_ms)
                    } else {
                        String::new()
                    };

                    if msg.is_local {
                        let fill = if dark_glass {
                            Color32::WHITE
                        } else {
                            k::pill_fill()
                        };
                        let fg = if dark_glass {
                            Color32::BLACK
                        } else {
                            k::pill_text()
                        };
                        let corner = egui::CornerRadius {
                            nw: 14,
                            sw: 14,
                            ne: if prev_same { 5 } else { 14 },
                            se: if next_same { 5 } else { 4 },
                        };
                        ui.with_layout(Layout::right_to_left(Align::TOP), |ui| {
                            ui.vertical(|ui| {
                                ui.set_max_width(max_bubble_w);
                                egui::Frame::new()
                                    .fill(fill)
                                    .corner_radius(corner)
                                    .inner_margin(egui::Margin::symmetric(12, 7))
                                    .show(ui, |ui| {
                                        ui.add(
                                            egui::Label::new(
                                                RichText::new(&msg.text).size(12.5).color(fg),
                                            )
                                            .wrap(),
                                        );
                                    });
                                if let Some(u) = &link_url {
                                    ui.add_space(3.0);
                                    ui.horizontal(|ui| {
                                        if (can_change_video || can_queue)
                                            && k::chip_icon(
                                                ui,
                                                Icon::Play,
                                                if can_change_video {
                                                    "Watch Link"
                                                } else {
                                                    "Queue Link"
                                                },
                                                false,
                                                ink,
                                            )
                                            .clicked()
                                        {
                                            if can_change_video {
                                                pending_watch_url = Some(u.clone());
                                            } else {
                                                pending_queue_url = Some(u.clone());
                                            }
                                        }
                                    });
                                }
                                if !time_str.is_empty() {
                                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                        ui.label(RichText::new(&time_str).size(9.5).color(sub_ink));
                                    });
                                }
                            });
                        });
                    } else {
                        let bubble_fill = if dark_glass {
                            Color32::from_rgba_unmultiplied(255, 255, 255, 24)
                        } else {
                            k::card_hi()
                        };
                        let bubble_stroke = if dark_glass {
                            Stroke::new(1.0, Color32::from_rgba_unmultiplied(255, 255, 255, 22))
                        } else {
                            Stroke::new(1.0, k::border())
                        };
                        let corner = egui::CornerRadius {
                            ne: 14,
                            se: 14,
                            nw: if prev_same { 5 } else { 14 },
                            sw: if next_same { 5 } else { 4 },
                        };
                        ui.horizontal_top(|ui| {
                            ui.spacing_mut().item_spacing.x = 7.0;
                            let av_sz = 22.0;
                            if !prev_same {
                                let (av_r, _) =
                                    ui.allocate_exact_size(vec2(av_sz, av_sz), Sense::hover());
                                ui.painter().circle_filled(
                                    av_r.center(),
                                    av_sz * 0.5,
                                    if dark_glass {
                                        Color32::from_rgba_unmultiplied(255, 255, 255, 34)
                                    } else {
                                        k::card_hi()
                                    },
                                );
                                let init: String = msg
                                    .sender_name
                                    .trim()
                                    .chars()
                                    .next()
                                    .map(|c| c.to_ascii_uppercase().to_string())
                                    .unwrap_or_else(|| "?".into());
                                ui.painter().text(
                                    av_r.center(),
                                    Align2::CENTER_CENTER,
                                    init,
                                    FontId::new(10.5, k::semibold()),
                                    ink,
                                );
                            } else {
                                ui.add_space(av_sz + 7.0);
                            }
                            ui.vertical(|ui| {
                                ui.set_max_width(max_bubble_w);
                                if !prev_same {
                                    ui.label(
                                        RichText::new(&msg.sender_name)
                                            .size(10.5)
                                            .family(k::semibold())
                                            .color(sub_ink),
                                    );
                                    ui.add_space(2.0);
                                }
                                egui::Frame::new()
                                    .fill(bubble_fill)
                                    .stroke(bubble_stroke)
                                    .corner_radius(corner)
                                    .inner_margin(egui::Margin::symmetric(12, 7))
                                    .show(ui, |ui| {
                                        ui.add(
                                            egui::Label::new(
                                                RichText::new(&msg.text).size(12.5).color(ink),
                                            )
                                            .wrap(),
                                        );
                                    });
                                if let Some(u) = &link_url {
                                    ui.add_space(3.0);
                                    if (can_change_video || can_queue)
                                        && k::chip_icon(
                                            ui,
                                            Icon::Play,
                                            if can_change_video {
                                                "Watch Link"
                                            } else {
                                                "Queue Link"
                                            },
                                            false,
                                            ink,
                                        )
                                        .clicked()
                                    {
                                        if can_change_video {
                                            pending_watch_url = Some(u.clone());
                                        } else {
                                            pending_queue_url = Some(u.clone());
                                        }
                                    }
                                }
                                if !time_str.is_empty() {
                                    ui.label(RichText::new(&time_str).size(9.5).color(sub_ink));
                                }
                            });
                        });
                    }
                }
            });

        if let Some(u) = pending_watch_url {
            let ua = if self.s.http_user_agent.trim().is_empty() {
                "GXPlayer (Windows)".to_string()
            } else {
                self.s.http_user_agent.clone()
            };
            self.jam.send(JamCmd::ChangeLinkVideo {
                url: u,
                user_agent: ua,
                from_local_open: true,
            });
        } else if let Some(u) = pending_queue_url {
            let title = format!("{} Video", crate::link_downloader::classify_url(&u).label());
            self.jam.send(JamCmd::AddQueueItem {
                item_id: crate::jam::encode_queue_link_item_id(&u),
                path: None,
                title,
                duration_ms: 0,
                playback_mode: crate::jam::JamQueuePlaybackMode::MODE_A,
            });
        }

        ui.add_space(6.0);
        // Compact quick-reaction strip
        ui.horizontal_wrapped(|ui| {
            ui.spacing_mut().item_spacing.x = 5.0;
            for sym in QUICK_REACTIONS {
                if k::chip(ui, sym, false).clicked() {
                    self.jam.send(JamCmd::SendReaction(sym.into()));
                }
            }
        });
        ui.add_space(6.0);
        // Capsule composer bar
        let cap_fill = if dark_glass {
            Color32::from_rgba_unmultiplied(255, 255, 255, 18)
        } else {
            k::card_hi()
        };
        let cap_stroke = if dark_glass {
            Stroke::new(1.0, Color32::from_rgba_unmultiplied(255, 255, 255, 34))
        } else {
            Stroke::new(1.0, k::border())
        };
        egui::Frame::new()
            .fill(cap_fill)
            .stroke(cap_stroke)
            .corner_radius(egui::CornerRadius::same(18))
            .inner_margin(egui::Margin::symmetric(10, 4))
            .show(ui, |ui| {
                ui.horizontal(|ui| {
                    let edit_w = (ui.available_width() - 62.0).max(110.0);
                    let resp = ui.add_sized(
                        vec2(edit_w, 28.0),
                        egui::TextEdit::singleline(&mut self.jam.chat_draft)
                            .id_salt((id_salt, "draft"))
                            .frame(egui::Frame::NONE)
                            .hint_text("Message room…"),
                    );
                    let enter = resp.lost_focus() && ui.input(|i| i.key_pressed(egui::Key::Enter));
                    let can_send = !self.jam.chat_draft.trim().is_empty();
                    let send_clicked = ui
                        .add_enabled(
                            can_send,
                            egui::Button::new(
                                RichText::new("Send")
                                    .size(12.0)
                                    .family(k::semibold())
                                    .color(if dark_glass {
                                        Color32::BLACK
                                    } else {
                                        k::pill_text()
                                    }),
                            )
                            .fill(if dark_glass {
                                Color32::WHITE
                            } else {
                                k::pill_fill()
                            })
                            .corner_radius(egui::CornerRadius::same(14))
                            .min_size(vec2(54.0, 26.0)),
                        )
                        .clicked();
                    if (send_clicked || enter) && can_send {
                        let text = std::mem::take(&mut self.jam.chat_draft);
                        self.jam.send(JamCmd::SendChat(text));
                        resp.request_focus();
                    }
                });
            });
    }

    pub(crate) fn player_jam_chat_drawer_ui(
        &mut self,
        ctx: &egui::Context,
        cv: Rect,
        hud_shown: bool,
        bot_top: f32,
    ) {
        if !self.in_player
            || !self.jam.snap.active
            || !self.jam.show_chat_drawer
            || self.show_player_jam_popup
            || self.locked
            || self.mini
        {
            return;
        }
        self.jam.unread_chat = 0;
        let drawer_w = 324.0_f32.min((cv.width() - 32.0).max(240.0));
        let top_y = cv.top() + if hud_shown { 72.0 } else { 16.0 };
        let bot_y = if hud_shown {
            (bot_top - 12.0).min(cv.bottom() - 112.0)
        } else {
            cv.bottom() - 20.0
        };
        let avail_h = (bot_y - top_y).max(140.0);
        let drawer_h = avail_h.min(480.0);
        let drawer_pos = pos2(
            cv.right() - drawer_w - 16.0,
            (bot_y - drawer_h).max(cv.top() + 8.0),
        );

        egui::Area::new(egui::Id::new("player-jam-chat-drawer"))
            .order(egui::Order::Foreground)
            .fixed_pos(drawer_pos)
            .show(ctx, |ui| {
                egui::Frame::new()
                    .fill(Color32::from_rgba_unmultiplied(15, 16, 20, 232))
                    .stroke(Stroke::new(
                        1.0,
                        Color32::from_rgba_unmultiplied(255, 255, 255, 28),
                    ))
                    .corner_radius(egui::CornerRadius::same(16))
                    .inner_margin(egui::Margin::same(12))
                    .show(ui, |ui| {
                        ui.set_width(drawer_w - 24.0);
                        ui.horizontal(|ui| {
                            ui.label(
                                RichText::new("Room Chat")
                                    .size(13.5)
                                    .family(k::semibold())
                                    .color(k::CINEMA_INK),
                            );
                            ui.label(
                                RichText::new(format!("· {}", self.jam.snap.participants.len()))
                                    .size(11.5)
                                    .color(k::CINEMA_INK2),
                            );
                            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                if k::icon_button(ui, Icon::Close, 24.0, false, "Close chat")
                                    .clicked()
                                {
                                    self.jam.show_chat_drawer = false;
                                }
                            });
                        });
                        ui.add_space(6.0);
                        self.jam_chat_panel_ui(ui, "player-drawer", drawer_h - 46.0, true);
                    });
            });
    }

    fn jam_chat_tab_ui(&mut self, ui: &mut Ui) {
        self.jam_chat_panel_ui(ui, "jam-tab", 410.0, false);
    }

    fn jam_queue_tab_ui(&mut self, ui: &mut Ui) {
        let snap = self.jam.snap.clone();
        if snap.is_host
            && k::chip(
                ui,
                if snap.queue_allow_members {
                    "Anyone can add"
                } else {
                    "Allowed only add"
                },
                snap.queue_allow_members,
            )
            .clicked()
        {
            self.jam
                .send(JamCmd::SetQueueAllowMembers(!snap.queue_allow_members));
        }
        ui.add_space(6.0);
        if snap.local_can_add_queue {
            ui.horizontal_wrapped(|ui| {
                ui.spacing_mut().item_spacing = vec2(6.0, 6.0);
                if k::pill_button(ui, Some(Icon::Folder), "Add video", true).clicked() {
                    if let Some(p) = rfd::FileDialog::new()
                        .add_filter("Video", &["mp4", "mkv", "mov", "webm", "avi"])
                        .pick_file()
                    {
                        let title = p
                            .file_stem()
                            .or_else(|| p.file_name())
                            .map(|s| s.to_string_lossy().to_string())
                            .unwrap_or_else(|| "Queued Video".into());
                        let item_id = format!(
                            "q-{}",
                            std::time::SystemTime::now()
                                .duration_since(std::time::UNIX_EPOCH)
                                .map(|d| d.as_millis())
                                .unwrap_or(0)
                        );
                        self.jam.send(JamCmd::AddQueueItem {
                            item_id,
                            path: Some(p),
                            title,
                            duration_ms: 0,
                            playback_mode: crate::jam::JamQueuePlaybackMode::MODE_A,
                        });
                    }
                }
                let qlink_w = (ui.available_width() - 100.0).clamp(110.0, 220.0);
                let q_resp = ui.add_sized(
                    vec2(qlink_w, 30.0),
                    egui::TextEdit::singleline(&mut self.jam.link_input)
                        .id_salt("jam-queue-link")
                        .hint_text("Or paste video link…"),
                );
                let has_link = crate::link_downloader::looks_like_http_url(&self.jam.link_input);
                let q_enter = q_resp.lost_focus() && ui.input(|i| i.key_pressed(egui::Key::Enter));
                if (k::chip_icon(ui, Icon::Link, "Add Link", has_link, k::text()).clicked()
                    || q_enter)
                    && has_link
                {
                    let url = crate::link_downloader::normalize_input_url(&self.jam.link_input)
                        .unwrap_or_else(|| self.jam.link_input.trim().to_string());
                    let title = format!(
                        "{} Video",
                        crate::link_downloader::classify_url(&url).label()
                    );
                    self.jam.send(JamCmd::AddQueueItem {
                        item_id: crate::jam::encode_queue_link_item_id(&url),
                        path: None,
                        title,
                        duration_ms: 0,
                        playback_mode: crate::jam::JamQueuePlaybackMode::MODE_A,
                    });
                    self.jam.link_input.clear();
                }
            });
        }
        ui.add_space(8.0);
        if snap.queue.is_empty() {
            ui.label(
                RichText::new("Queue is empty. Add videos or links and upvote what plays next.")
                    .size(12.0)
                    .color(k::text3()),
            );
            return;
        }
        for (idx, item) in snap.queue.iter().enumerate() {
            let voted = !snap.local_uid.is_empty() && item.voter_ids.contains(&snap.local_uid);
            let is_link = !item.external_url.trim().is_empty()
                || crate::jam::decode_queue_link_item_id(&item.item_id).is_some();
            k::bento_frame().show(ui, |ui| {
                ui.horizontal(|ui| {
                    ui.vertical(|ui| {
                        let prefix = if idx == 0 { "Up next · " } else { "" };
                        ui.label(
                            RichText::new(format!("{prefix}{}", item.title))
                                .size(13.5)
                                .color(k::text()),
                        );
                        let mode_lbl = if is_link {
                            "Web Link"
                        } else if item.playback_mode == crate::jam::JamQueuePlaybackMode::MODE_B {
                            "Host Stream"
                        } else {
                            "Local Copy"
                        };
                        ui.label(
                            RichText::new(format!("Added by {} · {mode_lbl}", item.added_by_name))
                                .size(11.0)
                                .color(k::text3()),
                        );
                    });
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        if k::chip(ui, &format!("▲ {}", item.voter_ids.len()), voted).clicked() {
                            self.jam.send(JamCmd::UpvoteQueueItem(item.item_id.clone()));
                        }
                    });
                });
                if snap.is_host || snap.local_can_add_queue {
                    ui.add_space(4.0);
                    ui.horizontal(|ui| {
                        if !is_link {
                            if k::chip(
                                ui,
                                "Local Copy",
                                item.playback_mode == crate::jam::JamQueuePlaybackMode::MODE_A,
                            )
                            .clicked()
                            {
                                self.jam.send(JamCmd::SetQueueItemMode {
                                    item_id: item.item_id.clone(),
                                    playback_mode: crate::jam::JamQueuePlaybackMode::MODE_A,
                                });
                            }
                            if k::chip(
                                ui,
                                "Host Stream",
                                item.playback_mode == crate::jam::JamQueuePlaybackMode::MODE_B,
                            )
                            .clicked()
                            {
                                self.jam.send(JamCmd::SetQueueItemMode {
                                    item_id: item.item_id.clone(),
                                    playback_mode: crate::jam::JamQueuePlaybackMode::MODE_B,
                                });
                            }
                        }
                        if snap.is_host
                            && idx == 0
                            && k::pill_button(ui, Some(Icon::Play), "Play", true).clicked()
                        {
                            self.jam
                                .send(JamCmd::AdvanceQueue(Some(item.playback_mode)));
                        }
                    });
                }
            });
            ui.add_space(6.0);
        }
    }

    fn jam_friends_tab_ui(&mut self, ui: &mut Ui) {
        let fid = self.jam.identity.friend_id();
        k::bento_frame().show(ui, |ui| {
            ui.horizontal(|ui| {
                ui.vertical(|ui| {
                    ui.label(
                        RichText::new("MY FRIEND ID")
                            .size(10.5)
                            .monospace()
                            .color(k::text3()),
                    );
                    ui.label(RichText::new(&fid).size(14.0).monospace().color(k::text()));
                });
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    if k::chip(ui, "Refresh Invites", false).clicked() {
                        self.jam.send(JamCmd::CheckPendingInvites);
                    }
                    if k::chip(
                        ui,
                        if self.jam.show_my_qr {
                            "Hide QR"
                        } else {
                            "My QR"
                        },
                        self.jam.show_my_qr,
                    )
                    .clicked()
                    {
                        self.jam.show_my_qr = !self.jam.show_my_qr;
                    }
                });
            });
            if self.jam.show_my_qr {
                ui.add_space(8.0);
                let qr = format!(
                    "gxplayer://verify#{}:{}",
                    self.jam.identity.ed_pub_hex, self.jam.identity.x_pub_hex
                );
                paint_qr_card(ui, &qr, 128.0);
            }
        });
        ui.add_space(8.0);

        if let Some(sel_id) = self.jam.selected_friend_id.clone() {
            if let Some(f) = self
                .jam
                .friends
                .iter()
                .find(|x| x.friend_id == sel_id)
                .cloned()
            {
                if k::chip_icon(ui, Icon::Back, "Friends", false, k::text()).clicked() {
                    self.jam.selected_friend_id = None;
                }
                ui.add_space(6.0);
                let safety = format_safety_number(&self.jam.identity.ed_pub_hex, &f.ed_pub_hex);
                k::bento_frame().show(ui, |ui| {
                    ui.label(
                        RichText::new(&f.display_name)
                            .size(15.0)
                            .family(k::semibold())
                            .color(k::text()),
                    );
                    ui.add_space(4.0);
                    let rename_id = ui.make_persistent_id(("friend-rename", &f.friend_id));
                    let mut draft = ui.ctx().data_mut(|d| {
                        d.get_temp::<String>(rename_id)
                            .unwrap_or_else(|| f.display_name.clone())
                    });
                    ui.horizontal(|ui| {
                        ui.add(
                            egui::TextEdit::singleline(&mut draft)
                                .desired_width(150.0)
                                .hint_text("Display name"),
                        );
                        ui.ctx()
                            .data_mut(|d| d.insert_temp(rename_id, draft.clone()));
                        if k::chip(ui, "Rename", false).clicked()
                            && !draft.trim().is_empty()
                            && draft.trim() != f.display_name
                        {
                            self.jam.rename_friend(&f.friend_id, &draft);
                        }
                    });
                    ui.add_space(4.0);
                    ui.label(
                        RichText::new("30-DIGIT SAFETY NUMBER")
                            .size(10.5)
                            .monospace()
                            .color(k::text3()),
                    );
                    ui.label(
                        RichText::new(safety)
                            .size(13.0)
                            .monospace()
                            .color(k::text()),
                    );
                    ui.add_space(8.0);
                    ui.horizontal(|ui| {
                        if k::chip(
                            ui,
                            if f.verified {
                                "Verified"
                            } else {
                                "Mark Verified"
                            },
                            f.verified,
                        )
                        .clicked()
                        {
                            self.jam.toggle_verified(&f.friend_id);
                        }
                        if k::chip(ui, if f.blocked { "Unblock" } else { "Block" }, false).clicked()
                        {
                            self.jam.toggle_blocked(&f.friend_id);
                        }
                        if k::chip(ui, "Remove", false).clicked() {
                            self.jam.remove_friend(&f.friend_id);
                            self.jam.selected_friend_id = None;
                        }
                    });
                    ui.add_space(10.0);
                    ui.label(
                        RichText::new("WATCHED TOGETHER")
                            .size(10.5)
                            .monospace()
                            .color(k::text3()),
                    );
                    let hist = self.jam.history_for_friend(&f.friend_id);
                    if hist.is_empty() {
                        ui.label(
                            RichText::new("No watch history yet.")
                                .size(12.0)
                                .color(k::text3()),
                        );
                    } else {
                        for h in hist.into_iter().take(6) {
                            ui.add_space(4.0);
                            ui.horizontal(|ui| {
                                ui.label(RichText::new(&h.video_title).size(12.5).color(k::text()));
                                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                    if !f.blocked
                                        && k::pill_button(ui, Some(Icon::Play), "Watch again", true)
                                            .clicked()
                                    {
                                        let p = if !h.video_path.is_empty()
                                            && std::path::Path::new(&h.video_path).is_file()
                                        {
                                            Some(std::path::PathBuf::from(&h.video_path))
                                        } else {
                                            rfd::FileDialog::new()
                                                .add_filter(
                                                    "Video",
                                                    &["mp4", "mkv", "mov", "webm", "avi"],
                                                )
                                                .pick_file()
                                        };
                                        if let Some(path) = p {
                                            self.open_path(&path);
                                            self.jam.active_tab = 0;
                                            self.jam.send(JamCmd::InviteFriend {
                                                friend: f.clone(),
                                                display_name: self.jam.display_name_input.clone(),
                                                video_path: Some(path),
                                                duration_ms: h.duration_ms.max(0),
                                                host_stream_enabled: self.s.jam_host_stream,
                                            });
                                        }
                                    }
                                });
                            });
                        }
                    }
                });
                return;
            }
        }

        if self.jam.friends.is_empty() {
            ui.label(
                RichText::new("Save a peer inside an active Jam session to invite them directly.")
                    .size(12.5)
                    .color(k::text2()),
            );
        } else {
            let friends = self.jam.friends.clone();
            for f in friends {
                k::bento_frame().show(ui, |ui| {
                    ui.horizontal(|ui| {
                        let now_epoch = std::time::SystemTime::now()
                            .duration_since(std::time::UNIX_EPOCH)
                            .map(|d| d.as_millis() as i64)
                            .unwrap_or(0);
                        if ui
                            .selectable_label(
                                false,
                                RichText::new(&f.display_name).size(13.5).color(k::text()),
                            )
                            .clicked()
                        {
                            self.jam.selected_friend_id = Some(f.friend_id.clone());
                        }
                        if !f.blocked && self.jam.is_friend_online(&f.friend_id, now_epoch) {
                            ui.label(RichText::new("• Online").size(11.0).color(k::sys_green()));
                        }
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            if !f.blocked
                                && k::pill_button(ui, Some(Icon::Play), "Jam", true).clicked()
                            {
                                let picked = self
                                    .current
                                    .as_ref()
                                    .filter(|c| !c.demo)
                                    .map(|c| std::path::PathBuf::from(&c.source))
                                    .or_else(|| {
                                        let p = rfd::FileDialog::new()
                                            .add_filter(
                                                "Video",
                                                &["mp4", "mkv", "mov", "webm", "avi"],
                                            )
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
                                    self.jam
                                        .send(JamCmd::SetPauseOnBuffer(self.s.jam_pause_on_buffer));
                                    self.jam.send(JamCmd::SetTightSync(self.s.jam_tight_sync));
                                    if self.in_player {
                                        self.jam.send(JamCmd::HostSyncInitial {
                                            pos_ms: (self.pos() * 1000.0) as i64,
                                            playing: self.playing,
                                            rate: self.effective_speed() as f32,
                                        });
                                        self.jam.send(JamCmd::EnterPlayer);
                                    }
                                    if self.s.jam_default_host_only {
                                        self.jam.send(JamCmd::SetControlMode(
                                            JamControlMode::HOST_ONLY,
                                        ));
                                    }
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
        let hud_pos = pos2(
            rect.left() + 18.0,
            rect.top() + if self.hud_visible { 72.0 } else { 18.0 },
        );

        if self.s.jam_show_hud_chip {
            let status_txt = if let Some(banner) = &self.jam.snap.status_banner {
                banner.clone()
            } else if self.jam.snap.is_host {
                let speed_tag = if (self.jam.snap.room_rate - 1.0).abs() > 0.03 {
                    format!(" · {:.2}×", self.jam.snap.room_rate)
                } else {
                    String::new()
                };
                let play_tag = if self.jam.snap.room_playing {
                    "Live"
                } else {
                    "Paused"
                };
                format!(
                    "{} · {}{}",
                    self.jam.snap.participants.len(),
                    play_tag,
                    speed_tag
                )
            } else if !self.jam.snap.clock_synced {
                format!("JAM · {} · Syncing", self.jam.snap.participants.len())
            } else {
                format!(
                    "JAM · {} · {:+}ms",
                    self.jam.snap.participants.len(),
                    self.jam.snap.drift_ms
                )
            };
            let host_pill_w = if self.jam.snap.is_host { 44.0 } else { 0.0 };
            let chip_w = (status_txt.len() as f32 * 6.8 + 44.0 + host_pill_w).clamp(160.0, 268.0);
            let chip_rect = Rect::from_min_size(hud_pos, vec2(chip_w, 30.0));
            let chip_resp = ui.interact(
                chip_rect,
                egui::Id::new("player-jam-hud-chip"),
                Sense::click(),
            );
            let p = ui.painter();
            let fill = if chip_resp.hovered() {
                Color32::from_rgba_unmultiplied(22, 22, 26, 228)
            } else {
                Color32::from_black_alpha(208)
            };
            p.rect_filled(chip_rect, 15.0, fill);
            let dot_color = if self.jam.snap.is_host
                || (self.jam.snap.clock_synced && self.jam.snap.drift_ms.abs() <= 80)
            {
                k::CINEMA_INK
            } else {
                k::CINEMA_INK2
            };
            p.circle_filled(
                pos2(chip_rect.left() + 14.0, chip_rect.center().y),
                4.0,
                dot_color,
            );
            let mut text_x = chip_rect.left() + 24.0;
            if self.jam.snap.is_host {
                let badge_rect = Rect::from_center_size(
                    pos2(text_x + 20.0, chip_rect.center().y),
                    vec2(40.0, 20.0),
                );
                p.rect_filled(badge_rect, 10.0, Color32::WHITE);
                p.text(
                    badge_rect.center(),
                    Align2::CENTER_CENTER,
                    "HOST",
                    FontId::monospace(10.5),
                    Color32::BLACK,
                );
                text_x = badge_rect.right() + 7.0;
            }
            p.text(
                pos2(text_x, chip_rect.center().y),
                Align2::LEFT_CENTER,
                status_txt,
                FontId::monospace(11.0),
                k::CINEMA_INK,
            );
            if chip_resp
                .on_hover_text("Open Watch Together popup (J)")
                .clicked()
            {
                self.show_player_jam_popup = !self.show_player_jam_popup;
            }
            if !self.jam.snap.is_host && self.jam.snap.drift_ms.abs() > 250 {
                let sync_rect =
                    Rect::from_min_size(pos2(chip_rect.right() + 6.0, hud_pos.y), vec2(56.0, 28.0));
                let sync_resp = ui.interact(
                    sync_rect,
                    egui::Id::new("player-jam-hud-resync"),
                    Sense::click(),
                );
                let sp = ui.painter();
                sp.rect_filled(
                    sync_rect,
                    14.0,
                    if sync_resp.hovered() {
                        Color32::WHITE
                    } else {
                        k::CINEMA_INK
                    },
                );
                sp.text(
                    sync_rect.center(),
                    Align2::CENTER_CENTER,
                    "Sync",
                    FontId::proportional(11.5),
                    Color32::BLACK,
                );
                if sync_resp
                    .on_hover_text("Re-sync playback with host")
                    .clicked()
                {
                    self.jam.send(JamCmd::ForceResync);
                }
            }
        }
        // Clean HUD action pills: Chat drawer toggle (with unread count) + React strip
        if self.hud_visible || self.jam.unread_chat > 0 {
            let row_y = if self.s.jam_show_hud_chip {
                hud_pos.y + 38.0
            } else {
                hud_pos.y
            };
            let chat_lbl = if self.jam.unread_chat > 0 {
                format!("Chat · {}", self.jam.unread_chat)
            } else if self.jam.show_chat_drawer {
                "Chat Open".to_string()
            } else {
                "Chat".to_string()
            };
            let chat_w = if self.jam.unread_chat > 0 { 86.0 } else { 70.0 };
            let chat_rect = Rect::from_min_size(pos2(hud_pos.x, row_y), vec2(chat_w, 28.0));
            let chat_resp = ui.interact(
                chat_rect,
                egui::Id::new("player-jam-hud-chat"),
                Sense::click(),
            );
            let cp = ui.painter();
            cp.rect_filled(
                chat_rect,
                14.0,
                if self.jam.show_chat_drawer {
                    Color32::WHITE
                } else {
                    Color32::from_black_alpha(208)
                },
            );
            cp.text(
                chat_rect.center(),
                Align2::CENTER_CENTER,
                chat_lbl,
                FontId::proportional(11.5),
                if self.jam.show_chat_drawer {
                    Color32::BLACK
                } else {
                    k::CINEMA_INK
                },
            );
            if chat_resp.on_hover_text("Toggle Room Chat drawer").clicked() {
                self.jam.show_chat_drawer = !self.jam.show_chat_drawer;
                if self.jam.show_chat_drawer {
                    self.jam.unread_chat = 0;
                    self.show_player_jam_popup = false;
                }
            }
        }

        let p = ui.painter();
        // Top-right overlapping 28 px participant avatars with 6 px green/orange/red sync dots.
        if !self.jam.snap.participants.is_empty() {
            let av_sz = crate::gx_tokens::size::JAM_AVATAR;
            let overlap = crate::gx_tokens::size::AVATAR_OVERLAP;
            let step_x = (av_sz - overlap).max(16.0);
            let shown: Vec<_> = self.jam.snap.participants.iter().take(6).collect();
            let top_y = rect.top() + if self.hud_visible { 72.0 } else { 18.0 } + av_sz * 0.5;
            let right_edge = rect.right() - 18.0 - av_sz * 0.5;
            for (idx, part) in shown.iter().rev().enumerate() {
                let cx = right_edge - (idx as f32) * step_x;
                let center = pos2(cx, top_y);
                p.circle_filled(center, av_sz * 0.5, k::cinema_sidebar());
                p.circle_stroke(center, av_sz * 0.5, Stroke::new(1.5, Color32::BLACK));
                let initial: String = part
                    .display_name
                    .trim()
                    .chars()
                    .next()
                    .map(|c| c.to_ascii_uppercase().to_string())
                    .unwrap_or_else(|| "?".into());
                p.text(
                    center,
                    Align2::CENTER_CENTER,
                    initial,
                    FontId::new(12.0, k::semibold()),
                    k::CINEMA_INK,
                );
                let dot_col = if part.is_buffering {
                    k::sys_red()
                } else if !self.jam.snap.is_host
                    && (!self.jam.snap.clock_synced || self.jam.snap.drift_ms.abs() > 80)
                {
                    k::sys_orange()
                } else {
                    k::sys_green()
                };
                let dot_center = center + vec2(av_sz * 0.34, av_sz * 0.34);
                p.circle_filled(dot_center, crate::gx_tokens::size::SYNC_DOT * 0.5, dot_col);
            }
        }

        // Bottom-left fading chat bubbles; clicking toggles the in-player Chat drawer.
        if !self.jam.chat.is_empty() && !self.jam.show_chat_drawer {
            let chat_top = rect.bottom() - if self.hud_visible { 148.0 } else { 32.0 };
            let mut y = chat_top;
            let latest: Vec<_> = self.jam.chat.iter().rev().take(3).collect();
            for (idx, msg) in latest.into_iter().enumerate() {
                let text = format!("{}: {}", msg.sender_name, msg.text);
                let galley = ui.painter().layout(
                    text,
                    FontId::proportional(12.5),
                    k::CINEMA_INK,
                    (rect.width() * 0.36).clamp(160.0, 320.0),
                );
                let bubble_sz = galley.size() + vec2(18.0, 10.0);
                y -= bubble_sz.y;
                let bubble_r = Rect::from_min_size(pos2(rect.left() + 18.0, y), bubble_sz);
                let resp = ui.interact(
                    bubble_r,
                    egui::Id::new(("player-jam-chat-bubble", idx)),
                    Sense::click(),
                );
                let bg = k::cinema_glass_color();
                ui.painter()
                    .rect_filled(bubble_r, crate::gx_tokens::radius::CARD, bg);
                ui.painter()
                    .galley(bubble_r.min + vec2(9.0, 5.0), galley, k::CINEMA_INK);
                if resp.on_hover_text("Open Room Chat").clicked() {
                    self.jam.show_chat_drawer = true;
                    self.jam.unread_chat = 0;
                }
                y -= 6.0;
            }
        }

        let p = ui.painter();
        if let Some(wait) = &self.jam.snap.waiting_for {
            let wait_x = if self.s.jam_show_hud_chip {
                if !self.jam.snap.is_host && self.jam.snap.drift_ms.abs() > 250 {
                    hud_pos.x + 266.0
                } else {
                    hud_pos.x + 242.0
                }
            } else {
                hud_pos.x
            };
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
                let alpha = if t < 0.7 {
                    230
                } else {
                    ((1.0 - t) / 0.3 * 230.0) as u8
                };
                let rise = if self.s.reduce_motion { 0.0 } else { t * 90.0 };
                let rx = rect.right() - 120.0 - ((i % 3) as f32 * 44.0);
                let ry = rect.bottom() - 120.0 - rise;
                let pill = Rect::from_center_size(pos2(rx, ry), vec2(84.0, 28.0));
                p.rect_filled(
                    pill,
                    14.0,
                    Color32::from_rgba_unmultiplied(14, 14, 17, alpha),
                );
                p.text(
                    pill.center(),
                    Align2::CENTER_CENTER,
                    format!(
                        "{} {}",
                        r.symbol,
                        r.sender_name.chars().take(8).collect::<String>()
                    ),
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

        ui.label(
            RichText::new("IDENTITY & APPEARANCE")
                .size(11.0)
                .monospace()
                .color(k::text3()),
        );
        ui.add_space(6.0);
        k::bento_frame().show(ui, |ui| {
            ui.label(
                RichText::new("Encrypted Display Name")
                    .size(13.0)
                    .family(k::semibold())
                    .color(k::text()),
            );
            ui.add_space(4.0);
            if k::text_input_box(
                ui,
                &mut self.jam.display_name_input,
                "Your name in Jam rooms",
                w - 4.0,
            )
            .changed()
            {
                self.s.jam_display_name = self.jam.display_name_input.clone();
                save = true;
            }
            ui.add_space(10.0);
            k::bento_divider(ui);
            ui.add_space(8.0);
            ui.horizontal(|ui| {
                ui.vertical(|ui| {
                    ui.label(
                        RichText::new("MY FRIEND ID")
                            .size(10.5)
                            .monospace()
                            .color(k::text3()),
                    );
                    ui.label(RichText::new(&fid).size(13.5).monospace().color(k::text()));
                });
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    if k::chip(
                        ui,
                        if self.jam.show_my_qr {
                            "Hide QR"
                        } else {
                            "My QR"
                        },
                        self.jam.show_my_qr,
                    )
                    .clicked()
                    {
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
                let qr = format!(
                    "gxplayer://verify#{}:{}",
                    self.jam.identity.ed_pub_hex, self.jam.identity.x_pub_hex
                );
                paint_qr_card(ui, &qr, 128.0);
            }
        });

        ui.add_space(12.0);
        ui.label(
            RichText::new("NETWORK & STREAMING")
                .size(11.0)
                .monospace()
                .color(k::text3()),
        );
        ui.add_space(6.0);
        k::bento_frame().show(ui, |ui| {
            save |= k::switch(ui, &mut self.s.jam_relay_only, "Hide My IP (Relay Only)").changed();
            ui.label(
                RichText::new(if self.s.jam_relay_only {
                    "Traffic is routed exclusively through encrypted relay servers so peers never see your IP address."
                } else {
                    "Uses fast Direct LAN TCP & STUN-punched UDP P2P between phones and laptops, with encrypted relay fallback."
                })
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
        ui.label(
            RichText::new("SYNC & PLAYBACK BEHAVIOR")
                .size(11.0)
                .monospace()
                .color(k::text3()),
        );
        ui.add_space(6.0);
        k::bento_frame().show(ui, |ui| {
            let pause_buf_changed = k::switch(ui, &mut self.s.jam_pause_on_buffer, "Auto-Pause Room When Someone Buffers").changed();
            if pause_buf_changed {
                self.jam.send(JamCmd::SetPauseOnBuffer(self.s.jam_pause_on_buffer));
                save = true;
            }
            ui.label(
                RichText::new("Pauses everyone cleanly if any device stalls over 0.5s, then resumes together. Turn off on spotty Wi-Fi to keep watching smoothly.")
                    .size(12.0)
                    .color(k::text2()),
            );
            ui.add_space(8.0);
            k::bento_divider(ui);
            ui.add_space(8.0);
            let tight_changed = k::switch(ui, &mut self.s.jam_tight_sync, "Strict Sync Tolerance (<55 ms)").changed();
            if tight_changed {
                self.jam.send(JamCmd::SetTightSync(self.s.jam_tight_sync));
                save = true;
            }
            ui.label(
                RichText::new("Default Balanced mode tolerates up to 90 ms jitter for smoother audio. Turn on Strict mode for tight same-room watching.")
                    .size(12.0)
                    .color(k::text2()),
            );
        });

        ui.add_space(12.0);
        ui.label(
            RichText::new("ROOM CONTROLS & PLAYER OVERLAYS")
                .size(11.0)
                .monospace()
                .color(k::text3()),
        );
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
            ui.add_space(4.0);
            k::bento_divider(ui);
            ui.add_space(4.0);
            if k::switch(ui, &mut self.s.jam_presence_enabled, "Share Online Presence to Friends").changed() {
                self.jam.send(JamCmd::SetPresenceEnabled(self.s.jam_presence_enabled));
                save = true;
            }
            ui.label(
                RichText::new("Sends an encrypted heartbeat every 60 s through friend mailboxes while GX Player is open.")
                    .size(12.0)
                    .color(k::text2()),
            );
        });

        if !self.jam.friends.is_empty() {
            ui.add_space(12.0);
            ui.label(
                RichText::new("SAVED FRIENDS")
                    .size(11.0)
                    .monospace()
                    .color(k::text3()),
            );
            ui.add_space(6.0);
            let friends = self.jam.friends.clone();
            k::bento_frame().show(ui, |ui| {
                ui.horizontal(|ui| {
                    ui.label(
                        RichText::new(format!(
                            "{} verified friend(s) stored locally",
                            friends.len()
                        ))
                        .size(12.5)
                        .color(k::text2()),
                    );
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

    pub(crate) fn home_watch_together_workspace(
        &mut self,
        ui: &mut Ui,
        content_w: f32,
        has_rail: bool,
    ) {
        let configured = DesktopJamController::is_configured();
        let bottom_pad = if has_rail { 24.0 } else { 84.0 };
        let w = content_w.min(1040.0);
        let pad_x = ((content_w - w) * 0.5).max(0.0);
        let mut save = false;

        egui::ScrollArea::vertical()
            .id_salt("home-watch-together-scroll")
            .auto_shrink([false, false])
            .show(ui, |ui| {
                ui.set_width(content_w);
                ui.add_space(14.0);
                ui.horizontal(|ui| {
                    if k::pill_button(ui, Some(Icon::Back), "Library", false).clicked() {
                        self.switch_home_view(HomeViewTab::Explorer);
                    }
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        ui.spacing_mut().item_spacing.x = 6.0;
                        if configured
                            && k::pill_button(ui, Some(Icon::Groups), "Open Popup", false).clicked()
                        {
                            self.show_home_jam_sheet = !self.show_home_jam_sheet;
                        }
                        if self.jam.snap.active
                            && k::pill_button(ui, Some(Icon::Play), "Open Player", true).clicked()
                        {
                            self.jam.send(JamCmd::EnterPlayer);
                            self.in_player = true;
                        }
                    });
                });
                ui.add_space(10.0);

                ui.horizontal(|ui| {
                    if pad_x > 0.5 {
                        ui.add_space(pad_x);
                    }
                    ui.vertical(|ui| {
                        ui.set_width(w);
                        ui.label(
                            RichText::new("Together")
                                .size(crate::gx_tokens::typography::LARGE_TITLE.size)
                                .family(k::semibold())
                                .color(k::text()),
                        );
                        ui.label(
                            RichText::new("Encrypted sync & room preferences.")
                                .size(crate::gx_tokens::typography::FOOTNOTE.size)
                                .color(k::text2()),
                        );
                        ui.add_space(crate::gx_tokens::spacing::S12);

                        let snap = self.jam.snap.clone();
                        k::bento_frame().show(ui, |ui| {
                            ui.horizontal(|ui| {
                                let (tile_r, _) =
                                    ui.allocate_exact_size(vec2(42.0, 42.0), Sense::hover());
                                k::paint_icon_tile(
                                    ui.painter(),
                                    tile_r,
                                    crate::gx_tokens::radius::CHIP,
                                    Icon::Groups,
                                    k::text(),
                                );
                                ui.add_space(6.0);
                                ui.vertical(|ui| {
                                    let status_title = if snap.active {
                                        format!(
                                            "Live Room · {} · {} participant(s)",
                                            snap.formatted_code,
                                            snap.participants.len()
                                        )
                                    } else {
                                        "Ready to host or join a watch party".to_string()
                                    };
                                    let status_sub = if snap.active {
                                        format!(
                                            "{}  ·  Drift {} ms  ·  RTT {} ms",
                                            snap.connection_label, snap.drift_ms, snap.rtt_ms
                                        )
                                    } else if configured {
                                        "End-to-End Encrypted · Up to 8 viewers".to_string()
                                    } else {
                                        "Supabase relay credentials not configured in this build"
                                            .to_string()
                                    };
                                    ui.label(
                                        RichText::new(status_title)
                                            .size(crate::gx_tokens::typography::HEADLINE.size)
                                            .family(k::semibold())
                                            .color(k::text()),
                                    );
                                    ui.label(
                                        RichText::new(status_sub)
                                            .size(crate::gx_tokens::typography::FOOTNOTE.size)
                                            .color(k::text2()),
                                    );
                                });
                            });
                            if configured && !snap.active {
                                ui.add_space(crate::gx_tokens::spacing::S12);
                                let cta_w = ui.available_width();
                                let start_resp = ui.add_sized(
                                    vec2(cta_w, 44.0),
                                    egui::Button::new(
                                        RichText::new("Start watch party")
                                            .size(crate::gx_tokens::typography::HEADLINE.size)
                                            .family(k::semibold())
                                            .color(k::pill_text()),
                                    )
                                    .fill(k::pill_fill())
                                    .stroke(Stroke::NONE)
                                    .corner_radius(crate::gx_tokens::radius::CARD),
                                );
                                k::paint_focus_ring(
                                    ui,
                                    &start_resp,
                                    crate::gx_tokens::radius::CARD,
                                );
                                if start_resp.clicked() {
                                    if let Some(p) = rfd::FileDialog::new()
                                        .add_filter("Video", &["mp4", "mkv", "mov", "webm", "avi"])
                                        .pick_file()
                                    {
                                        self.open_path(&p);
                                        self.start_jam_host_for_path(Some(p));
                                    }
                                }
                                ui.add_space(crate::gx_tokens::spacing::S8);
                                let join_resp = ui.add_sized(
                                    vec2(cta_w, 44.0),
                                    egui::Button::new(
                                        RichText::new("Join with code")
                                            .size(crate::gx_tokens::typography::HEADLINE.size)
                                            .family(k::semibold())
                                            .color(k::text()),
                                    )
                                    .fill(k::card_hi())
                                    .stroke(Stroke::new(1.0, k::border()))
                                    .corner_radius(crate::gx_tokens::radius::CARD),
                                );
                                k::paint_focus_ring(ui, &join_resp, crate::gx_tokens::radius::CARD);
                                if join_resp.clicked() {
                                    self.jam.active_tab = 0;
                                    ui.ctx().data_mut(|d| {
                                        d.insert_temp(
                                            egui::Id::new("jam-idle-join-expanded"),
                                            true,
                                        );
                                    });
                                }
                                ui.add_space(crate::gx_tokens::spacing::S8);
                                if k::chip(
                                    ui,
                                    "Scan QR code",
                                    self.jam.show_my_qr && self.jam.active_tab == 2,
                                )
                                .clicked()
                                {
                                    self.jam.active_tab = 2;
                                    self.jam.show_my_qr = !self.jam.show_my_qr;
                                }
                            }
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
        ui.label(
            RichText::new("ROOM, CHAT & FRIENDS")
                .size(11.0)
                .monospace()
                .color(k::text3()),
        );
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
            let queue_lbl = if self.jam.snap.queue.is_empty() {
                "Queue".to_string()
            } else {
                format!("Queue ({})", self.jam.snap.queue.len())
            };
            if let Some(next_tab) = k::segmented_tabs_with_icons(
                ui,
                egui::Id::new("page-jam-tabs"),
                self.jam.active_tab,
                &[
                    (0_usize, Icon::Link, "Session"),
                    (1_usize, Icon::Sparkles, chat_lbl.as_str()),
                    (3_usize, Icon::Play, queue_lbl.as_str()),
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

#[cfg(test)]
mod tests {
    use super::*;
    use crate::app::PlayerApp;
    use eframe::egui;

    fn collect_texts(shapes: &[eframe::epaint::ClippedShape], out: &mut Vec<String>) {
        for cs in shapes {
            collect_shape_texts(&cs.shape, out);
        }
    }

    fn collect_shape_texts(shape: &egui::Shape, out: &mut Vec<String>) {
        match shape {
            egui::Shape::Text(t) => out.push(t.galley.text().to_string()),
            egui::Shape::Vec(v) => {
                for s in v {
                    collect_shape_texts(s, out);
                }
            }
            _ => {}
        }
    }

    #[test]
    fn jam_chat_grouping_watch_link_and_clean_panel_render() {
        let ctx = egui::Context::default();
        let mut app = PlayerApp::new_for_test(&ctx);
        app.jam.snap.active = true;
        app.jam.snap.is_host = true;
        app.jam.snap.can_change_video = true;
        app.jam.snap.local_can_add_queue = true;
        app.jam.snap.phase = JamPhaseView::InSession;
        app.jam.snap.video_title = "Live Stream".into();
        app.jam.snap.active_link_url = Some("https://youtu.be/ls-YUemzov8".into());
        app.jam.snap.active_link_platform = Some("YouTube".into());
        app.jam.chat.push(crate::jam::JamChatItem {
            id: "1".into(),
            sender_id: "peer-1".into(),
            sender_name: "Aria".into(),
            text: "Hey, check this out".into(),
            is_local: false,
            sent_at_ms: 60_000,
        });
        app.jam.chat.push(crate::jam::JamChatItem {
            id: "2".into(),
            sender_id: "peer-1".into(),
            sender_name: "Aria".into(),
            text: "https://youtu.be/ls-YUemzov8".into(),
            is_local: false,
            sent_at_ms: 65_000,
        });
        app.jam.chat.push(crate::jam::JamChatItem {
            id: "3".into(),
            sender_id: "local".into(),
            sender_name: "Host".into(),
            text: "Opening now".into(),
            is_local: true,
            sent_at_ms: 70_000,
        });
        app.jam.show_chat_drawer = true;
        app.in_player = true;

        // 1. Verify Session tab renders link card & omits removed bloat
        app.jam.active_tab = 0;
        let mut out_session = ctx.run_ui(
            egui::RawInput {
                screen_rect: Some(egui::Rect::from_min_size(
                    egui::Pos2::ZERO,
                    egui::vec2(1280.0, 820.0),
                )),
                ..Default::default()
            },
            |ui| {
                app.jam_inspector_ui(ui);
            },
        );
        out_session.textures_delta.clear();
        let mut texts = Vec::new();
        collect_texts(&out_session.shapes, &mut texts);
        assert!(texts.iter().any(|t| t.contains("SWITCH TO LINK")));
        assert!(texts.iter().any(|t| t.contains("YouTube")));
        assert!(!texts.iter().any(|t| t.contains("VOICE CHAT")));
        assert!(!texts.iter().any(|t| t.contains("Draw on pause")));
        assert!(!texts.iter().any(|t| t.contains("SCHEDULE WATCH PARTY")));

        // 2. Verify in-player chat drawer renders grouped messages & inline "Watch Link" pill
        let mut out_drawer = ctx.run_ui(
            egui::RawInput {
                screen_rect: Some(egui::Rect::from_min_size(
                    egui::Pos2::ZERO,
                    egui::vec2(1280.0, 820.0),
                )),
                ..Default::default()
            },
            |ui| {
                app.player_jam_chat_drawer_ui(
                    ui.ctx(),
                    egui::Rect::from_min_size(egui::Pos2::ZERO, egui::vec2(1280.0, 820.0)),
                    true,
                    700.0,
                );
            },
        );
        out_drawer.textures_delta.clear();
        let mut out_drawer = ctx.run_ui(
            egui::RawInput {
                screen_rect: Some(egui::Rect::from_min_size(
                    egui::Pos2::ZERO,
                    egui::vec2(1280.0, 820.0),
                )),
                ..Default::default()
            },
            |ui| {
                app.player_jam_chat_drawer_ui(
                    ui.ctx(),
                    egui::Rect::from_min_size(egui::Pos2::ZERO, egui::vec2(1280.0, 820.0)),
                    true,
                    700.0,
                );
            },
        );
        out_drawer.textures_delta.clear();
        let mut drawer_texts = Vec::new();
        collect_texts(&out_drawer.shapes, &mut drawer_texts);
        assert!(
            drawer_texts.iter().any(|t| t == "Room Chat"),
            "drawer_texts={drawer_texts:?}"
        );
        assert!(
            drawer_texts.iter().any(|t| t == "Aria"),
            "drawer_texts={drawer_texts:?}"
        );
        assert!(
            drawer_texts.iter().any(|t| t == "Watch Link"),
            "drawer_texts={drawer_texts:?}"
        );
        assert!(
            drawer_texts.iter().any(|t| t.contains("00:01")),
            "drawer_texts={drawer_texts:?}"
        );
    }
}
