//! Desktop Player Settings Inspector (Playback, Audio, Subtitles, Queue, Jam).

use crate::app::{committed, Aspect, PlayerApp, Sheet, VideoTune};
use crate::jam::DesktopJamController;
use crate::mechanics as m;
use crate::media;
use crate::player::PlayerEngine;
use crate::settings::{LoopMode, ThemeMode};
use crate::ui_kit::{self as k, Icon};
use eframe::egui::{
    self, pos2, vec2, Align, Color32, FontId, Id, Layout, Rect, RichText, Sense, Stroke, Ui, Vec2,
};
use std::path::Path;
use std::sync::mpsc;
use std::time::{Duration, Instant};

fn grouped_card<R>(ui: &mut Ui, add_contents: impl FnOnce(&mut Ui) -> R) -> R {
    ui.vertical(|ui| {
        let inner_w = ui.available_width().max(120.0);
        ui.set_width(inner_w);
        ui.spacing_mut().item_spacing.y = 7.0;
        let out = add_contents(ui);
        ui.add_space(6.0);
        k::echo_hairline(ui, 0.0);
        out
    })
    .inner
}

/// Borderless Echo inline option label (zero button box at rest; subtle Echo Indigo tint when selected).
fn inline_opt(ui: &mut Ui, label: &str, width: f32, selected: bool) -> egui::Response {
    let h = 28.0;
    let w = width.max(36.0);
    let (rect, resp) = ui.allocate_exact_size(vec2(w, h), Sense::click());
    let hover = k::spring_bool(
        ui.ctx(),
        resp.id.with("ihov"),
        resp.hovered(),
        0.14,
        1.0,
        false,
    );
    let p = ui.painter();
    if selected {
        p.rect_filled(rect, 99.0, k::accent_fill());
    } else if hover > 0.04 {
        p.rect_filled(rect, 99.0, k::card_hi().gamma_multiply(hover * 0.65));
    }
    let col = if selected {
        k::accent()
    } else if resp.hovered() {
        k::text()
    } else {
        k::text2()
    };
    let font = if selected {
        FontId::new(12.5, k::semibold())
    } else {
        FontId::proportional(12.5)
    };
    let g = p.layout_no_wrap(label.to_string(), font, col);
    p.galley(rect.center() - g.size() * 0.5, g, col);
    k::paint_focus_ring(ui, &resp, h * 0.5);
    resp
}

/// Clean borderless inline action link (no button slab / card border).
fn inline_action(ui: &mut Ui, label: &str, tint: Color32) -> egui::Response {
    let w = ui.available_width().max(80.0);
    let (rect, resp) = ui.allocate_exact_size(vec2(w, 30.0), Sense::click());
    if resp.hovered() {
        ui.painter()
            .rect_filled(rect, 8.0, k::card_hi().gamma_multiply(0.55));
    }
    let g = ui
        .painter()
        .layout_no_wrap(label.to_string(), FontId::new(12.5, k::semibold()), tint);
    ui.painter().galley(
        pos2(rect.left() + 2.0, rect.center().y - g.size().y * 0.5),
        g,
        tint,
    );
    resp
}

fn col_width(ui: &Ui, cols: usize, gap: f32) -> f32 {
    let w = ui.available_width().max(120.0);
    ((w - gap * (cols.saturating_sub(1) as f32)) / cols.max(1) as f32).max(36.0)
}

fn prop_row(ui: &mut Ui, key: &str, value: &str) {
    let w = ui.available_width().max(120.0);
    let key_w = 88.0_f32.min(w * 0.36);
    let val_w = (w - key_w - 8.0).max(40.0);
    ui.horizontal(|ui| {
        ui.spacing_mut().item_spacing.x = 8.0;
        ui.allocate_ui_with_layout(vec2(key_w, 18.0), Layout::left_to_right(Align::Min), |ui| {
            ui.label(RichText::new(key).size(12.0).color(k::text2()));
        });
        ui.allocate_ui_with_layout(vec2(val_w, 18.0), Layout::left_to_right(Align::Min), |ui| {
            ui.set_max_width(val_w);
            let resp = ui.add(
                egui::Label::new(RichText::new(value).size(12.0).monospace().color(k::text()))
                    .wrap(),
            );
            if value.len() > 28 {
                resp.on_hover_text(value);
            }
        });
    });
}

fn subhead(ui: &mut Ui, text: &str) {
    ui.label(
        RichText::new(text)
            .size(12.0)
            .family(k::semibold())
            .color(k::text2()),
    );
}

impl PlayerApp {
    pub(crate) fn inspector_ui(&mut self, ui: &mut Ui, sheet: Sheet, max_h: f32, docked: bool) {
        let content = |this: &mut Self, ui: &mut Ui, inner_w: f32| {
            let w = inner_w.max(180.0);
            ui.set_width(w);
            ui.horizontal(|ui| {
                ui.label(
                    RichText::new("Player Settings")
                        .size(16.0)
                        .family(k::semibold())
                        .color(k::text()),
                );
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    ui.spacing_mut().item_spacing.x = 4.0;
                    if k::icon_button(ui, Icon::Close, 28.0, false, "Close settings").clicked() {
                        this.sheet = None;
                    }
                    let theme_icon = if k::is_dark() { Icon::Sun } else { Icon::Moon };
                    let theme_tip = if k::is_dark() {
                        "Switch to White theme"
                    } else {
                        "Switch to Black theme"
                    };
                    if k::icon_button(ui, theme_icon, 28.0, false, theme_tip).clicked() {
                        this.s.theme_mode = if k::is_dark() {
                            ThemeMode::White
                        } else {
                            ThemeMode::Dark
                        };
                        this.s.save();
                    }
                });
            });
            ui.add_space(8.0);
            let jam_active = this.jam.snap.active && DesktopJamController::is_configured();
            let tabs: &[(Sheet, Icon, &str)] = if jam_active {
                &[
                    (Sheet::Play, Icon::Play, "Play"),
                    (Sheet::Audio, Icon::Eq, "Audio"),
                    (Sheet::Subtitles, Icon::Subs, "Subs"),
                    (Sheet::More, Icon::List, "Queue"),
                    (Sheet::Jam, Icon::Groups, "Jam"),
                ]
            } else {
                &[
                    (Sheet::Play, Icon::Play, "Playback"),
                    (Sheet::Audio, Icon::Eq, "Audio"),
                    (Sheet::Subtitles, Icon::Subs, "Subtitles"),
                    (Sheet::More, Icon::List, "Queue"),
                ]
            };
            // Clean borderless underline inspector tabs (no pill-box tray)
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = 0.0;
                let cell_w = (w / tabs.len().max(1) as f32).max(44.0);
                for (tab_sheet, tab_icon, tab_label) in tabs {
                    let active = *tab_sheet == sheet;
                    let (rect, resp) = ui.allocate_exact_size(vec2(cell_w, 38.0), Sense::click());
                    let fg = if active {
                        k::accent()
                    } else if resp.hovered() {
                        k::text()
                    } else {
                        k::text2()
                    };
                    let p = ui.painter();
                    k::paint_icon(
                        p,
                        *tab_icon,
                        Rect::from_center_size(
                            pos2(rect.center().x, rect.top() + 10.0),
                            vec2(13.0, 13.0),
                        ),
                        fg,
                    );
                    let font = if active {
                        FontId::new(11.0, k::semibold())
                    } else {
                        FontId::proportional(11.0)
                    };
                    let g = p.layout_no_wrap((*tab_label).to_string(), font, fg);
                    p.galley(
                        pos2(rect.center().x - g.size().x * 0.5, rect.top() + 19.0),
                        g,
                        fg,
                    );
                    if active {
                        let bar = Rect::from_min_size(
                            pos2(rect.left() + cell_w * 0.2, rect.bottom() - 2.0),
                            vec2(cell_w * 0.6, 2.0),
                        );
                        p.rect_filled(bar, 1.0, k::accent());
                    }
                    if resp.clicked() {
                        this.sheet = Some(*tab_sheet);
                    }
                }
            });
            let div_r = Rect::from_min_size(ui.cursor().min, vec2(w, 0.75));
            ui.painter().rect_filled(div_r, 0.0, k::border_subtle());
            ui.advance_cursor_after_rect(div_r);
            ui.add_space(10.0);

            let scroll_h = if docked {
                ui.available_height().max(96.0)
            } else {
                ui.available_height()
                    .min((max_h - 116.0).max(96.0))
                    .max(96.0)
            };
            let mut scroll = egui::ScrollArea::vertical()
                .id_salt("sheet-scroll")
                .max_height(scroll_h)
                .hscroll(false)
                .auto_shrink([false, !docked]);
            if this.shoot_inspector_scroll_bottom && sheet == Sheet::More {
                scroll = scroll.vertical_scroll_offset(780.0);
            }
            scroll.show(ui, |ui| {
                let body_w = (w - 8.0).max(160.0);
                ui.set_width(body_w);
                match sheet {
                    Sheet::Play => this.play_sheet(ui),
                    Sheet::Audio => this.audio_sheet(ui),
                    Sheet::Subtitles => this.subtitle_sheet(ui),
                    Sheet::More => this.more_sheet(ui),
                    Sheet::Jam => this.jam_inspector_ui(ui),
                }
                ui.add_space(6.0);
            });
        };

        if docked {
            // Keep logical content width steady during slide animation while Panel clip_rect crops smoothly.
            let target_w = if ui.available_width() < 280.0 {
                336.0
            } else {
                ui.available_width()
            };
            content(self, ui, target_w);
        } else {
            let float_w = (ui.ctx().content_rect().width() - 28.0).clamp(240.0, 352.0);
            k::sheet_frame().show(ui, |ui| {
                content(self, ui, (float_w - 32.0).max(200.0));
            });
        }
        self.last_activity = Instant::now();
    }

    fn play_sheet(&mut self, ui: &mut Ui) {
        let mut save = false;
        let gap = 6.0;

        k::section(ui, "SPEED");
        grouped_card(ui, |ui| {
            ui.horizontal(|ui| {
                ui.label(RichText::new("Playback speed").size(13.5).color(k::text()));
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    ui.label(
                        RichText::new(format!("{:.2}×", self.speed))
                            .size(13.0)
                            .monospace()
                            .family(k::semibold())
                            .color(k::text()),
                    );
                });
            });
            let mut sp = self.speed;
            let sw = ui.available_width();
            let r = k::gravit_slider(
                ui,
                Id::new("insp-speed"),
                &mut sp,
                m::SPEED_MIN..=m::SPEED_MAX,
                m::SPEED_STEP,
                sw,
            );
            if r.changed() {
                self.set_speed(sp, false);
            }
            if committed(&r) {
                self.apply_rate(true);
            }
            let w3 = col_width(ui, 3, gap);
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = gap;
                if inline_opt(ui, "− 0.05", w3, false).clicked() {
                    self.set_speed(self.speed - m::SPEED_STEP, true);
                }
                if inline_opt(ui, "1.0×", w3, (self.speed - 1.0).abs() < 1e-6).clicked() {
                    self.set_speed(1.0, true);
                }
                if inline_opt(ui, "+ 0.05", w3, false).clicked() {
                    self.set_speed(self.speed + m::SPEED_STEP, true);
                }
            });
            for chunk in [0.5, 0.75, 1.0, 1.25, 1.5, 2.0].chunks(3) {
                ui.horizontal(|ui| {
                    ui.spacing_mut().item_spacing.x = gap;
                    for &v in chunk {
                        if inline_opt(ui, &format!("{v}×"), w3, (self.speed - v).abs() < 1e-6)
                            .clicked()
                        {
                            self.set_speed(v, true);
                        }
                    }
                });
            }
        });

        k::section(ui, "SCREEN & PICTURE");
        grouped_card(ui, |ui| {
            let mut commit = false;
            subhead(ui, "Aspect ratio");
            let w3 = col_width(ui, 3, gap);
            for chunk in Aspect::ALL.chunks(3) {
                ui.horizontal(|ui| {
                    ui.spacing_mut().item_spacing.x = gap;
                    for &a in chunk {
                        if inline_opt(ui, a.label(), w3, self.aspect == a).clicked() {
                            self.aspect = a;
                            self.pan = Vec2::ZERO;
                        }
                    }
                });
            }

            let mut zm = self.zoom as f64;
            let zm_lbl = format!("{:.0}%", zm * 100.0);
            if k::gravit_slider_row(
                ui,
                Id::new("insp-zoom"),
                "Zoom",
                &zm_lbl,
                &mut zm,
                m::ZOOM_MIN as f64..=m::ZOOM_MAX as f64,
                0.05,
            )
            .changed()
            {
                self.zoom = m::clamp_zoom(zm as f32);
            }
            if (self.zoom - 1.0).abs() > 0.02
                && inline_action(ui, "Reset zoom (100%)", k::accent()).clicked()
            {
                self.zoom = 1.0;
                self.pan = Vec2::ZERO;
            }

            subhead(ui, "Transform");
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = gap;
                let rot_lbl = if self.tune.rotate == 0 {
                    "Rotate".to_string()
                } else {
                    format!("{}°", self.tune.rotate)
                };
                if inline_opt(ui, "Mirror", w3, self.tune.mirror).clicked() {
                    self.tune.mirror = !self.tune.mirror;
                    commit = true;
                }
                if inline_opt(ui, "Flip", w3, self.tune.flip).clicked() {
                    self.tune.flip = !self.tune.flip;
                    commit = true;
                }
                if inline_opt(ui, &rot_lbl, w3, self.tune.rotate != 0).clicked() {
                    self.tune.rotate = (self.tune.rotate + 90) % 360;
                    commit = true;
                }
            });

            commit |= k::switch(ui, &mut self.tune.deinterlace, "Deinterlace").changed();
            if k::switch(ui, &mut self.video_off, "Audio-only mode").changed() {
                if self.using_mpv() && !self.is_demo() {
                    let off = self.video_off;
                    if let Some(mpv) = &mut self.mpv {
                        let _ = mpv.set_video_enabled(!off);
                    }
                } else {
                    let p = self.pos();
                    self.restart_at(p);
                }
            }

            egui::CollapsingHeader::new(
                RichText::new("Picture adjustments")
                    .size(13.0)
                    .family(k::semibold())
                    .color(k::text()),
            )
            .default_open(false)
            .show(ui, |ui| {
                let before_video = (self.s.sharpen, self.s.denoise, self.s.hq_scaling);
                k::switch(ui, &mut self.s.hq_scaling, "High-quality scaling");
                k::switch(ui, &mut self.s.sharpen, "Sharpen detail");
                k::switch(ui, &mut self.s.denoise, "Denoise grain");
                if before_video != (self.s.sharpen, self.s.denoise, self.s.hq_scaling) {
                    commit = true;
                    save = true;
                }

                let mut br = self.tune.brightness as f64;
                let br_r = k::gravit_slider_row(
                    ui,
                    Id::new("insp-br"),
                    "Brightness",
                    &format!("{:+.2}", br),
                    &mut br,
                    -0.4..=0.4,
                    0.02,
                );
                if br_r.changed() {
                    self.tune.brightness = br as f32;
                }
                commit |= committed(&br_r);

                let mut ct = self.tune.contrast as f64;
                let ct_r = k::gravit_slider_row(
                    ui,
                    Id::new("insp-ct"),
                    "Contrast",
                    &format!("{:.2}", ct),
                    &mut ct,
                    0.5..=2.0,
                    0.05,
                );
                if ct_r.changed() {
                    self.tune.contrast = ct as f32;
                }
                commit |= committed(&ct_r);

                let mut st = self.tune.saturation as f64;
                let st_r = k::gravit_slider_row(
                    ui,
                    Id::new("insp-st"),
                    "Saturation",
                    &format!("{:.2}", st),
                    &mut st,
                    0.0..=3.0,
                    0.05,
                );
                if st_r.changed() {
                    self.tune.saturation = st as f32;
                }
                commit |= committed(&st_r);

                let mut gm = self.tune.gamma as f64;
                let gm_r = k::gravit_slider_row(
                    ui,
                    Id::new("insp-gm"),
                    "Gamma",
                    &format!("{:.2}", gm),
                    &mut gm,
                    0.5..=2.0,
                    0.05,
                );
                if gm_r.changed() {
                    self.tune.gamma = gm as f32;
                }
                commit |= committed(&gm_r);

                if inline_action(ui, "Reset picture", k::accent()).clicked() {
                    self.tune = VideoTune::default();
                    commit = true;
                }
            });

            if commit && !self.is_demo() {
                if self.using_mpv() {
                    self.apply_live_video_transform();
                } else {
                    let p = self.pos();
                    self.restart_at(p);
                }
            }
            if commit && self.is_demo() {
                self.toast("Picture filters apply to local/stream files".into());
            }
        });

        k::section(ui, "VIEW & SLEEP");
        grouped_card(ui, |ui| {
            save |= k::switch(ui, &mut self.s.ambient_light, "Ambient background glow").changed();
            save |= k::switch_colored(
                ui,
                &mut self.s.night_filter_enabled,
                "Night eye-comfort filter",
                Some(Icon::Sun),
                k::text(),
            )
            .changed();
            if self.s.night_filter_enabled {
                let mut strength_pct = (self.s.night_filter_strength * 100.0).round() as f64;
                let lbl = format!("{strength_pct:.0}%");
                if k::gravit_slider_row(
                    ui,
                    Id::new("insp-night-warmth"),
                    "Warmth",
                    &lbl,
                    &mut strength_pct,
                    5.0..=65.0,
                    1.0,
                )
                .changed()
                {
                    self.s.night_filter_strength = (strength_pct as f32 / 100.0).clamp(0.05, 0.65);
                    save = true;
                }
            }
            save |= k::switch_colored(
                ui,
                &mut self.s.show_remaining_time,
                "Show remaining time (−MM:SS)",
                Some(Icon::Clock),
                k::text(),
            )
            .changed();

            subhead(ui, "Sleep timer");
            let w4 = col_width(ui, 4, gap);
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = gap;
                for mins in [0u32, 15, 30, 60] {
                    let label = if mins == 0 {
                        "Off".to_string()
                    } else {
                        format!("{mins}m")
                    };
                    if inline_opt(ui, &label, w4, self.sleep_minutes == mins).clicked() {
                        self.sleep_minutes = mins;
                        self.sleep_finish_pending = false;
                        self.sleep_until = (mins > 0)
                            .then(|| Instant::now() + Duration::from_secs(mins as u64 * 60));
                    }
                }
            });
            save |= k::switch(
                ui,
                &mut self.s.sleep_finish_current,
                "Finish current video before pausing",
            )
            .changed();
            if self.sleep_finish_pending {
                ui.label(
                    RichText::new("Will pause when the current video finishes")
                        .size(11.5)
                        .color(k::text2()),
                );
            } else if let Some(t) = self.sleep_until {
                let left = t.saturating_duration_since(Instant::now()).as_secs_f64();
                ui.label(
                    RichText::new(format!("Pausing in {}", k::fmt_time(left)))
                        .size(11.5)
                        .color(k::text2()),
                );
            }
        });

        ui.add_space(6.0);
        egui::CollapsingHeader::new(
            RichText::new("Decoder & Controls")
                .size(13.5)
                .family(k::semibold())
                .color(k::text()),
        )
        .default_open(false)
        .show(ui, |ui| {
            save |= self.playback_advanced_ui(ui);
        });

        if save {
            self.s.save();
        }
    }

    fn playback_advanced_ui(&mut self, ui: &mut Ui) -> bool {
        let mut save = false;
        let gap: f32 = 6.0;

        grouped_card(ui, |ui| {
            subhead(ui, "Decoder");
            let w2 = col_width(ui, 2, gap);
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = gap;
                for (hw, name) in [(false, "Software (SW)"), (true, "Hardware (HW)")] {
                    if inline_opt(ui, name, w2, self.s.hw_decode == hw).clicked()
                        && self.s.hw_decode != hw
                    {
                        self.s.hw_decode = hw;
                        let p = self.pos();
                        self.restart_at(p);
                        save = true;
                    }
                }
            });
            let mut use_legacy = self.s.legacy_engine;
            if k::switch(ui, &mut use_legacy, "Use legacy FFmpeg engine").changed() {
                let ctx = ui.ctx().clone();
                self.set_legacy_engine(&ctx, use_legacy);
                save = true;
            }
            let mut idx = self.s.auto_hide_index as f64;
            let hide_lbl = format!(
                "{:.1} s",
                m::auto_hide_ms(self.s.auto_hide_index) as f64 / 1000.0
            );
            if k::gravit_slider_row(
                ui,
                Id::new("insp-autohide"),
                "Auto-hide HUD",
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

            subhead(ui, "A-B loop & frame step");
            let w3 = col_width(ui, 3, gap);
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = gap;
                let a_lbl = match self.ab.0 {
                    Some(a) => format!("A: {}", k::fmt_time(a)),
                    None => "Set A".to_string(),
                };
                let b_lbl = match self.ab.1 {
                    Some(b) => format!("B: {}", k::fmt_time(b)),
                    None => "Set B".to_string(),
                };
                if inline_opt(ui, &a_lbl, w3, self.ab.0.is_some()).clicked() {
                    self.ab.0 = Some(self.pos());
                    if let (Some(a), Some(b)) = self.ab {
                        if b <= a {
                            self.ab.1 = None;
                        }
                    }
                }
                if inline_opt(ui, &b_lbl, w3, self.ab.1.is_some()).clicked() {
                    let p = self.pos();
                    if self.ab.0.is_none() {
                        self.ab.0 = Some(p);
                    } else {
                        self.ab.1 = Some(p);
                        if let (Some(a), Some(b)) = self.ab {
                            if b <= a {
                                self.ab = (Some(b), Some(a));
                            }
                        }
                    }
                }
                if inline_opt(ui, "Clear", w3, false).clicked() {
                    self.ab = (None, None);
                }
            });
            let w4 = col_width(ui, 4, gap);
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = gap;
                if inline_opt(ui, "−1f", w4, false)
                    .on_hover_text("Previous frame (,)")
                    .clicked()
                {
                    self.frame_step(ui.ctx(), false);
                }
                if inline_opt(ui, "+1f", w4, false)
                    .on_hover_text("Next frame (.)")
                    .clicked()
                {
                    self.frame_step(ui.ctx(), true);
                }
                if inline_opt(ui, "Snap", w4, false)
                    .on_hover_text("Save frame (S)")
                    .clicked()
                {
                    self.snapshot(ui.ctx());
                }
                if inline_opt(ui, if self.mini { "Full" } else { "Mini" }, w4, self.mini).clicked()
                {
                    self.toggle_mini(ui.ctx());
                }
            });

            subhead(ui, "Touch & pointer gestures");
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
            if inline_action(ui, "Restore default gestures", k::accent()).clicked() {
                self.s.gestures = m::DEFAULT_GESTURES;
                save = true;
            }

            subhead(ui, "Shortcuts");
            prop_row(ui, "Play / Pause", "Space · K");
            prop_row(ui, "Seek ±5s / ±10s", "← / → · J / L");
            prop_row(ui, "Volume / Mute", "↑ / ↓ · M");
            prop_row(ui, "Speed / Step", "[ ] · , .");
            prop_row(ui, "Fullscreen / Subs", "F · C");
        });

        save
    }

    fn audio_sheet(&mut self, ui: &mut Ui) {
        let gap = 6.0;
        k::section(ui, "VOLUME & TRACK");
        grouped_card(ui, |ui| {
            let mut v = self.s.volume_pct as f64;
            let vol_lbl = if v > 100.0 {
                format!("{v:.0}% Boost")
            } else {
                format!("{v:.0}%")
            };
            ui.horizontal(|ui| {
                ui.label(RichText::new("Volume").size(13.5).color(k::text()));
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    ui.label(
                        RichText::new(&vol_lbl)
                            .size(12.5)
                            .monospace()
                            .family(k::semibold())
                            .color(k::text()),
                    );
                });
            });
            let r = k::gravit_slider(
                ui,
                Id::new("insp-vol"),
                &mut v,
                0.0..=m::VOLUME_MAX_PERCENT as f64,
                1.0,
                ui.available_width(),
            );
            if r.changed() {
                self.set_volume(v as f32);
            }
            if committed(&r) {
                self.s.save();
            }
            let mut muted = self.muted;
            if k::switch_colored(ui, &mut muted, "Mute audio", Some(Icon::Mute), k::text())
                .changed()
            {
                self.toggle_mute();
            }
        });

        let tracks = self.info().map(|i| i.audio.clone()).unwrap_or_default();
        if tracks.len() > 1 {
            k::section(ui, "AUDIO TRACK");
            grouped_card(ui, |ui| {
                for (i, t) in tracks.iter().enumerate() {
                    if k::selectable_row(ui, &t.label(i), None, self.audio_track == i).clicked()
                        && self.audio_track != i
                    {
                        self.audio_track = i;
                        self.restart_audio();
                    }
                }
            });
        }

        k::section(ui, "EQUALIZER");
        let mut restart = false;
        grouped_card(ui, |ui| {
            if k::switch_colored(
                ui,
                &mut self.s.eq_enabled,
                "5-band equalizer",
                Some(Icon::Eq),
                k::text(),
            )
            .changed()
            {
                restart = true;
            }
            ui.horizontal_wrapped(|ui| {
                ui.spacing_mut().item_spacing = vec2(6.0, 4.0);
                for (name, gains) in m::EQ_PRESETS {
                    if inline_opt(ui, name, 68.0, self.s.eq_preset == name).clicked() {
                        self.s.eq_preset = name.to_string();
                        self.s.eq_gains = gains;
                        self.s.eq_enabled = true;
                        restart = true;
                    }
                }
            });
            ui.add_space(4.0);
            let cw = ui.available_width().max(140.0);
            let (curve_rect, _) = ui.allocate_exact_size(vec2(cw, 72.0), Sense::hover());
            let cp = ui.painter();
            cp.rect_filled(curve_rect, 10.0, k::bg());
            let mut curve_pts = Vec::with_capacity(5);
            let mut norms = [0.5_f32; 5];
            for (i, slot) in norms.iter_mut().enumerate() {
                let norm = ((self.s.eq_gains[i] + m::EQ_RANGE_DB) / (2.0 * m::EQ_RANGE_DB))
                    .clamp(0.0, 1.0);
                let smooth = k::spring_f32(
                    ui.ctx(),
                    Id::new(("eq-curve", i)),
                    norm,
                    0.22,
                    1.0,
                    self.s.reduce_motion,
                );
                *slot = smooth;
                let x = curve_rect.left() + 24.0 + (curve_rect.width() - 48.0) * (i as f32 / 4.0);
                let y = curve_rect.bottom() - 12.0 - (curve_rect.height() - 24.0) * smooth;
                curve_pts.push(pos2(x, y));
            }
            let bar_count = 20;
            let bar_step = (curve_rect.width() - 20.0) / (bar_count as f32);
            for b in 0..bar_count {
                let t = b as f32 / (bar_count - 1).max(1) as f32;
                let bp = t * 4.0;
                let lo = (bp.floor() as usize).min(4);
                let hi = (lo + 1).min(4);
                let frac = bp - lo as f32;
                let g = norms[lo] * (1.0 - frac) + norms[hi] * frac;
                let bh = (curve_rect.height() - 14.0) * (0.14 + g * 0.72);
                let bx = curve_rect.left() + 10.0 + b as f32 * bar_step + bar_step * 0.25;
                let br = Rect::from_min_size(
                    pos2(bx, curve_rect.bottom() - 4.0 - bh),
                    vec2((bar_step * 0.48).max(2.2), bh),
                );
                let bar_col = if self.s.eq_enabled {
                    k::text().gamma_multiply(0.18)
                } else {
                    k::text3().gamma_multiply(0.12)
                };
                cp.rect_filled(br, 1.5, bar_col);
            }
            let col = if self.s.eq_enabled {
                k::text()
            } else {
                k::text3()
            };
            cp.add(egui::Shape::line(
                curve_pts.clone(),
                Stroke::new(2.2_f32, col),
            ));
            for pt in curve_pts {
                cp.circle_filled(pt, 5.5, col.gamma_multiply(0.20));
                cp.circle_filled(pt, 4.0, col);
                cp.circle_filled(pt, 1.8, k::bg());
            }
            ui.add_space(6.0);
            let band_gap: f32 = 4.0;
            let band_w = ((cw - band_gap * 4.0) / 5.0).floor().max(24.0);
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = band_gap;
                for (i, hz) in m::EQ_BANDS_HZ.iter().enumerate() {
                    let b_col = if self.s.eq_enabled {
                        k::text()
                    } else {
                        k::text3()
                    };
                    ui.vertical(|ui| {
                        ui.set_width(band_w);
                        ui.vertical_centered(|ui| {
                            ui.label(
                                RichText::new(format!("{:+.0}dB", self.s.eq_gains[i]))
                                    .size(10.5)
                                    .monospace()
                                    .color(b_col),
                            );
                            let r = k::gravit_eq_vertical_slider_colored(
                                ui,
                                Id::new(("eq-band-slider", i)),
                                &mut self.s.eq_gains[i],
                                -m::EQ_RANGE_DB..=m::EQ_RANGE_DB,
                                0.5,
                                88.0,
                                b_col,
                            );
                            if r.changed() {
                                self.s.eq_preset = "Custom".into();
                            }
                            if committed(&r) {
                                self.s.eq_enabled = true;
                                restart = true;
                            }
                            let label = if *hz >= 1000.0 {
                                format!("{:.1}k", hz / 1000.0)
                            } else {
                                format!("{hz:.0}")
                            };
                            ui.label(
                                RichText::new(label)
                                    .size(10.5)
                                    .monospace()
                                    .color(k::text3()),
                            );
                        });
                    });
                }
            });
        });

        k::section(ui, "ACOUSTIC & SYNC");
        grouped_card(ui, |ui| {
            let mut bass = (self.s.bass_boost * 100.0) as f64;
            let bass_lbl = format!("{bass:.0}%");
            let r = k::gravit_slider_row(
                ui,
                Id::new("insp-bass"),
                "Bass boost",
                &bass_lbl,
                &mut bass,
                0.0..=100.0,
                1.0,
            );
            if r.changed() {
                self.s.bass_boost = (bass as f32) / 100.0;
            }
            if committed(&r) {
                restart = true;
            }
            if k::switch_colored(
                ui,
                &mut self.s.night_mode,
                "Night mode (compression)",
                Some(Icon::Moon),
                k::text(),
            )
            .changed()
            {
                restart = true;
            }
            if k::switch_colored(
                ui,
                &mut self.s.dialogue_boost,
                "Dialogue presence boost",
                Some(Icon::Volume),
                k::text(),
            )
            .changed()
            {
                restart = true;
            }
            if k::switch_colored(
                ui,
                &mut self.s.spatial_audio,
                "Spatial soundstage",
                Some(Icon::Headphones),
                k::text(),
            )
            .changed()
            {
                restart = true;
            }
            if k::switch_colored(
                ui,
                &mut self.s.normalize_audio,
                "Loudness normalization",
                Some(Icon::Eq),
                k::text(),
            )
            .changed()
            {
                restart = true;
            }
            if k::switch(ui, &mut self.s.audio_fade_in, "Fade sound in on start").changed() {
                self.s.save();
            }

            subhead(ui, "Channel routing");
            let w3 = col_width(ui, 3, gap);
            let is_stereo = !self.s.mono_audio && !self.s.reverse_stereo;
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = gap;
                if inline_opt(ui, "Stereo", w3, is_stereo).clicked() {
                    self.s.mono_audio = false;
                    self.s.reverse_stereo = false;
                    restart = true;
                }
                if inline_opt(ui, "Mono", w3, self.s.mono_audio).clicked() {
                    self.s.mono_audio = true;
                    self.s.reverse_stereo = false;
                    restart = true;
                }
                if inline_opt(
                    ui,
                    "Rev L/R",
                    w3,
                    !self.s.mono_audio && self.s.reverse_stereo,
                )
                .clicked()
                {
                    self.s.mono_audio = false;
                    self.s.reverse_stereo = true;
                    restart = true;
                }
            });

            subhead(ui, "Reverb environment");
            ui.horizontal_wrapped(|ui| {
                ui.spacing_mut().item_spacing = vec2(6.0, 4.0);
                for (idx, name) in m::REVERB_PRESETS.iter().enumerate() {
                    if inline_opt(ui, name, 68.0, self.s.reverb_preset as usize == idx).clicked() {
                        self.s.reverb_preset = idx as u8;
                        restart = true;
                    }
                }
            });

            subhead(
                ui,
                &format!("Audio sync ({:+.0} ms)", self.audio_delay * 1000.0),
            );
            let w4 = col_width(ui, 4, gap);
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = gap;
                if inline_opt(ui, "−50 ms", w4, false).clicked() {
                    self.audio_delay -= 0.05;
                    restart = true;
                }
                if inline_opt(ui, "−10 ms", w4, false).clicked() {
                    self.audio_delay -= 0.01;
                    restart = true;
                }
                if inline_opt(ui, "+10 ms", w4, false).clicked() {
                    self.audio_delay += 0.01;
                    restart = true;
                }
                if inline_opt(ui, "+50 ms", w4, false).clicked() {
                    self.audio_delay += 0.05;
                    restart = true;
                }
            });
            if self.audio_delay.abs() > 0.001
                && inline_action(ui, "Reset audio sync (0 ms)", k::accent()).clicked()
            {
                self.audio_delay = 0.0;
                restart = true;
            }

            subhead(ui, "External audio track");
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = gap;
                let w2 = col_width(ui, 2, gap);
                if inline_opt(ui, "Load audio file…", w2, false).clicked() {
                    if let Some(p) = rfd::FileDialog::new()
                        .add_filter("Audio", media::AUDIO_EXTS)
                        .pick_file()
                    {
                        self.external_audio = Some(p.to_string_lossy().to_string());
                        restart = true;
                    }
                }
                if self.external_audio.is_some()
                    && inline_opt(ui, "Use embedded", w2, false).clicked()
                {
                    self.external_audio = None;
                    restart = true;
                }
            });
        });

        if restart {
            self.s.save();
            self.restart_audio();
        }
        if self.is_demo() {
            ui.add_space(4.0);
            ui.label(
                RichText::new("Reference Reel has no audio track; open a video to audition DSP.")
                    .size(11.5)
                    .color(k::text3()),
            );
        }
    }

    fn subtitle_sheet(&mut self, ui: &mut Ui) {
        let gap = 6.0;

        k::section(ui, "SUBTITLES");
        grouped_card(ui, |ui| {
            if k::switch_colored(
                ui,
                &mut self.subs_visible,
                "Show subtitles",
                Some(Icon::Subs),
                k::text(),
            )
            .changed()
            {
                self.apply_live_subtitle_config();
            }
            let name = if self.subs.is_empty() {
                "No subtitle file loaded".to_string()
            } else {
                format!("{} ({} lines)", self.sub_name, self.subs.len())
            };
            ui.add(egui::Label::new(RichText::new(name).size(12.0).color(k::text2())).truncate());
            let w2 = col_width(ui, 2, gap);
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = gap;
                if inline_opt(
                    ui,
                    "Load file…",
                    if !self.subs.is_empty() {
                        w2
                    } else {
                        ui.available_width()
                    },
                    false,
                )
                .clicked()
                {
                    if let Some(p) = rfd::FileDialog::new()
                        .add_filter("Subtitles", media::SUB_EXTS)
                        .pick_file()
                    {
                        self.load_subtitle_file(&p);
                    }
                }
                if !self.subs.is_empty() && inline_opt(ui, "Clear", w2, false).clicked() {
                    self.subs.clear();
                    self.sub_name.clear();
                }
            });
            if !self.subs.is_empty() {
                ui.horizontal(|ui| {
                    ui.spacing_mut().item_spacing.x = gap;
                    if inline_opt(ui, "Prev line", w2, false)
                        .on_hover_text("Q")
                        .clicked()
                    {
                        self.subtitle_scroll(false);
                    }
                    if inline_opt(ui, "Next line", w2, false)
                        .on_hover_text("W")
                        .clicked()
                    {
                        self.subtitle_scroll(true);
                    }
                });
            }
        });

        let embedded = self.info().map(|i| i.subtitles.clone()).unwrap_or_default();
        if !embedded.is_empty() {
            k::section(ui, "EMBEDDED TRACKS");
            grouped_card(ui, |ui| {
                for (i, t) in embedded.iter().enumerate() {
                    if k::selectable_row(ui, &t.label(i), None, self.sub_name == t.label(i))
                        .clicked()
                    {
                        if self.using_mpv() && !self.is_demo() {
                            let sid = (i + 1) as i64;
                            if let Some(mpv) = &mut self.mpv {
                                let _ = mpv.select_subtitle_track(Some(sid));
                            }
                            self.subs_visible = true;
                            self.sub_name = t.label(i);
                            self.apply_live_subtitle_config();
                        } else if let (Some(tools), Some(c)) =
                            (self.tools.clone(), self.current.as_ref())
                        {
                            let (tx, rx) = mpsc::channel();
                            let src = c.source.clone();
                            std::thread::spawn(move || {
                                let _ = tx.send(media::extract_subtitle(&tools, &src, i));
                            });
                            self.sub_rx = Some(rx);
                            self.sub_name = t.label(i);
                            self.toast("Extracting embedded subtitle track…".into());
                        }
                    }
                }
            });
        }

        k::section(ui, "LANGUAGE & SYNC");
        grouped_card(ui, |ui| {
            ui.horizontal_wrapped(|ui| {
                ui.spacing_mut().item_spacing = vec2(6.0, 6.0);
                for (code, label) in [
                    ("", "Default"),
                    ("en", "English"),
                    ("es", "Español"),
                    ("fr", "Français"),
                    ("de", "Deutsch"),
                    ("ja", "日本語"),
                    ("ko", "한국어"),
                    ("hi", "हिन्दी"),
                ] {
                    let selected = self.s.sub_preferred_lang.eq_ignore_ascii_case(code);
                    if k::chip(ui, label, selected).clicked() {
                        self.s.sub_preferred_lang = code.to_string();
                        self.s.save();
                        self.apply_preferred_subtitle_language();
                    }
                }
            });
            if let Some((shared_name, _)) = self.jam_shared_subtitle.clone() {
                if k::chip_fixed(
                    ui,
                    &format!("Use shared: {shared_name}"),
                    ui.available_width(),
                    false,
                )
                .clicked()
                {
                    self.apply_shared_jam_subtitle();
                }
            }

            subhead(ui, &format!("Delay ({:+.1} s)", self.sub_delay));
            let w3 = col_width(ui, 3, gap);
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = gap;
                if inline_opt(ui, "−0.1 s", w3, false)
                    .on_hover_text("Z")
                    .clicked()
                {
                    self.nudge_sub_delay(-0.1);
                }
                if inline_opt(ui, "Reset", w3, self.sub_delay.abs() < 0.01).clicked() {
                    self.sub_delay = 0.0;
                    self.apply_live_subtitle_config();
                }
                if inline_opt(ui, "+0.1 s", w3, false)
                    .on_hover_text("X")
                    .clicked()
                {
                    self.nudge_sub_delay(0.1);
                }
            });

            subhead(ui, &format!("Speed ({:.1}%)", self.sub_speed * 100.0));
            let mut sub_sync_changed = false;
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = gap;
                if inline_opt(ui, "−0.1%", w3, false).clicked() {
                    self.sub_speed = (self.sub_speed - 0.001).clamp(0.5, 2.0);
                    sub_sync_changed = true;
                }
                if inline_opt(ui, "100%", w3, (self.sub_speed - 1.0).abs() < 1e-4).clicked() {
                    self.sub_speed = 1.0;
                    sub_sync_changed = true;
                }
                if inline_opt(ui, "+0.1%", w3, false).clicked() {
                    self.sub_speed = (self.sub_speed + 0.001).clamp(0.5, 2.0);
                    sub_sync_changed = true;
                }
            });
            if sub_sync_changed {
                self.apply_live_subtitle_config();
            }
        });

        k::section(ui, "OFFLINE AI SUBTITLES");
        grouped_card(ui, |ui| {
            let mut ai_save = false;
            ui.horizontal_wrapped(|ui| {
                ui.spacing_mut().item_spacing = vec2(6.0, 4.0);
                for wm in crate::whisper_subtitles::WhisperModelSize::ALL {
                    let lbl = wm.picker_label();
                    if inline_opt(ui, &lbl, 72.0, self.s.whisper_model == wm).clicked() {
                        self.s.whisper_model = wm;
                        ai_save = true;
                    }
                }
            });
            let cached = crate::whisper_subtitles::is_model_downloaded(self.s.whisper_model);
            let model_note = if cached {
                format!(
                    "{} ({}) ready offline",
                    self.s.whisper_model.label(),
                    self.s.whisper_model.size_label()
                )
            } else {
                format!(
                    "First use downloads {} ({})",
                    self.s.whisper_model.label(),
                    self.s.whisper_model.size_label()
                )
            };
            ui.label(RichText::new(model_note).size(11.5).color(k::text2()));
            ai_save |= k::switch(
                ui,
                &mut self.s.whisper_translate_english,
                "Translate to English",
            )
            .changed();
            if ai_save {
                self.s.save();
            }
            let snap = self.ai_sub_worker.snapshot();
            if self.ai_sub_worker.is_running() {
                ui.add(egui::ProgressBar::new(snap.progress).show_percentage());
                let row_w = ui.available_width();
                ui.horizontal(|ui| {
                    let cancel_w = 72.0;
                    let text_w = (row_w - cancel_w - 8.0).max(40.0);
                    ui.allocate_ui_with_layout(
                        vec2(text_w, 28.0),
                        Layout::left_to_right(Align::Center),
                        |ui| {
                            ui.add(
                                egui::Label::new(
                                    RichText::new(&snap.status).size(11.5).color(k::text2()),
                                )
                                .truncate(),
                            );
                        },
                    );
                    if k::chip_colored(ui, None, "Cancel", false, k::sys_red()).clicked() {
                        self.ai_sub_worker.cancel();
                    }
                });
            } else {
                let can_run = self
                    .current
                    .as_ref()
                    .is_some_and(|c| !c.demo && Path::new(&c.source).is_file());
                ui.add_enabled_ui(can_run, |ui| {
                    let btn_label = if cached {
                        "Generate AI subtitles".to_string()
                    } else {
                        format!(
                            "Download ({}) & Generate",
                            self.s.whisper_model.size_label()
                        )
                    };
                    if inline_action(ui, &btn_label, k::accent()).clicked() {
                        if let Some(c) = &self.current {
                            self.ai_sub_worker.start(
                                c.source.clone(),
                                self.s.whisper_model,
                                self.s.whisper_translate_english,
                                ui.ctx().clone(),
                            );
                        }
                    }
                });
                if !snap.status.is_empty() {
                    let msg_col = match snap.stage {
                        crate::whisper_subtitles::AiSubtitleStage::Error(_) => k::sys_red(),
                        _ => k::text2(),
                    };
                    ui.add(
                        egui::Label::new(RichText::new(&snap.status).size(11.5).color(msg_col))
                            .wrap(),
                    );
                }
            }
        });

        if !self.subs.is_empty() {
            k::section(ui, "TRANSCRIPT");
            grouped_card(ui, |ui| {
                k::text_input_box(
                    ui,
                    &mut self.transcript_query,
                    "Search dialogue line…",
                    ui.available_width(),
                );
                let cur_pos = self.pos() * self.sub_speed - self.sub_delay;
                if self.transcript_query.trim().is_empty() {
                    let cur_idx = self
                        .subs
                        .iter()
                        .position(|c| cur_pos >= c.start && cur_pos <= c.end)
                        .unwrap_or(0);
                    let start = cur_idx.saturating_sub(3);
                    let mut jump_to: Option<f64> = None;
                    for cue in self.subs.iter().skip(start).take(12) {
                        let active = cur_pos >= cue.start && cur_pos <= cue.end;
                        let text_str = format!(
                            "{}  {}",
                            k::fmt_time(cue.start),
                            cue.text.replace('\n', " ")
                        );
                        if k::selectable_row(ui, &text_str, None, active).clicked() {
                            jump_to =
                                Some(((cue.start + self.sub_delay) / self.sub_speed).max(0.0));
                        }
                    }
                    if let Some(t) = jump_to {
                        self.seek(t);
                    }
                } else {
                    let hits = crate::transcript_index::search_loaded_cues(
                        &self.subs,
                        &self.transcript_query,
                        12,
                    );
                    if hits.is_empty() {
                        ui.label(
                            RichText::new("No matching subtitle lines.")
                                .size(12.0)
                                .color(k::text2()),
                        );
                    } else {
                        for (t_s, snippet) in hits {
                            let row_lbl = format!("{}  {}", k::fmt_time(t_s), snippet);
                            if k::selectable_row(ui, &row_lbl, None, false).clicked() {
                                self.seek(t_s);
                            }
                        }
                    }
                }
            });
        }

        k::section(ui, "TYPOGRAPHY");
        let mut changed = false;
        grouped_card(ui, |ui| {
            let mut sc = self.s.sub_scale as f64;
            let sc_lbl = format!("{:.0} sp", (m::SUB_BASE_SP as f64 * sc).round());
            if k::gravit_slider_row(
                ui,
                Id::new("insp-sub-scale"),
                "Scale",
                &sc_lbl,
                &mut sc,
                m::SUB_SCALE_MIN as f64..=m::SUB_SCALE_MAX as f64,
                0.05,
            )
            .changed()
            {
                self.s.sub_scale = sc as f32;
                changed = true;
            }
            let mut bot = self.s.sub_bottom as f64;
            let bot_lbl = format!("{bot:.0} pt");
            if k::gravit_slider_row(
                ui,
                Id::new("insp-sub-bot"),
                "Raise",
                &bot_lbl,
                &mut bot,
                -40.0..=300.0,
                2.0,
            )
            .changed()
            {
                self.s.sub_bottom = bot as f32;
                changed = true;
            }
            let mut brd = self.s.sub_border as f64;
            let brd_lbl = format!(
                "{:.0}%",
                (brd / m::subtitle_border(100.0) as f64 * 100.0).clamp(0.0, 100.0)
            );
            if k::gravit_slider_row(
                ui,
                Id::new("insp-sub-brd"),
                "Text shadow",
                &brd_lbl,
                &mut brd,
                m::subtitle_border(0.0) as f64..=m::subtitle_border(100.0) as f64,
                0.05,
            )
            .changed()
            {
                self.s.sub_border = brd as f32;
                changed = true;
            }
            changed |= k::switch(ui, &mut self.s.sub_background, "Background plate").changed();
            changed |= k::switch(ui, &mut self.s.sub_fade_out, "Smooth fade-out").changed();

            ui.horizontal(|ui| {
                ui.label(RichText::new("Ink").size(12.5).color(k::text2()));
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
                            10.0,
                            Color32::from_rgb(c[0], c[1], c[2]),
                        );
                        if self.s.sub_color == c {
                            ui.painter().circle_stroke(
                                r.center(),
                                12.2,
                                Stroke::new(1.8_f32, k::accent()),
                            );
                        }
                        if resp.on_hover_text(name).clicked() {
                            self.s.sub_color = c;
                            changed = true;
                        }
                    }
                });
            });

            let w3 = col_width(ui, 3, gap);
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = gap;
                for (v, name) in [(1u8, "Left"), (3, "Center"), (5, "Right")] {
                    if inline_opt(ui, name, w3, self.s.sub_alignment == v).clicked() {
                        self.s.sub_alignment = v;
                        changed = true;
                    }
                }
            });
        });
        if changed {
            self.s.save();
            self.apply_live_subtitle_config();
        }
    }

    fn more_sheet(&mut self, ui: &mut Ui) {
        let mut save = false;
        let gap: f32 = 6.0;

        k::section(ui, "UP NEXT · QUEUE");
        let list = self.visible_items();
        let cur_key = self
            .current
            .as_ref()
            .map(|c| c.source.clone())
            .unwrap_or_default();
        grouped_card(ui, |ui| {
            if list.is_empty() {
                ui.label(
                    RichText::new("No videos queued in the current library view.")
                        .size(12.5)
                        .color(k::text2()),
                );
            } else {
                let mut open_req: Option<(String, String)> = None;
                for &idx in list.iter().take(12) {
                    let it = &self.items[idx];
                    let active = it.key == cur_key;
                    let dur_tag = it
                        .info
                        .as_ref()
                        .map(|i| k::fmt_time(i.duration))
                        .unwrap_or_default();
                    if k::selectable_row(
                        ui,
                        &it.name,
                        (!dur_tag.is_empty()).then_some(dur_tag.as_str()),
                        active,
                    )
                    .clicked()
                    {
                        open_req = Some((it.key.clone(), it.name.clone()));
                    }
                }
                if let Some((src, name)) = open_req {
                    self.open_media(src, name);
                }
            }

            ui.add_space(4.0);
            let w3 = col_width(ui, 3, gap);
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = gap;
                for l in [LoopMode::Off, LoopMode::One, LoopMode::All] {
                    if inline_opt(ui, l.label(), w3, self.s.loop_mode == l).clicked() {
                        self.s.loop_mode = l;
                        save = true;
                    }
                }
            });
            save |= k::switch_colored(
                ui,
                &mut self.s.shuffle,
                "Shuffle playlist",
                Some(Icon::Shuffle),
                k::text(),
            )
            .changed();
        });

        k::section(ui, "PREFERENCES");
        grouped_card(ui, |ui| {
            let w3 = col_width(ui, 3, gap);
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = gap;
                for mode in ThemeMode::ALL {
                    if inline_opt(ui, mode.label(), w3, self.s.theme_mode == mode).clicked() {
                        self.s.theme_mode = mode;
                        save = true;
                    }
                }
            });
            save |= k::switch(ui, &mut self.s.seek_preview, "Timeline hover thumbnails").changed();
            save |= k::switch(ui, &mut self.s.reduce_motion, "Reduce motion").changed();
            save |= k::switch(ui, &mut self.s.reduce_transparency, "Reduce transparency").changed();
        });
        if save {
            self.s.save();
        }

        let Some(c) = &self.current else { return };
        let cur_key = c.source.clone();
        let chapters = c
            .info
            .as_ref()
            .map(|i| i.chapters.clone())
            .unwrap_or_default();

        if !chapters.is_empty() {
            k::section(ui, "CHAPTERS");
            grouped_card(ui, |ui| {
                let mut jump: Option<f64> = None;
                for ch in &chapters {
                    if k::selectable_row(
                        ui,
                        &format!("{}  {}", k::fmt_time(ch.start), ch.title),
                        None,
                        false,
                    )
                    .clicked()
                    {
                        jump = Some(ch.start);
                    }
                }
                if let Some(t) = jump {
                    self.seek(t);
                }
            });
        }

        k::section(ui, "BOOKMARKS");
        grouped_card(ui, |ui| {
            if inline_action(
                ui,
                &format!("+ Mark {}", k::fmt_time(self.pos())),
                k::accent(),
            )
            .clicked()
            {
                self.add_bookmark();
            }
            let bms = self.s.bookmarks.get(&cur_key).cloned().unwrap_or_default();
            let mut seek_bm: Option<f64> = None;
            let mut remove_idx: Option<usize> = None;
            for (idx, bm) in bms.iter().enumerate() {
                let row_w = ui.available_width();
                ui.horizontal(|ui| {
                    let btn_w = (row_w - 30.0).max(80.0);
                    ui.allocate_ui_with_layout(
                        vec2(btn_w, 34.0),
                        Layout::left_to_right(Align::Center),
                        |ui| {
                            if k::selectable_row(ui, &bm.label, None, false).clicked() {
                                seek_bm = Some(bm.pos);
                            }
                        },
                    );
                    if k::icon_button(ui, Icon::Close, 24.0, false, "Remove bookmark").clicked() {
                        remove_idx = Some(idx);
                    }
                });
            }
            if let Some(idx) = remove_idx {
                if let Some(list) = self.s.bookmarks.get_mut(&cur_key) {
                    if idx < list.len() {
                        list.remove(idx);
                        self.s.save();
                    }
                }
            }
            if let Some(t) = seek_bm {
                self.seek(t);
            }
        });

        let Some(c) = &self.current else { return };
        let mut rows: Vec<(String, String)> = vec![
            ("Title".into(), c.title.clone()),
            (
                "Edition".into(),
                format!("GX Player v{} · Windows", env!("CARGO_PKG_VERSION")),
            ),
        ];
        if c.demo {
            rows.push(("Source".into(), "Built-in Reference Reel".into()));
            rows.push(("Resolution".into(), "1280 × 720".into()));
            rows.push(("Frame rate".into(), "30 fps".into()));
            rows.push(("Length".into(), k::fmt_time(crate::demo::DURATION)));
        } else {
            if self.showcase {
                rows.push(("Source".into(), "Local Studio Library".into()));
            } else {
                rows.push(("File".into(), c.source.clone()));
            }
            if let Some(i) = &c.info {
                rows.push(("Container".into(), i.container.clone()));
                rows.push(("Length".into(), k::fmt_time(i.duration)));
                if i.width > 0 {
                    rows.push(("Resolution".into(), format!("{} × {}", i.width, i.height)));
                    rows.push(("Frame rate".into(), format!("{:.3} fps", i.fps)));
                    rows.push(("Video".into(), i.video_codec.clone()));
                }
                if i.bit_rate > 0 {
                    rows.push((
                        "Bit rate".into(),
                        format!("{:.0} kb/s", i.bit_rate as f64 / 1000.0),
                    ));
                }
                for (n, a) in i.audio.iter().enumerate() {
                    rows.push((format!("Audio {}", n + 1), a.label(n)));
                }
                for (n, s) in i.subtitles.iter().enumerate() {
                    rows.push((format!("Subtitle {}", n + 1), s.label(n)));
                }
            }
            let dec = if self.s.hw_decode {
                "Hardware (HW)"
            } else {
                "Software (SW)"
            };
            rows.push(("Decoder".into(), dec.into()));
            if let Some(f) = &self.shown {
                rows.push(("Rendered".into(), format!("{} × {}", f.w, f.h)));
            }
        }
        k::section(ui, "MEDIA PROPERTIES");
        let mut pending_stream_download: Option<(String, String)> = None;
        grouped_card(ui, |ui| {
            for (key, value) in &rows {
                prop_row(ui, key, value);
            }
            if crate::link_downloader::looks_like_http_url(&c.source) {
                ui.add_space(4.0);
                if inline_action(ui, "Download stream video", k::accent()).clicked() {
                    pending_stream_download = Some((c.source.clone(), c.title.clone()));
                }
            }
        });
        if let Some((src, title)) = pending_stream_download {
            let q = self.downloader_quality;
            self.enqueue_link_download(&src, &title, q, ui.ctx());
        }
    }
}
