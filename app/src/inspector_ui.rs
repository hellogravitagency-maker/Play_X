//! Desktop Player Inspector (Play, Audio, Subtitles, More, Jam).

use crate::app::{committed, Aspect, PlayerApp, Sheet, VideoTune};
use crate::jam::DesktopJamController;
use crate::mechanics as m;
use crate::media;
use crate::player::PlayerEngine;
use crate::settings::{LoopMode, ThemeMode};
use crate::ui_kit::{self as k, Icon};
use eframe::egui::{
    self, pos2, vec2, Align, Color32, Id, Layout, Rect, RichText, Sense, Stroke, Ui, Vec2,
};
use std::path::Path;
use std::sync::mpsc;
use std::time::{Duration, Instant};

impl PlayerApp {
    pub(crate) fn inspector_ui(&mut self, ui: &mut Ui, sheet: Sheet, max_h: f32, docked: bool) {
        let mut content = |ui: &mut Ui, inner_w: f32| {
            ui.set_width(inner_w);
            ui.horizontal(|ui| {
                ui.label(
                    RichText::new("INSPECTOR")
                        .size(11.0)
                        .monospace()
                        .color(k::text3()),
                );
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    if k::icon_button(ui, Icon::Close, 28.0, false, "Close inspector").clicked() {
                        self.sheet = None;
                    }
                    let theme_icon = if k::is_dark() { Icon::Sun } else { Icon::Moon };
                    let theme_tip = if k::is_dark() {
                        "Switch to White theme"
                    } else {
                        "Switch to Black theme"
                    };
                    if k::icon_button(ui, theme_icon, 28.0, false, theme_tip).clicked() {
                        self.s.theme_mode = if k::is_dark() {
                            ThemeMode::White
                        } else {
                            ThemeMode::Dark
                        };
                        self.s.save();
                    }
                });
            });
            ui.add_space(8.0);
            let tabs: &[(Sheet, Icon, &str)] =
                if self.jam.snap.active && DesktopJamController::is_configured() {
                    &[
                        (Sheet::Play, Icon::Play, "Playback"),
                        (Sheet::Audio, Icon::Eq, "Audio"),
                        (Sheet::Subtitles, Icon::Subs, "Subtitles"),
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
            let next_tab =
                k::segmented_tabs_with_icons(ui, Id::new("inspector-tabs"), sheet, tabs, 34.0);
            if let Some(next) = next_tab {
                self.sheet = Some(next);
            }
            ui.add_space(10.0);
            let scroll_h = if docked {
                ui.available_height().max(200.0)
            } else {
                (max_h - 108.0).max(200.0)
            };
            let mut scroll = egui::ScrollArea::vertical()
                .id_salt("sheet-scroll")
                .max_height(scroll_h)
                .auto_shrink([false, !docked]);
            if self.shoot_inspector_scroll_bottom && sheet == Sheet::More {
                scroll = scroll.vertical_scroll_offset(780.0);
            }
            scroll.show(ui, |ui| {
                ui.set_width((inner_w - 10.0).max(260.0));
                match sheet {
                    Sheet::Play => self.play_sheet(ui),
                    Sheet::Audio => self.audio_sheet(ui),
                    Sheet::Subtitles => self.subtitle_sheet(ui),
                    Sheet::More => self.more_sheet(ui),
                    Sheet::Jam => self.jam_inspector_ui(ui),
                }
            });
        };

        if docked {
            content(ui, ui.available_width());
        } else {
            let float_w = (ui.ctx().content_rect().width() - 40.0).clamp(260.0, 344.0);
            k::sheet_frame().show(ui, |ui| {
                content(ui, float_w);
            });
        }
        self.last_activity = Instant::now();
    }

    fn play_sheet(&mut self, ui: &mut Ui) {
        let mut save = false;
        let w = ui.available_width().max(220.0);
        let gap: f32 = 6.0;
        let w3 = ((w - gap * 2.0) / 3.0).floor();

        ui.vertical_centered(|ui| {
            ui.label(
                RichText::new(format!("{:.2}×", self.speed))
                    .size(36.0)
                    .family(k::semibold())
                    .color(k::text()),
            );
            ui.label(
                RichText::new("PLAYBACK RATE")
                    .size(11.0)
                    .monospace()
                    .color(k::text3()),
            );
        });
        ui.add_space(6.0);
        let mut sp = self.speed;
        let r = k::gravit_slider(
            ui,
            Id::new("insp-speed"),
            &mut sp,
            m::SPEED_MIN..=m::SPEED_MAX,
            m::SPEED_STEP,
            w,
        );
        if r.changed() {
            self.set_speed(sp, false);
        }
        if committed(&r) {
            self.apply_rate(true);
        }
        ui.add_space(6.0);
        ui.horizontal(|ui| {
            ui.spacing_mut().item_spacing.x = gap;
            if k::chip_fixed(ui, "− 0.05", w3, false).clicked() {
                self.set_speed(self.speed - m::SPEED_STEP, true);
            }
            if k::chip_fixed(ui, "Reset 1.0×", w3, (self.speed - 1.0).abs() < 1e-6).clicked() {
                self.set_speed(1.0, true);
            }
            if k::chip_fixed(ui, "+ 0.05", w3, false).clicked() {
                self.set_speed(self.speed + m::SPEED_STEP, true);
            }
        });
        ui.add_space(6.0);
        for chunk in [0.25, 0.5, 0.75, 1.0, 1.25, 1.5, 2.0, 3.0, 4.0].chunks(3) {
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = gap;
                for &v in chunk {
                    if k::chip_fixed(ui, &format!("{v}×"), w3, (self.speed - v).abs() < 1e-6)
                        .clicked()
                    {
                        self.set_speed(v, true);
                    }
                }
            });
            ui.add_space(4.0);
        }

        k::section(ui, "SLEEP TIMER");
        ui.horizontal_wrapped(|ui| {
            for mins in [0u32, 15, 30, 60, 90] {
                let label = if mins == 0 {
                    "Off".to_string()
                } else {
                    format!("{mins} min")
                };
                if k::chip_colored(
                    ui,
                    (mins > 0).then_some(Icon::Timer),
                    &label,
                    self.sleep_minutes == mins,
                    k::pill_fill(),
                )
                .clicked()
                {
                    self.sleep_minutes = mins;
                    self.sleep_finish_pending = false;
                    self.sleep_until =
                        (mins > 0).then(|| Instant::now() + Duration::from_secs(mins as u64 * 60));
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
            ui.label(RichText::new("Will pause when the current video finishes").color(k::text()));
        } else if let Some(t) = self.sleep_until {
            let left = t.saturating_duration_since(Instant::now()).as_secs_f64();
            ui.label(RichText::new(format!("Pausing in {}", k::fmt_time(left))).color(k::text2()));
        }

        ui.add_space(8.0);
        egui::CollapsingHeader::new(
            RichText::new("Advanced")
                .size(14.0)
                .family(k::semibold())
                .color(k::text()),
        )
        .default_open(false)
        .show(ui, |ui| {
            save |= self.playback_advanced_ui(ui);
        });

        k::section(ui, "TOUCH & POINTER GESTURES");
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
        ui.add_space(4.0);
        if k::chip_fixed(ui, "Restore default gestures", w, false).clicked() {
            self.s.gestures = m::DEFAULT_GESTURES;
            save = true;
        }

        k::section(ui, "KEYBOARD SHORTCUTS");
        k::bento_frame().show(ui, |ui| {
            ui.label(
                RichText::new(
                    "Space/K play · ←/→ 5s · J/L 10s · ↑/↓ vol · [ ] speed · , . frame step · F fullscreen · M mute · C subs · Ctrl+O open",
                )
                .size(11.5)
                .color(k::text2()),
            );
        });

        if save {
            self.s.save();
        }
    }

    fn playback_advanced_ui(&mut self, ui: &mut Ui) -> bool {
        let mut save = false;
        let w = ui.available_width().max(220.0);
        let gap: f32 = 6.0;
        let w2 = ((w - gap) * 0.5).floor();
        let w3 = ((w - gap * 2.0) / 3.0).floor();
        let w4 = ((w - gap * 3.0) / 4.0).floor();

        k::section(ui, "DECODER & HUD");
        k::bento_frame()
            .inner_margin(egui::Margin::same(12))
            .show(ui, |ui| {
                ui.horizontal(|ui| {
                    ui.spacing_mut().item_spacing.x = gap;
                    for (hw, name, ic) in [
                        (false, "Software (SW)", Icon::Tune),
                        (true, "Hardware (HW)", Icon::Sparkles),
                    ] {
                        if k::chip_fixed_icon(
                            ui,
                            Some(ic),
                            name,
                            w2.min((ui.available_width() - gap) * 0.5),
                            self.s.hw_decode == hw,
                            k::pill_fill(),
                        )
                        .clicked()
                            && self.s.hw_decode != hw
                        {
                            self.s.hw_decode = hw;
                            let p = self.pos();
                            self.restart_at(p);
                            save = true;
                        }
                    }
                });
                ui.add_space(6.0);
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
                save |= k::switch_colored(
                    ui,
                    &mut self.s.show_remaining_time,
                    "Show remaining time (−MM:SS)",
                    Some(Icon::Clock),
                    k::text(),
                )
                .changed();
            });

        k::section(ui, "A-B LOOP & CAPTURE");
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
            if k::chip_fixed_icon(
                ui,
                Some(Icon::Repeat),
                &a_lbl,
                w3,
                self.ab.0.is_some(),
                k::pill_fill(),
            )
            .clicked()
            {
                self.ab.0 = Some(self.pos());
                if let (Some(a), Some(b)) = self.ab {
                    if b <= a {
                        self.ab.1 = None;
                    }
                }
            }
            if k::chip_fixed_icon(
                ui,
                Some(Icon::Repeat),
                &b_lbl,
                w3,
                self.ab.1.is_some(),
                k::pill_fill(),
            )
            .clicked()
            {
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
            if k::chip_fixed_icon(ui, Some(Icon::Close), "Clear", w3, false, k::pill_fill())
                .clicked()
            {
                self.ab = (None, None);
            }
        });
        ui.add_space(6.0);
        ui.horizontal(|ui| {
            ui.spacing_mut().item_spacing.x = gap;
            if k::chip_fixed_icon(ui, Some(Icon::Prev), "−1f", w4, false, k::pill_fill())
                .on_hover_text("Previous frame (,)")
                .clicked()
            {
                self.frame_step(ui.ctx(), false);
            }
            if k::chip_fixed_icon(ui, Some(Icon::Next), "+1f", w4, false, k::pill_fill())
                .on_hover_text("Next frame (.)")
                .clicked()
            {
                self.frame_step(ui.ctx(), true);
            }
            if k::chip_fixed_icon(ui, Some(Icon::Camera), "Snap", w4, false, k::pill_fill())
                .on_hover_text("Save frame (S)")
                .clicked()
            {
                self.snapshot(ui.ctx());
            }
            if k::chip_fixed_icon(
                ui,
                Some(Icon::Mini),
                if self.mini { "Normal" } else { "Mini" },
                w4,
                self.mini,
                k::pill_fill(),
            )
            .clicked()
            {
                self.toggle_mini(ui.ctx());
            }
        });

        k::section(ui, "GEOMETRY, ROTATION & ASPECT");
        for chunk in Aspect::ALL.chunks(3) {
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = gap;
                for &a in chunk {
                    if k::chip_fixed(ui, a.label(), w3, self.aspect == a).clicked() {
                        self.aspect = a;
                        self.pan = Vec2::ZERO;
                    }
                }
            });
            ui.add_space(4.0);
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
        if (self.zoom - 1.0).abs() > 0.02 && k::chip(ui, "Reset Zoom (100%)", false).clicked() {
            self.zoom = 1.0;
            self.pan = Vec2::ZERO;
        }
        let mut commit = false;
        ui.label(RichText::new("Rotation").size(12.5).color(k::text2()));
        ui.horizontal(|ui| {
            ui.spacing_mut().item_spacing.x = gap;
            for r in [0u32, 90, 180, 270] {
                if k::chip_fixed(ui, &format!("{r}°"), w4, self.tune.rotate == r).clicked() {
                    self.tune.rotate = r;
                    commit = true;
                }
            }
        });
        commit |= k::switch(ui, &mut self.tune.mirror, "Mirror horizontal").changed();
        commit |= k::switch(ui, &mut self.tune.flip, "Flip vertical").changed();
        commit |= k::switch(ui, &mut self.tune.deinterlace, "Deinterlace").changed();
        if k::switch(ui, &mut self.video_off, "Audio-only mode (hide video)").changed() {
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

        k::section(ui, "PICTURE ENHANCEMENT");
        k::bento_frame()
            .inner_margin(egui::Margin::same(12))
            .show(ui, |ui| {
                let before_video = (self.s.sharpen, self.s.denoise, self.s.hq_scaling);
                k::switch(ui, &mut self.s.hq_scaling, "High-quality Lanczos scaling");
                k::switch(ui, &mut self.s.sharpen, "Sharpen detail");
                k::switch(ui, &mut self.s.denoise, "Denoise grain");
                if before_video != (self.s.sharpen, self.s.denoise, self.s.hq_scaling) {
                    commit = true;
                    save = true;
                }
                ui.add_space(4.0);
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

                ui.add_space(4.0);
                if k::chip_fixed(
                    ui,
                    "Reset picture",
                    (ui.available_width()).max(100.0),
                    false,
                )
                .clicked()
                {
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
        save
    }

    fn audio_sheet(&mut self, ui: &mut Ui) {
        k::section(ui, "VOLUME & BOOST");
        k::bento_frame()
            .inner_margin(egui::Margin::same(12))
            .show(ui, |ui| {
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
            k::bento_frame()
                .inner_margin(egui::Margin::same(6))
                .show(ui, |ui| {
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

        k::section(ui, "5-BAND EQUALIZER");
        let mut restart = false;
        if k::switch_colored(
            ui,
            &mut self.s.eq_enabled,
            "Equalizer enabled",
            Some(Icon::Eq),
            k::text(),
        )
        .changed()
        {
            restart = true;
        }
        ui.add_space(4.0);
        ui.horizontal_wrapped(|ui| {
            ui.spacing_mut().item_spacing = vec2(6.0, 6.0);
            for (name, gains) in m::EQ_PRESETS {
                if k::chip(ui, name, self.s.eq_preset == name).clicked() {
                    self.s.eq_preset = name.to_string();
                    self.s.eq_gains = gains;
                    self.s.eq_enabled = true;
                    restart = true;
                }
            }
        });
        ui.add_space(8.0);
        k::bento_frame()
            .inner_margin(egui::Margin::same(12))
            .show(ui, |ui| {
                let cw = ui.available_width();
                // Monochrome precision 5-band frequency response graph
                let (curve_rect, _) = ui.allocate_exact_size(vec2(cw, 76.0), Sense::hover());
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
                    let x =
                        curve_rect.left() + 26.0 + (curve_rect.width() - 52.0) * (i as f32 / 4.0);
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
                ui.add_space(10.0);
                let band_gap: f32 = 4.0;
                let band_w = ((cw - band_gap * 4.0) / 5.0).floor();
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
                                    RichText::new(format!("{:+.0} dB", self.s.eq_gains[i]))
                                        .size(11.0)
                                        .monospace()
                                        .color(b_col),
                                );
                                let r = k::gravit_eq_vertical_slider_colored(
                                    ui,
                                    Id::new(("eq-band-slider", i)),
                                    &mut self.s.eq_gains[i],
                                    -m::EQ_RANGE_DB..=m::EQ_RANGE_DB,
                                    0.5,
                                    92.0,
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
                                    format!("{hz:.0} Hz")
                                };
                                ui.label(
                                    RichText::new(label)
                                        .size(11.0)
                                        .monospace()
                                        .color(k::text3()),
                                );
                            });
                        });
                    }
                });
            });
        k::section(ui, "ACOUSTIC PROCESSING");
        k::bento_frame()
            .inner_margin(egui::Margin::same(12))
            .show(ui, |ui| {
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
            });
        ui.label(
            RichText::new("Channel routing")
                .size(12.5)
                .color(k::text2()),
        );
        ui.horizontal(|ui| {
            let is_stereo = !self.s.mono_audio && !self.s.reverse_stereo;
            if k::chip(ui, "Stereo", is_stereo).clicked() {
                self.s.mono_audio = false;
                self.s.reverse_stereo = false;
                restart = true;
            }
            if k::chip(ui, "Mono", self.s.mono_audio).clicked() {
                self.s.mono_audio = true;
                self.s.reverse_stereo = false;
                restart = true;
            }
            if k::chip(
                ui,
                "Reverse L/R",
                !self.s.mono_audio && self.s.reverse_stereo,
            )
            .clicked()
            {
                self.s.mono_audio = false;
                self.s.reverse_stereo = true;
                restart = true;
            }
        });
        ui.label(
            RichText::new("Reverb environment")
                .size(12.5)
                .color(k::text2()),
        );
        ui.horizontal_wrapped(|ui| {
            for (idx, name) in m::REVERB_PRESETS.iter().enumerate() {
                if k::chip(ui, name, self.s.reverb_preset as usize == idx).clicked() {
                    self.s.reverb_preset = idx as u8;
                    restart = true;
                }
            }
        });
        if k::switch(ui, &mut self.s.audio_fade_in, "Fade sound in on start").changed() {
            self.s.save();
        }
        k::section(ui, "AUDIO SYNC");
        ui.horizontal_wrapped(|ui| {
            if k::chip(ui, "−50 ms", false).clicked() {
                self.audio_delay -= 0.05;
                restart = true;
            }
            if k::chip(ui, "−10 ms", false).clicked() {
                self.audio_delay -= 0.01;
                restart = true;
            }
            ui.label(
                RichText::new(format!("{:+.0} ms", self.audio_delay * 1000.0))
                    .monospace()
                    .strong(),
            );
            if k::chip(ui, "+10 ms", false).clicked() {
                self.audio_delay += 0.01;
                restart = true;
            }
            if k::chip(ui, "+50 ms", false).clicked() {
                self.audio_delay += 0.05;
                restart = true;
            }
            if k::chip(ui, "Reset", false).clicked() {
                self.audio_delay = 0.0;
                restart = true;
            }
        });
        k::section(ui, "EXTERNAL AUDIO TRACK");
        ui.horizontal_wrapped(|ui| {
            if k::chip(ui, "Load audio file…", false).clicked() {
                if let Some(p) = rfd::FileDialog::new()
                    .add_filter("Audio", media::AUDIO_EXTS)
                    .pick_file()
                {
                    self.external_audio = Some(p.to_string_lossy().to_string());
                    restart = true;
                }
            }
            if self.external_audio.is_some() && k::chip(ui, "Use embedded", false).clicked() {
                self.external_audio = None;
                restart = true;
            }
        });
        if restart {
            self.s.save();
            self.restart_audio();
        }
        if self.is_demo() {
            ui.add_space(6.0);
            ui.label(
                RichText::new("Reference Reel has no audio track; open a video to audition DSP.")
                    .size(11.5)
                    .color(k::text3()),
            );
        }
    }

    fn subtitle_sheet(&mut self, ui: &mut Ui) {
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
        ui.label(RichText::new(name).size(12.0).color(k::text2()));
        ui.horizontal_wrapped(|ui| {
            if k::chip_icon(ui, Icon::Folder, "Open subtitle…", false, k::text()).clicked() {
                if let Some(p) = rfd::FileDialog::new()
                    .add_filter("Subtitles", media::SUB_EXTS)
                    .pick_file()
                {
                    self.load_subtitle_file(&p);
                }
            }
            if !self.subs.is_empty()
                && k::chip_colored(ui, Some(Icon::Trash), "Clear", false, k::text()).clicked()
            {
                self.subs.clear();
                self.sub_name.clear();
            }
        });
        k::section(ui, "OFFLINE AI SUBTITLES (WHISPER.CPP)");
        k::bento_frame().show(ui, |ui| {
            let mut ai_save = false;
            ui.horizontal_wrapped(|ui| {
                for m in crate::whisper_subtitles::WhisperModelSize::ALL {
                    let lbl = m.picker_label();
                    if k::chip(ui, &lbl, self.s.whisper_model == m).clicked() {
                        self.s.whisper_model = m;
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
                ui.add_space(4.0);
                ui.add(egui::ProgressBar::new(snap.progress).show_percentage());
                ui.horizontal(|ui| {
                    ui.label(RichText::new(&snap.status).size(11.5).color(k::text2()));
                    if k::chip_colored(ui, None, "Cancel", false, k::sys_red()).clicked() {
                        self.ai_sub_worker.cancel();
                    }
                });
            } else {
                let can_run = self
                    .current
                    .as_ref()
                    .is_some_and(|c| !c.demo && Path::new(&c.source).is_file());
                ui.horizontal_wrapped(|ui| {
                    ui.add_enabled_ui(can_run, |ui| {
                        let btn_label = if cached {
                            "Generate AI subtitles".to_string()
                        } else {
                            format!(
                                "Download ({}) & Generate",
                                self.s.whisper_model.size_label()
                            )
                        };
                        if k::chip(ui, &btn_label, false).clicked() {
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
                });
                if !snap.status.is_empty() {
                    let msg_col = match snap.stage {
                        crate::whisper_subtitles::AiSubtitleStage::Error(_) => k::sys_red(),
                        _ => k::text2(),
                    };
                    ui.label(RichText::new(&snap.status).size(11.5).color(msg_col));
                }
            }
        });
        let embedded = self.info().map(|i| i.subtitles.clone()).unwrap_or_default();
        if !embedded.is_empty() {
            k::section(ui, "EMBEDDED TRACKS");
            for (i, t) in embedded.iter().enumerate() {
                if k::chip(ui, &t.label(i), self.sub_name == t.label(i)).clicked() {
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
        }
        k::section(ui, "LANGUAGE");
        ui.horizontal_wrapped(|ui| {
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
            ui.add_space(6.0);
            if k::chip(ui, &format!("Use shared: {shared_name}"), false).clicked() {
                self.apply_shared_jam_subtitle();
            }
        }
        k::section(ui, "CUE NAVIGATION");
        ui.horizontal(|ui| {
            if k::chip(ui, "◀ Prev line (Q)", false).clicked() {
                self.subtitle_scroll(false);
            }
            if k::chip(ui, "Next line (W) ▶", false).clicked() {
                self.subtitle_scroll(true);
            }
        });
        if !self.subs.is_empty() {
            k::section(ui, "TRANSCRIPT SEARCH");
            k::text_input_box(
                ui,
                &mut self.transcript_query,
                "Search dialogue line…",
                ui.available_width(),
            );
            let hits =
                crate::transcript_index::search_loaded_cues(&self.subs, &self.transcript_query, 14);
            for (t_s, snippet) in hits {
                ui.horizontal(|ui| {
                    if k::chip(ui, &k::fmt_time(t_s), true).clicked() {
                        self.seek(t_s);
                    }
                    ui.label(
                        RichText::new(snippet)
                            .size(crate::gx_tokens::typography::FOOTNOTE.size)
                            .color(k::text()),
                    );
                });
            }
        }
        k::section(ui, "SYNC & SPEED");
        ui.horizontal(|ui| {
            if k::chip(ui, "−0.1 s", false).on_hover_text("Z").clicked() {
                self.nudge_sub_delay(-0.1);
            }
            ui.label(
                RichText::new(format!("{:+.1} s", self.sub_delay))
                    .monospace()
                    .strong(),
            );
            if k::chip(ui, "+0.1 s", false).on_hover_text("X").clicked() {
                self.nudge_sub_delay(0.1);
            }
            if k::chip(ui, "Reset", false).clicked() {
                self.sub_delay = 0.0;
                self.apply_live_subtitle_config();
            }
        });
        ui.horizontal_wrapped(|ui| {
            let mut sub_sync_changed = false;
            if k::chip(ui, "−0.1%", false).clicked() {
                self.sub_speed = (self.sub_speed - 0.001).clamp(0.5, 2.0);
                sub_sync_changed = true;
            }
            ui.label(
                RichText::new(format!("{:.1}%", self.sub_speed * 100.0))
                    .monospace()
                    .strong(),
            );
            if k::chip(ui, "+0.1%", false).clicked() {
                self.sub_speed = (self.sub_speed + 0.001).clamp(0.5, 2.0);
                sub_sync_changed = true;
            }
            if k::chip(ui, "100%", (self.sub_speed - 1.0).abs() < 1e-4).clicked() {
                self.sub_speed = 1.0;
                sub_sync_changed = true;
            }
            if sub_sync_changed {
                self.apply_live_subtitle_config();
            }
        });
        if !self.subs.is_empty() {
            k::section(ui, "TRANSCRIPT WORKSPACE");
            let cur_pos = self.pos() * self.sub_speed - self.sub_delay;
            let mut jump_to: Option<f64> = None;
            k::bento_frame()
                .inner_margin(egui::Margin::same(6))
                .show(ui, |ui| {
                    egui::ScrollArea::vertical()
                        .id_salt("sub-transcript")
                        .max_height(150.0)
                        .show(ui, |ui| {
                            for cue in self.subs.iter().take(120) {
                                let active = cur_pos >= cue.start && cur_pos <= cue.end;
                                let text_str = format!(
                                    "{}  {}",
                                    k::fmt_time(cue.start),
                                    cue.text.replace('\n', " ")
                                );
                                if k::selectable_row(ui, &text_str, None, active).clicked() {
                                    jump_to = Some(
                                        ((cue.start + self.sub_delay) / self.sub_speed).max(0.0),
                                    );
                                }
                            }
                        });
                });
            if let Some(t) = jump_to {
                self.seek(t);
            }
        }
        k::section(ui, "TYPOGRAPHY & PLATE");
        let mut changed = false;
        k::bento_frame()
            .inner_margin(egui::Margin::same(12))
            .show(ui, |ui| {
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
            });
        ui.horizontal(|ui| {
            ui.label("Ink");
            for (c, name) in [
                ([255, 255, 255], "Pure White"),
                ([229, 229, 234], "Silver"),
                ([161, 161, 166], "Ash Gray"),
                ([29, 29, 31], "Charcoal"),
            ] {
                let (r, resp) = ui.allocate_exact_size(vec2(26.0, 26.0), Sense::click());
                if !k::is_dark() {
                    ui.painter().circle_filled(
                        r.center() + vec2(0.0, 0.8),
                        10.6,
                        Color32::from_black_alpha(26),
                    );
                }
                ui.painter()
                    .circle_filled(r.center(), 10.5, Color32::from_rgb(c[0], c[1], c[2]));
                if self.s.sub_color == c {
                    ui.painter()
                        .circle_stroke(r.center(), 13.0, Stroke::new(1.8_f32, k::accent()));
                }
                if resp.on_hover_text(name).clicked() {
                    self.s.sub_color = c;
                    changed = true;
                }
            }
        });
        ui.horizontal(|ui| {
            ui.label("Align");
            for (v, name) in [(1u8, "Left"), (3, "Center"), (5, "Right")] {
                if k::chip(ui, name, self.s.sub_alignment == v).clicked() {
                    self.s.sub_alignment = v;
                    changed = true;
                }
            }
        });
        if changed {
            self.s.save();
            self.apply_live_subtitle_config();
        }
        ui.add_space(4.0);
        ui.label(
            RichText::new(
                "Alt + scroll resizes subtitles; drag vertically on subtitle text to reposition.",
            )
            .size(11.5)
            .color(k::text3()),
        );
    }

    fn more_sheet(&mut self, ui: &mut Ui) {
        let mut save = false;
        let w = ui.available_width().max(220.0);
        let gap: f32 = 6.0;
        let w3 = ((w - gap * 2.0) / 3.0).floor();

        k::section(ui, "UP NEXT · QUEUE");
        let list = self.visible_items();
        let cur_key = self
            .current
            .as_ref()
            .map(|c| c.source.clone())
            .unwrap_or_default();
        if list.is_empty() {
            k::bento_frame().show(ui, |ui| {
                ui.label(
                    RichText::new("No videos queued in the current library view.")
                        .size(12.5)
                        .color(k::text2()),
                );
            });
        } else {
            let mut open_req: Option<(String, String)> = None;
            k::bento_frame().show(ui, |ui| {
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
            });
            if let Some((src, name)) = open_req {
                self.open_media(src, name);
            }
        }
        ui.add_space(6.0);
        k::bento_frame()
            .inner_margin(egui::Margin::same(12))
            .show(ui, |ui| {
                ui.horizontal(|ui| {
                    ui.spacing_mut().item_spacing.x = gap;
                    for l in [LoopMode::Off, LoopMode::One, LoopMode::All] {
                        if k::chip_fixed_icon(
                            ui,
                            Some(Icon::Repeat),
                            l.label(),
                            ((ui.available_width() - gap * 2.0) / 3.0).floor(),
                            self.s.loop_mode == l,
                            k::pill_fill(),
                        )
                        .clicked()
                        {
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

        k::section(ui, "EYE COMFORT & APPEARANCE");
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
        ui.horizontal(|ui| {
            ui.spacing_mut().item_spacing.x = gap;
            for mode in ThemeMode::ALL {
                if k::chip_fixed(ui, mode.label(), w3, self.s.theme_mode == mode).clicked() {
                    self.s.theme_mode = mode;
                    save = true;
                }
            }
        });
        save |= k::switch(ui, &mut self.s.ambient_light, "Ambient video edge lighting").changed();
        save |= k::switch(ui, &mut self.s.seek_preview, "Timeline hover thumbnails").changed();
        save |= k::switch(ui, &mut self.s.reduce_motion, "Reduce motion").changed();
        save |= k::switch(ui, &mut self.s.reduce_transparency, "Reduce transparency").changed();
        if save {
            self.s.save();
        }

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
        k::bento_frame().show(ui, |ui| {
            egui::Grid::new("info-grid")
                .num_columns(2)
                .spacing([12.0, 8.0])
                .show(ui, |ui| {
                    for (key, value) in rows {
                        ui.label(RichText::new(key).size(12.5).color(k::text2()));
                        ui.add(
                            egui::Label::new(
                                RichText::new(value).size(12.5).monospace().color(k::text()),
                            )
                            .wrap(),
                        );
                        ui.end_row();
                    }
                });
            if crate::link_downloader::looks_like_http_url(&c.source) {
                ui.add_space(8.0);
                if k::pill_button(ui, Some(Icon::Download), "Download Stream Video", true).clicked()
                {
                    pending_stream_download = Some((c.source.clone(), c.title.clone()));
                }
            }
        });

        let cur_key = c.source.clone();
        let chapters = c
            .info
            .as_ref()
            .map(|i| i.chapters.clone())
            .unwrap_or_default();
        if let Some((src, title)) = pending_stream_download {
            let q = self.downloader_quality;
            self.enqueue_link_download(&src, &title, q, ui.ctx());
        }
        if !chapters.is_empty() {
            k::section(ui, "CHAPTERS");
            let mut jump: Option<f64> = None;
            for ch in &chapters {
                if k::chip(
                    ui,
                    &format!("{}  {}", k::fmt_time(ch.start), ch.title),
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
        }
        k::section(ui, "BOOKMARKS");
        if k::chip_icon(
            ui,
            Icon::Bookmark,
            &format!("Mark {}", k::fmt_time(self.pos())),
            true,
            k::pill_fill(),
        )
        .clicked()
        {
            self.add_bookmark();
        }
        let bms = self.s.bookmarks.get(&cur_key).cloned().unwrap_or_default();
        let mut seek_bm: Option<f64> = None;
        let mut remove_idx: Option<usize> = None;
        for (idx, bm) in bms.iter().enumerate() {
            ui.horizontal(|ui| {
                if k::chip(ui, &bm.label, false).clicked() {
                    seek_bm = Some(bm.pos);
                }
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
    }
}
