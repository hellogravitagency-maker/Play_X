//! Monochrome GRAVIT × Apple UI for GX Jam on Desktop (`gx-player`).

use crate::app::{PlayerApp, Sheet};
use crate::jam::{
    format_safety_number, DesktopJamController, FileMatchResult, FriendSaveStatus, JamCmd, JamControlMode,
    JamPhaseView, MAX_PARTICIPANTS,
};
use crate::ui_kit::{self as k, Icon};
use eframe::egui::{self, pos2, vec2, Align, Align2, Color32, FontId, Layout, Rect, RichText, Sense, Stroke, Ui};
use qrcode::{EcLevel, QrCode};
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
    pub(crate) fn home_jam_card(&mut self, ui: &mut Ui) {
        if !DesktopJamController::is_configured() {
            return;
        }
        k::bento_frame().show(ui, |ui| {
            ui.horizontal(|ui| {
                ui.vertical(|ui| {
                    ui.label(RichText::new("GX JAM  ·  E2EE WATCH TOGETHER").size(10.0).monospace().color(k::text3()));
                    ui.add_space(2.0);
                    ui.label(RichText::new("Watch local videos in sync").size(15.0).family(k::semibold()).color(k::text()));
                });
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    ui.spacing_mut().item_spacing.x = 6.0;
                    if k::pill_button(ui, None, "Friends", false).clicked() {
                        self.jam.active_tab = 2;
                        self.jam.send(JamCmd::CheckPendingInvites);
                        self.show_home_jam_sheet = true;
                    }
                    if k::pill_button(ui, None, "Join", false).clicked() {
                        self.jam.active_tab = 0;
                        self.show_home_jam_sheet = true;
                    }
                    if k::pill_button(ui, Some(Icon::Play), "Start Jam", true).clicked() {
                        self.jam.active_tab = 0;
                        if let Some(cur) = &self.current {
                            let path = if cur.demo { None } else { Some(std::path::PathBuf::from(&cur.source)) };
                            let dur = (self.duration() * 1000.0) as i64;
                            self.jam.send(JamCmd::StartHost {
                                display_name: self.jam.display_name_input.clone(),
                                video_path: path,
                                duration_ms: dur,
                                relay_only: self.s.jam_relay_only,
                                host_stream_enabled: self.s.jam_host_stream,
                            });
                        } else if let Some(p) = rfd::FileDialog::new()
                            .add_filter("Video", &["mp4", "mkv", "mov", "webm", "avi"])
                            .pick_file()
                        {
                            self.open_path(&p);
                            self.jam.send(JamCmd::StartHost {
                                display_name: self.jam.display_name_input.clone(),
                                video_path: Some(p),
                                duration_ms: 0,
                                relay_only: self.s.jam_relay_only,
                                host_stream_enabled: self.s.jam_host_stream,
                            });
                        }
                        self.show_home_jam_sheet = true;
                    }
                });
            });
        });

        if let Some(inv) = self.jam.pending_invite.clone() {
            ui.add_space(8.0);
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
        if !self.show_home_jam_sheet {
            return;
        }
        egui::Window::new("GX Jam")
            .collapsible(false)
            .resizable(false)
            .anchor(Align2::CENTER_CENTER, vec2(0.0, 0.0))
            .fixed_size(vec2(430.0, 560.0))
            .frame(
                egui::Frame::new()
                    .fill(k::card())
                    .stroke(Stroke::new(1.0_f32, k::border()))
                    .corner_radius(20.0)
                    .inner_margin(egui::Margin::same(18)),
            )
            .show(ctx, |ui| {
                ui.horizontal(|ui| {
                    ui.label(RichText::new("GX JAM  ·  E2EE").size(11.0).monospace().color(k::text3()));
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        if k::chip(ui, "Close", false).clicked() {
                            self.show_home_jam_sheet = false;
                        }
                    });
                });
                ui.add_space(6.0);
                egui::ScrollArea::vertical().show(ui, |ui| {
                    self.jam_panel_contents(ui);
                });
            });
    }

    pub(crate) fn jam_inspector_ui(&mut self, ui: &mut Ui) {
        ui.horizontal(|ui| {
            ui.spacing_mut().item_spacing.x = 6.0;
            for (idx, label) in [(0, "Session"), (1, "Chat"), (2, "Friends")] {
                let text = if idx == 1 && self.jam.unread_chat > 0 {
                    format!("Chat ({})", self.jam.unread_chat)
                } else {
                    label.to_string()
                };
                if k::chip(ui, &text, self.jam.active_tab == idx).clicked() {
                    self.jam.active_tab = idx;
                    if idx == 1 {
                        self.jam.unread_chat = 0;
                    } else if idx == 2 {
                        self.jam.send(JamCmd::CheckPendingInvites);
                    }
                }
            }
        });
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
                ui.label(RichText::new("DISPLAY NAME (ENCRYPTED)").size(10.0).monospace().color(k::text3()));
                ui.add(egui::TextEdit::singleline(&mut self.jam.display_name_input).desired_width(f32::INFINITY));
                ui.add_space(8.0);
                ui.label(RichText::new("JOIN BY 12-CHARACTER CODE").size(10.0).monospace().color(k::text3()));
                ui.add(
                    egui::TextEdit::singleline(&mut self.jam.join_code_input)
                        .hint_text("4821-K7P2-QM9X")
                        .desired_width(f32::INFINITY),
                );
                ui.add_space(8.0);
                ui.horizontal(|ui| {
                    ui.checkbox(&mut self.s.jam_relay_only, "Hide my IP (relay only)");
                    if ui.checkbox(&mut self.s.jam_host_stream, "Mode B: Host-Stream").changed() {
                        self.s.save();
                    }
                });
                ui.add_space(10.0);
                ui.horizontal(|ui| {
                    if k::pill_button(ui, Some(Icon::Play), "Join Jam", true).clicked() {
                        self.jam.send(JamCmd::JoinCode {
                            raw_code: self.jam.join_code_input.clone(),
                            display_name: self.jam.display_name_input.clone(),
                            relay_only: self.s.jam_relay_only,
                        });
                    }
                    if k::pill_button(ui, None, "Start Hosting", false).clicked() {
                        if let Some(cur) = &self.current {
                            let path = if cur.demo { None } else { Some(std::path::PathBuf::from(&cur.source)) };
                            self.jam.send(JamCmd::StartHost {
                                display_name: self.jam.display_name_input.clone(),
                                video_path: path,
                                duration_ms: (self.duration() * 1000.0) as i64,
                                relay_only: self.s.jam_relay_only,
                                host_stream_enabled: self.s.jam_host_stream,
                            });
                        } else if let Some(p) = rfd::FileDialog::new()
                            .add_filter("Video", &["mp4", "mkv", "mov", "webm", "avi"])
                            .pick_file()
                        {
                            self.open_path(&p);
                            self.jam.send(JamCmd::StartHost {
                                display_name: self.jam.display_name_input.clone(),
                                video_path: Some(p),
                                duration_ms: 0,
                                relay_only: self.s.jam_relay_only,
                                host_stream_enabled: self.s.jam_host_stream,
                            });
                        }
                    }
                });
            }
            JamPhaseView::Creating | JamPhaseView::Connecting => {
                k::bento_frame().show(ui, |ui| {
                    ui.label(RichText::new("Setting up end-to-end encrypted session…").size(13.5).color(k::text()));
                    ui.add_space(8.0);
                    if k::pill_button(ui, None, "Cancel", false).clicked() {
                        self.jam.send(JamCmd::Leave);
                    }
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
                                } else if p.file_matched {
                                    "Synced"
                                } else {
                                    "Checking"
                                };
                                ui.label(RichText::new(st).size(10.5).monospace().color(k::text3()));
                            });
                        });
                    }
                });

                ui.add_space(8.0);
                ui.horizontal(|ui| {
                    if matches!(snap.phase, JamPhaseView::HostingLobby) {
                        if k::pill_button(ui, Some(Icon::Play), "Open Player", true).clicked() {
                            self.jam.send(JamCmd::EnterPlayer);
                            self.show_home_jam_sheet = false;
                            self.in_player = true;
                            self.sheet = Some(Sheet::Jam);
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
                    if self.s.jam_host_stream {
                        if let Some(meta) = &snap.remote_stream_meta {
                            ui.add_space(6.0);
                            if k::pill_button(
                                ui,
                                Some(Icon::Play),
                                &format!("Stream from Host (Mode B · {:.1} MB)", meta.file_size_bytes as f64 / (1024.0 * 1024.0)),
                                false,
                            )
                            .clicked()
                            {
                                self.jam.send(JamCmd::StartModeBStream);
                            }
                            if snap.stream_progress_bytes > 0 {
                                ui.label(
                                    RichText::new(format!(
                                        "Buffering E2EE stream: {:.1} / {:.1} MB",
                                        snap.stream_progress_bytes as f64 / (1024.0 * 1024.0),
                                        meta.file_size_bytes as f64 / (1024.0 * 1024.0)
                                    ))
                                    .size(11.0)
                                    .monospace()
                                    .color(k::text2()),
                                );
                            }
                        }
                    }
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
                        self.in_player = true;
                        self.sheet = Some(Sheet::Jam);
                    }
                    if k::pill_button(ui, None, "Pick Another File", false).clicked() {
                        if let Some(p) = rfd::FileDialog::new().pick_file() {
                            self.open_path(&p);
                            self.jam.send(JamCmd::SelectGuestVideo { path: p, duration_ms: 0 });
                        }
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
                                let path = self
                                    .current
                                    .as_ref()
                                    .filter(|c| !c.demo)
                                    .map(|c| std::path::PathBuf::from(&c.source));
                                self.jam.send(JamCmd::InviteFriend {
                                    friend: f.clone(),
                                    display_name: self.jam.display_name_input.clone(),
                                    video_path: path,
                                    duration_ms: (self.duration() * 1000.0) as i64,
                                    host_stream_enabled: self.s.jam_host_stream,
                                });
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
        let p = ui.painter();

        // Top-left monochrome Jam HUD chip
        let hud_pos = pos2(rect.left() + 18.0, rect.top() + if self.hud_visible { 72.0 } else { 18.0 });
        let chip_rect = Rect::from_min_size(hud_pos, vec2(170.0, 28.0));
        p.rect_filled(chip_rect, 14.0, Color32::from_black_alpha(200));
        p.rect_stroke(chip_rect, 14.0, Stroke::new(0.8_f32, Color32::from_white_alpha(56)), egui::StrokeKind::Inside);
        let dot_color = if self.jam.snap.is_host || self.jam.snap.drift_ms.abs() <= 80 {
            k::CINEMA_INK
        } else {
            Color32::from_white_alpha(130)
        };
        p.circle_filled(pos2(chip_rect.left() + 14.0, chip_rect.center().y), 4.0, dot_color);
        p.text(
            pos2(chip_rect.left() + 26.0, chip_rect.center().y),
            Align2::LEFT_CENTER,
            format!("JAM · {}  |  {}ms", self.jam.snap.participants.len(), self.jam.snap.drift_ms),
            FontId::monospace(10.5),
            k::CINEMA_INK,
        );

        if let Some(wait) = &self.jam.snap.waiting_for {
            let wait_rect = Rect::from_min_size(pos2(chip_rect.right() + 8.0, hud_pos.y), vec2(160.0, 28.0));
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
