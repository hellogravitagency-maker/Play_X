//! Desktop Player Inspector (Speed, Equalizer, Subtitles, Info & Chapters, Bookmarks, Settings).

use crate::app::{committed, Aspect, PlayerApp, Sheet, VideoTune};
use crate::mechanics as m;
use crate::media;
use crate::settings::{LoopMode, ThemeMode};
use crate::ui_kit::{self as k, Icon};
use eframe::egui::{self, pos2, vec2, Align, Color32, Id, Layout, RichText, Sense, Stroke, StrokeKind, Ui, Vec2};
use std::sync::mpsc;
use std::time::{Duration, Instant};

impl PlayerApp {
    pub(crate) fn inspector_ui(&mut self, ui: &mut Ui, sheet: Sheet, max_h: f32, docked: bool) {
        let mut content = |ui: &mut Ui, inner_w: f32| {
            ui.set_width(inner_w);
            ui.horizontal(|ui| {
                ui.label(RichText::new("INSPECTOR").size(11.0).monospace().color(k::text3()));
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    if k::icon_button(ui, Icon::Close, 28.0, false, "Close inspector").clicked() {
                        self.sheet = None;
                    }
                    let theme_icon = if k::is_dark() { Icon::Sun } else { Icon::Moon };
                    let theme_tip = if k::is_dark() { "Switch to White theme" } else { "Switch to Dark theme" };
                    if k::icon_button(ui, theme_icon, 28.0, false, theme_tip).clicked() {
                        self.s.theme_mode = if k::is_dark() { ThemeMode::White } else { ThemeMode::Dark };
                        self.s.save();
                    }
                });
            });
            ui.add_space(8.0);
            if let Some(next) = k::segmented_tabs(
                ui,
                Id::new("inspector-tabs"),
                sheet,
                &[
                    (Sheet::Speed, "Speed"),
                    (Sheet::Audio, "Audio"),
                    (Sheet::Subtitles, "Subs"),
                    (Sheet::Jam, "Jam"),
                    (Sheet::Info, "Info"),
                    (Sheet::Settings, "Settings"),
                ],
                34.0,
            ) {
                self.sheet = Some(next);
            }
            ui.add_space(10.0);
            let scroll_h = if docked {
                ui.available_height().max(200.0)
            } else {
                (max_h - 108.0).max(200.0)
            };
            egui::ScrollArea::vertical()
                .id_salt("sheet-scroll")
                .max_height(scroll_h)
                .auto_shrink([false, !docked])
                .show(ui, |ui| {
                    ui.set_width((inner_w - 10.0).max(260.0));
                    match sheet {
                        Sheet::Speed => self.speed_sheet(ui),
                        Sheet::Audio => self.audio_sheet(ui),
                        Sheet::Subtitles => self.subtitle_sheet(ui),
                        Sheet::Jam => self.jam_inspector_ui(ui),
                        Sheet::Settings => self.settings_sheet(ui),
                        Sheet::Info => self.info_sheet(ui),
                    }
                });
        };

        if docked {
            content(ui, ui.available_width());
        } else {
            k::sheet_frame().show(ui, |ui| {
                content(ui, 344.0);
            });
        }
        self.last_activity = Instant::now();
    }

    fn speed_sheet(&mut self, ui: &mut Ui) {
        ui.vertical_centered(|ui| {
            ui.label(RichText::new(format!("{:.2}×", self.speed)).size(40.0).family(k::semibold()).color(k::text()));
            ui.label(RichText::new("PLAYBACK RATE").size(10.5).monospace().color(k::text3()));
        });
        ui.add_space(6.0);
        let mut sp = self.speed;
        ui.spacing_mut().slider_width = 334.0;
        let r = ui.add(egui::Slider::new(&mut sp, m::SPEED_MIN..=m::SPEED_MAX).step_by(m::SPEED_STEP).show_value(false));
        if r.changed() {
            self.set_speed(sp, false);
        }
        if committed(&r) {
            self.apply_rate(true);
        }
        ui.add_space(4.0);
        let col_gap: f32 = 6.0;
        let cell_w = ((334.0_f32 - col_gap * 2.0) / 3.0).floor();
        ui.horizontal(|ui| {
            ui.spacing_mut().item_spacing.x = col_gap;
            if k::chip_fixed(ui, "− 0.05", cell_w, false).clicked() {
                self.set_speed(self.speed - m::SPEED_STEP, true);
            }
            if k::chip_fixed(ui, "Reset 1.0×", cell_w, (self.speed - 1.0).abs() < 1e-6).clicked() {
                self.set_speed(1.0, true);
            }
            if k::chip_fixed(ui, "+ 0.05", cell_w, false).clicked() {
                self.set_speed(self.speed + m::SPEED_STEP, true);
            }
        });
        ui.add_space(6.0);
        for chunk in [0.25, 0.5, 0.75, 1.0, 1.25, 1.5, 2.0, 3.0, 4.0].chunks(3) {
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = col_gap;
                for &v in chunk {
                    if k::chip_fixed(ui, &format!("{v}×"), cell_w, (self.speed - v).abs() < 1e-6).clicked() {
                        self.set_speed(v, true);
                    }
                }
            });
            ui.add_space(4.0);
        }
        ui.add_space(10.0);
        k::bento_frame().show(ui, |ui| {
            ui.label(
                RichText::new(format!(
                    "Hold the mouse button for {:.1}× (slide horizontally to step 0.25–4.0×). Right-drag vertically when Speed Drag is enabled. Keys: [ and ].",
                    self.s.fast_speed
                ))
                .size(12.0)
                .color(k::text2()),
            );
        });
    }

    fn audio_sheet(&mut self, ui: &mut Ui) {
        k::section(ui, "VOLUME & BOOST");
        ui.spacing_mut().slider_width = 240.0;
        let mut v = self.s.volume_pct;
        let r = ui.add(egui::Slider::new(&mut v, 0.0..=m::VOLUME_MAX_PERCENT).suffix("%").step_by(1.0));
        if r.changed() {
            self.set_volume(v);
        }
        if committed(&r) {
            self.s.save();
        }
        if self.s.volume_pct > 100.0 {
            ui.label(RichText::new("Software Boost active above 100%").size(12.0).color(k::text2()));
        }
        let mut muted = self.muted;
        if k::switch(ui, &mut muted, "Mute audio").changed() {
            self.toggle_mute();
        }

        let tracks = self.info().map(|i| i.audio.clone()).unwrap_or_default();
        if tracks.len() > 1 {
            k::section(ui, "AUDIO TRACK");
            for (i, t) in tracks.iter().enumerate() {
                if ui.radio(self.audio_track == i, t.label(i)).clicked() && self.audio_track != i {
                    self.audio_track = i;
                    self.restart_audio();
                }
            }
        }

        k::section(ui, "5-BAND EQUALIZER");
        let mut restart = false;
        if k::switch(ui, &mut self.s.eq_enabled, "Equalizer enabled").changed() {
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
        k::bento_frame().show(ui, |ui| {
            let cw = ui.available_width();
            // Monochrome 5-band frequency response graph
            let (curve_rect, _) = ui.allocate_exact_size(vec2(cw, 58.0), Sense::hover());
            let cp = ui.painter();
            cp.rect_filled(curve_rect, 10.0, k::bg());
            cp.rect_stroke(curve_rect, 10.0, Stroke::new(0.8_f32, k::border_subtle()), StrokeKind::Inside);
            cp.line_segment(
                [pos2(curve_rect.left() + 8.0, curve_rect.center().y), pos2(curve_rect.right() - 8.0, curve_rect.center().y)],
                Stroke::new(0.8_f32, k::border_subtle()),
            );
            let mut curve_pts = Vec::with_capacity(5);
            for i in 0..5 {
                let norm = ((self.s.eq_gains[i] + m::EQ_RANGE_DB) / (2.0 * m::EQ_RANGE_DB)).clamp(0.0, 1.0);
                let smooth = k::spring_f32(ui.ctx(), Id::new(("eq-curve", i)), norm, 0.22, 1.0, self.s.reduce_motion);
                let x = curve_rect.left() + 26.0 + (curve_rect.width() - 52.0) * (i as f32 / 4.0);
                let y = curve_rect.bottom() - 10.0 - (curve_rect.height() - 20.0) * smooth;
                curve_pts.push(pos2(x, y));
            }
            let col = if self.s.eq_enabled { k::text() } else { k::text3() };
            cp.add(egui::Shape::line(curve_pts.clone(), Stroke::new(2.0_f32, col)));
            for pt in curve_pts {
                cp.circle_filled(pt, 4.0, col);
                cp.circle_filled(pt, 1.8, k::bg());
            }
            ui.add_space(8.0);
            let band_gap: f32 = 4.0;
            let band_w = ((cw - band_gap * 4.0) / 5.0).floor();
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = band_gap;
                ui.spacing_mut().slider_width = 90.0;
                for (i, hz) in m::EQ_BANDS_HZ.iter().enumerate() {
                    ui.vertical(|ui| {
                        ui.set_width(band_w);
                        ui.vertical_centered(|ui| {
                            ui.label(RichText::new(format!("{:+.0} dB", self.s.eq_gains[i])).size(10.5).monospace().color(k::text2()));
                            let slider = egui::Slider::new(&mut self.s.eq_gains[i], -m::EQ_RANGE_DB..=m::EQ_RANGE_DB)
                                .vertical()
                                .show_value(false)
                                .step_by(0.5);
                            let r = ui.add(slider);
                            if r.changed() {
                                self.s.eq_preset = "Custom".into();
                            }
                            if committed(&r) {
                                self.s.eq_enabled = true;
                                restart = true;
                            }
                            let label = if *hz >= 1000.0 { format!("{:.1}k", hz / 1000.0) } else { format!("{hz:.0} Hz") };
                            ui.label(RichText::new(label).size(10.5).monospace().color(k::text3()));
                        });
                    });
                }
            });
        });
        k::section(ui, "ACOUSTIC PROCESSING");
        ui.spacing_mut().slider_width = 165.0;
        let mut bass = self.s.bass_boost * 100.0;
        let r = ui.add(egui::Slider::new(&mut bass, 0.0..=100.0).text("Bass boost").suffix("%"));
        if r.changed() {
            self.s.bass_boost = bass / 100.0;
        }
        if committed(&r) {
            restart = true;
        }
        if k::switch(ui, &mut self.s.night_mode, "Night mode (compression)").changed() {
            restart = true;
        }
        if k::switch(ui, &mut self.s.dialogue_boost, "Dialogue presence boost").changed() {
            restart = true;
        }
        if k::switch(ui, &mut self.s.spatial_audio, "Spatial soundstage").changed() {
            restart = true;
        }
        if k::switch(ui, &mut self.s.normalize_audio, "Loudness normalization").changed() {
            restart = true;
        }
        if k::switch(ui, &mut self.s.mono_audio, "Mono fold").changed() {
            restart = true;
        }
        if k::switch(ui, &mut self.s.reverse_stereo, "Reverse stereo (L/R)").changed() {
            restart = true;
        }
        ui.label(RichText::new("Reverb environment").size(12.5).color(k::text2()));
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
            ui.label(RichText::new(format!("{:+.0} ms", self.audio_delay * 1000.0)).monospace().strong());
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
                if let Some(p) = rfd::FileDialog::new().add_filter("Audio", media::AUDIO_EXTS).pick_file() {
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
            ui.label(RichText::new("Reference Reel has no audio track; open a video to audition DSP.").size(11.5).color(k::text3()));
        }
    }

    fn subtitle_sheet(&mut self, ui: &mut Ui) {
        k::switch(ui, &mut self.subs_visible, "Show subtitles");
        let name = if self.subs.is_empty() {
            "No subtitle file loaded".to_string()
        } else {
            format!("{} ({} lines)", self.sub_name, self.subs.len())
        };
        ui.label(RichText::new(name).size(12.0).color(k::text2()));
        ui.horizontal_wrapped(|ui| {
            if k::chip(ui, "Open subtitle…", false).clicked() {
                if let Some(p) = rfd::FileDialog::new().add_filter("Subtitles", media::SUB_EXTS).pick_file() {
                    self.load_subtitle_file(&p);
                }
            }
            if !self.subs.is_empty() && k::chip(ui, "Clear", false).clicked() {
                self.subs.clear();
                self.sub_name.clear();
            }
        });
        let embedded = self.info().map(|i| i.subtitles.clone()).unwrap_or_default();
        if !embedded.is_empty() {
            k::section(ui, "EMBEDDED TRACKS");
            for (i, t) in embedded.iter().enumerate() {
                if k::chip(ui, &t.label(i), false).clicked() {
                    if let (Some(tools), Some(c)) = (self.tools.clone(), self.current.as_ref()) {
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
        k::section(ui, "CUE NAVIGATION");
        ui.horizontal(|ui| {
            if k::chip(ui, "◀ Prev line (Q)", false).clicked() {
                self.subtitle_scroll(false);
            }
            if k::chip(ui, "Next line (W) ▶", false).clicked() {
                self.subtitle_scroll(true);
            }
        });
        k::section(ui, "SYNC & SPEED");
        ui.horizontal(|ui| {
            if k::chip(ui, "−0.1 s", false).on_hover_text("Z").clicked() {
                self.nudge_sub_delay(-0.1);
            }
            ui.label(RichText::new(format!("{:+.1} s", self.sub_delay)).monospace().strong());
            if k::chip(ui, "+0.1 s", false).on_hover_text("X").clicked() {
                self.nudge_sub_delay(0.1);
            }
            if k::chip(ui, "Reset", false).clicked() {
                self.sub_delay = 0.0;
            }
        });
        ui.horizontal_wrapped(|ui| {
            if k::chip(ui, "−0.1%", false).clicked() {
                self.sub_speed = (self.sub_speed - 0.001).clamp(0.5, 2.0);
            }
            ui.label(RichText::new(format!("{:.1}%", self.sub_speed * 100.0)).monospace().strong());
            if k::chip(ui, "+0.1%", false).clicked() {
                self.sub_speed = (self.sub_speed + 0.001).clamp(0.5, 2.0);
            }
            if k::chip(ui, "100%", (self.sub_speed - 1.0).abs() < 1e-4).clicked() {
                self.sub_speed = 1.0;
            }
        });
        if !self.subs.is_empty() {
            k::section(ui, "TRANSCRIPT WORKSPACE");
            let cur_pos = self.pos() * self.sub_speed - self.sub_delay;
            let mut jump_to: Option<f64> = None;
            egui::ScrollArea::vertical().id_salt("sub-transcript").max_height(150.0).show(ui, |ui| {
                for cue in self.subs.iter().take(120) {
                    let active = cur_pos >= cue.start && cur_pos <= cue.end;
                    let text_str = format!("{}  {}", k::fmt_time(cue.start), cue.text.replace('\n', " "));
                    if ui.selectable_label(active, RichText::new(text_str).size(12.0).color(if active { k::text() } else { k::text2() })).clicked() {
                        jump_to = Some(((cue.start + self.sub_delay) / self.sub_speed).max(0.0));
                    }
                }
            });
            if let Some(t) = jump_to {
                self.seek(t);
            }
        }
        k::section(ui, "TYPOGRAPHY & PLATE");
        let mut changed = false;
        changed |= ui
            .add(egui::Slider::new(&mut self.s.sub_scale, m::SUB_SCALE_MIN..=m::SUB_SCALE_MAX).text("Scale").step_by(0.05))
            .changed();
        changed |= ui.add(egui::Slider::new(&mut self.s.sub_bottom, -40.0..=300.0).text("Raise").suffix(" pt")).changed();
        changed |= ui
            .add(egui::Slider::new(&mut self.s.sub_border, m::subtitle_border(0.0)..=m::subtitle_border(100.0)).text("Outline"))
            .changed();
        changed |= k::switch(ui, &mut self.s.sub_background, "Frosted plate behind text").changed();
        ui.horizontal(|ui| {
            ui.label("Ink");
            for (c, name) in [
                ([255, 255, 255], "Pure White"),
                ([229, 229, 234], "Silver"),
                ([161, 161, 166], "Slate"),
                ([29, 29, 31], "Charcoal"),
            ] {
                let (r, resp) = ui.allocate_exact_size(vec2(26.0, 26.0), Sense::click());
                ui.painter().circle_filled(r.center(), 10.5, Color32::from_rgb(c[0], c[1], c[2]));
                ui.painter().circle_stroke(r.center(), 10.5, Stroke::new(1.0_f32, k::border_subtle()));
                if self.s.sub_color == c {
                    ui.painter().circle_stroke(r.center(), 13.0, Stroke::new(1.8_f32, k::text()));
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
        }
        ui.add_space(4.0);
        ui.label(RichText::new("Alt + scroll resizes subtitles; drag vertically on subtitle text to reposition.").size(11.5).color(k::text3()));
    }

    fn settings_sheet(&mut self, ui: &mut Ui) {
        let mut save = false;
        let gap: f32 = 6.0;
        let w3 = ((334.0_f32 - gap * 2.0) / 3.0).floor();
        let w2 = ((334.0_f32 - gap) * 0.5).floor();
        let w4 = ((334.0_f32 - gap * 3.0) / 4.0).floor();

        if let Some(next_tab) = k::segmented_tabs(
            ui,
            Id::new("settings-subtabs"),
            self.settings_tab,
            &[(0u8, "Playback"), (1u8, "Picture"), (2u8, "Controls")],
            30.0,
        ) {
            self.settings_tab = next_tab;
        }
        ui.add_space(6.0);

        match self.settings_tab {
            0 => {
                k::section(ui, "DECODER & HUD");
                ui.horizontal(|ui| {
                    ui.spacing_mut().item_spacing.x = gap;
                    for (hw, name) in [(false, "Software (SW)"), (true, "Hardware (HW)")] {
                        if k::chip_fixed(ui, name, w2, self.s.hw_decode == hw).clicked() && self.s.hw_decode != hw {
                            self.s.hw_decode = hw;
                            let p = self.pos();
                            self.restart_at(p);
                            save = true;
                        }
                    }
                });
                ui.add_space(6.0);
                ui.spacing_mut().slider_width = 175.0;
                let mut idx = self.s.auto_hide_index as f32;
                let label = format!("Auto-hide HUD ({:.1} s)", m::auto_hide_ms(self.s.auto_hide_index) as f64 / 1000.0);
                let slider = egui::Slider::new(&mut idx, 0.0..=m::AUTO_HIDE_MAX_INDEX as f32)
                    .step_by(1.0)
                    .show_value(false)
                    .text(label);
                if ui.add(slider).changed() {
                    self.s.auto_hide_index = idx as u32;
                    save = true;
                }

                k::section(ui, "PLAYBACK & REPEAT");
                save |= ui.add(egui::Slider::new(&mut self.s.seek_step, 1.0..=60.0).text("Jump step").suffix(" s").step_by(1.0)).changed();
                save |= ui.add(egui::Slider::new(&mut self.s.fast_speed, 1.25..=m::SPEED_MAX).text("Hold speed").suffix("×").step_by(0.25)).changed();
                save |= k::switch(ui, &mut self.s.resume_enabled, "Resume where I left off").changed();
                ui.add_space(4.0);
                ui.horizontal(|ui| {
                    ui.spacing_mut().item_spacing.x = gap;
                    for l in [LoopMode::Off, LoopMode::One, LoopMode::All] {
                        if k::chip_fixed(ui, l.label(), w3, self.s.loop_mode == l).clicked() {
                            self.s.loop_mode = l;
                            save = true;
                        }
                    }
                });
                ui.add_space(4.0);
                save |= k::switch(ui, &mut self.s.shuffle, "Shuffle playback order").changed();

                k::section(ui, "SLEEP TIMER");
                ui.horizontal_wrapped(|ui| {
                    for mins in [0u32, 15, 30, 60, 90] {
                        let label = if mins == 0 { "Off".to_string() } else { format!("{mins} min") };
                        if k::chip(ui, &label, self.sleep_minutes == mins).clicked() {
                            self.sleep_minutes = mins;
                            self.sleep_finish_pending = false;
                            self.sleep_until = (mins > 0).then(|| Instant::now() + Duration::from_secs(mins as u64 * 60));
                        }
                    }
                });
                save |= k::switch(ui, &mut self.s.sleep_finish_current, "Finish current video before pausing").changed();
                if self.sleep_finish_pending {
                    ui.label(RichText::new("Will pause when the current video finishes").color(k::text()));
                } else if let Some(t) = self.sleep_until {
                    let left = t.saturating_duration_since(Instant::now()).as_secs_f64();
                    ui.label(RichText::new(format!("Pausing in {}", k::fmt_time(left))).color(k::text2()));
                }
            }
            1 => {
                k::section(ui, "APPEARANCE");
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

                k::section(ui, "GEOMETRY & ASPECT");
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
                ui.horizontal(|ui| {
                    if ui.add(egui::Slider::new(&mut self.zoom, m::ZOOM_MIN..=m::ZOOM_MAX).text("Zoom").logarithmic(true)).changed() {
                        self.zoom = m::clamp_zoom(self.zoom);
                    }
                    if k::chip(ui, "Reset", false).clicked() {
                        self.zoom = 1.0;
                        self.pan = Vec2::ZERO;
                    }
                });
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
                    let p = self.pos();
                    self.restart_at(p);
                }

                k::section(ui, "PICTURE ENHANCEMENT");
                let before_video = (self.s.sharpen, self.s.denoise, self.s.hq_scaling);
                k::switch(ui, &mut self.s.hq_scaling, "High-quality Lanczos scaling");
                k::switch(ui, &mut self.s.sharpen, "Sharpen detail");
                k::switch(ui, &mut self.s.denoise, "Denoise grain");
                if before_video != (self.s.sharpen, self.s.denoise, self.s.hq_scaling) {
                    commit = true;
                    save = true;
                }
                ui.spacing_mut().slider_width = 175.0;
                commit |= committed(&ui.add(egui::Slider::new(&mut self.tune.brightness, -0.4..=0.4).text("Brightness")));
                commit |= committed(&ui.add(egui::Slider::new(&mut self.tune.contrast, 0.5..=2.0).text("Contrast")));
                commit |= committed(&ui.add(egui::Slider::new(&mut self.tune.saturation, 0.0..=3.0).text("Saturation")));
                commit |= committed(&ui.add(egui::Slider::new(&mut self.tune.gamma, 0.5..=2.0).text("Gamma")));
                if k::chip(ui, "Reset picture", false).clicked() {
                    self.tune = VideoTune::default();
                    commit = true;
                }
                if commit && !self.is_demo() {
                    let p = self.pos();
                    self.restart_at(p);
                }
                if commit && self.is_demo() {
                    self.toast("Picture filters apply to local/stream files".into());
                }
            }
            _ => {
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
                if k::chip_fixed(ui, "Restore default gestures", 334.0, false).clicked() {
                    self.s.gestures = m::DEFAULT_GESTURES;
                    save = true;
                }

                k::section(ui, "KEYBOARD SHORTCUTS");
                ui.label(
                    RichText::new(
                        "Space/K play · ←/→ jump · ↑/↓ vol · [ ] speed · . , frame step · A loop · S snap · F fullscreen · M mute · L lock · C subs · Z/X sub sync · Q/W cues · N/P track · B sidebar · I info · E audio · 0-9 jump %",
                    )
                    .size(11.5)
                    .color(k::text3()),
                );
            }
        }

        if save {
            self.s.save();
        }
    }

    fn info_sheet(&mut self, ui: &mut Ui) {
        let Some(c) = &self.current else { return };
        let mut rows: Vec<(String, String)> = vec![
            ("Title".into(), c.title.clone()),
            ("Edition".into(), "GX Player Desktop (GRAVIT)".into()),
        ];
        if c.demo {
            rows.push(("Source".into(), "Built-in Reference Reel".into()));
            rows.push(("Resolution".into(), "1280 × 720".into()));
            rows.push(("Frame rate".into(), "30 fps".into()));
            rows.push(("Length".into(), k::fmt_time(crate::demo::DURATION)));
        } else {
            rows.push(("File".into(), c.source.clone()));
            if let Some(i) = &c.info {
                rows.push(("Container".into(), i.container.clone()));
                rows.push(("Length".into(), k::fmt_time(i.duration)));
                if i.width > 0 {
                    rows.push(("Resolution".into(), format!("{} × {}", i.width, i.height)));
                    rows.push(("Frame rate".into(), format!("{:.3} fps", i.fps)));
                    rows.push(("Video".into(), i.video_codec.clone()));
                }
                if i.bit_rate > 0 {
                    rows.push(("Bit rate".into(), format!("{:.0} kb/s", i.bit_rate as f64 / 1000.0)));
                }
                for (n, a) in i.audio.iter().enumerate() {
                    rows.push((format!("Audio {}", n + 1), a.label(n)));
                }
                for (n, s) in i.subtitles.iter().enumerate() {
                    rows.push((format!("Subtitle {}", n + 1), s.label(n)));
                }
            }
            let dec = if self.s.hw_decode { "Hardware (HW)" } else { "Software (SW)" };
            rows.push(("Decoder".into(), dec.into()));
            if let Some(f) = &self.shown {
                rows.push(("Rendered".into(), format!("{} × {}", f.w, f.h)));
            }
        }
        k::bento_frame().show(ui, |ui| {
            egui::Grid::new("info-grid").num_columns(2).spacing([12.0, 8.0]).show(ui, |ui| {
                for (key, value) in rows {
                    ui.label(RichText::new(key).size(12.5).color(k::text2()));
                    ui.add(egui::Label::new(RichText::new(value).size(12.5).monospace().color(k::text())).wrap());
                    ui.end_row();
                }
            });
        });

        let cur_key = c.source.clone();
        let chapters = c.info.as_ref().map(|i| i.chapters.clone()).unwrap_or_default();
        if !chapters.is_empty() {
            k::section(ui, "CHAPTERS");
            let mut jump: Option<f64> = None;
            for ch in &chapters {
                if k::chip(ui, &format!("{}  {}", k::fmt_time(ch.start), ch.title), false).clicked() {
                    jump = Some(ch.start);
                }
            }
            if let Some(t) = jump {
                self.seek(t);
            }
        }
        k::section(ui, "BOOKMARKS");
        if k::chip(ui, &format!("+ Bookmark {}", k::fmt_time(self.pos())), true).clicked() {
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
                if k::chip(ui, "×", false).clicked() {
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
