use std::collections::HashMap;

use eframe::egui;
use eframe::egui::epaint::{ClippedPrimitive, ImageData, Primitive};
use eframe::egui::os::OperatingSystem;
use eframe::egui::{Color32, TextureId, TexturesDelta, Theme, Vec2};
use egui_kittest::{Harness, OsThreshold, SnapshotOptions, TestRenderer};
use image::RgbaImage;
use playx::app::PlayerApp;
use playx::settings::HomeViewTab;

/// Deterministic pure-CPU egui mesh rasterizer for headless `egui_kittest` image snapshots.
/// Avoids GPU driver variance and works identically on local Windows machines and CI runners.
#[derive(Default)]
struct SoftwareTestRenderer {
    textures: HashMap<TextureId, (usize, usize, Vec<Color32>)>,
}

impl SoftwareTestRenderer {
    fn sample(&self, id: TextureId, u: f32, v: f32) -> Color32 {
        let Some((tw, th, pixels)) = self.textures.get(&id) else {
            return Color32::WHITE;
        };
        if *tw == 0 || *th == 0 || pixels.is_empty() {
            return Color32::WHITE;
        }
        let x = ((u.fract() + 1.0).fract() * (*tw as f32 - 0.001)).floor() as usize;
        let y = ((v.fract() + 1.0).fract() * (*th as f32 - 0.001)).floor() as usize;
        pixels[y.min(th - 1) * *tw + x.min(tw - 1)]
    }
}

#[inline]
fn mul_c32(a: Color32, b: Color32) -> [f32; 4] {
    [
        (a.r() as f32 * b.r() as f32) / (255.0 * 255.0),
        (a.g() as f32 * b.g() as f32) / (255.0 * 255.0),
        (a.b() as f32 * b.b() as f32) / (255.0 * 255.0),
        (a.a() as f32 * b.a() as f32) / (255.0 * 255.0),
    ]
}

impl TestRenderer for SoftwareTestRenderer {
    fn handle_delta(&mut self, delta: &mut TexturesDelta) {
        for (id, image_deltas) in &delta.set {
            for image_delta in image_deltas {
                let (pw, ph, src_pixels): (usize, usize, Vec<Color32>) = match &image_delta.image {
                    ImageData::Color(c) => (c.width(), c.height(), c.pixels.clone()),
                };
                if let Some([ox, oy]) = image_delta.pos {
                    if let Some((tw, th, existing)) = self.textures.get_mut(id) {
                        for py in 0..ph {
                            let dy = oy + py;
                            if dy >= *th {
                                continue;
                            }
                            for px in 0..pw {
                                let dx = ox + px;
                                if dx < *tw {
                                    existing[dy * *tw + dx] = src_pixels[py * pw + px];
                                }
                            }
                        }
                    }
                } else {
                    self.textures.insert(*id, (pw, ph, src_pixels));
                }
            }
        }
        for id in &delta.free {
            self.textures.remove(id);
        }
        delta.clear();
    }

    fn render(
        &mut self,
        ctx: &egui::Context,
        output: &egui::FullOutput,
    ) -> Result<RgbaImage, String> {
        let ppp = output.pixels_per_point.max(1.0);
        let rect = ctx.content_rect();
        let w = (rect.width() * ppp).round().max(1.0) as usize;
        let h = (rect.height() * ppp).round().max(1.0) as usize;
        let mut buf = vec![0.0_f32; w * h * 4];
        for px in buf.as_chunks_mut::<4>().0 {
            px[3] = 1.0;
        }

        let primitives: Vec<ClippedPrimitive> = ctx.tessellate(output.shapes.clone(), ppp);
        for ClippedPrimitive {
            clip_rect,
            primitive,
        } in primitives
        {
            let Primitive::Mesh(mesh) = primitive else {
                continue;
            };
            let cx0 = (clip_rect.min.x * ppp).floor().max(0.0) as usize;
            let cy0 = (clip_rect.min.y * ppp).floor().max(0.0) as usize;
            let cx1 = (clip_rect.max.x * ppp).ceil().min(w as f32).max(0.0) as usize;
            let cy1 = (clip_rect.max.y * ppp).ceil().min(h as f32).max(0.0) as usize;
            if cx0 >= cx1 || cy0 >= cy1 {
                continue;
            }
            for tri in mesh.indices.as_chunks::<3>().0 {
                let v0 = mesh.vertices[tri[0] as usize];
                let v1 = mesh.vertices[tri[1] as usize];
                let v2 = mesh.vertices[tri[2] as usize];
                let x0 = v0.pos.x * ppp;
                let y0 = v0.pos.y * ppp;
                let x1 = v1.pos.x * ppp;
                let y1 = v1.pos.y * ppp;
                let x2 = v2.pos.x * ppp;
                let y2 = v2.pos.y * ppp;

                let area = (x1 - x0) * (y2 - y0) - (x2 - x0) * (y1 - y0);
                if area.abs() < 1e-4 {
                    continue;
                }
                let inv_area = 1.0 / area;

                let min_x = (x0.min(x1).min(x2).floor() as isize).max(cx0 as isize) as usize;
                let max_x = (x0.max(x1).max(x2).ceil() as isize).min(cx1 as isize - 1) as usize;
                let min_y = (y0.min(y1).min(y2).floor() as isize).max(cy0 as isize) as usize;
                let max_y = (y0.max(y1).max(y2).ceil() as isize).min(cy1 as isize - 1) as usize;
                if min_x > max_x || min_y > max_y {
                    continue;
                }

                for py in min_y..=max_y {
                    let sy = py as f32 + 0.5;
                    for px in min_x..=max_x {
                        let sx = px as f32 + 0.5;
                        let w0 = ((x1 - sx) * (y2 - sy) - (x2 - sx) * (y1 - sy)) * inv_area;
                        let w1 = ((x2 - sx) * (y0 - sy) - (x0 - sx) * (y2 - sy)) * inv_area;
                        let w2 = 1.0 - w0 - w1;
                        if w0 < -1e-4 || w1 < -1e-4 || w2 < -1e-4 {
                            continue;
                        }
                        let u = v0.uv.x * w0 + v1.uv.x * w1 + v2.uv.x * w2;
                        let v = v0.uv.y * w0 + v1.uv.y * w1 + v2.uv.y * w2;
                        let vr = (v0.color.r() as f32 * w0
                            + v1.color.r() as f32 * w1
                            + v2.color.r() as f32 * w2)
                            .clamp(0.0, 255.0) as u8;
                        let vg = (v0.color.g() as f32 * w0
                            + v1.color.g() as f32 * w1
                            + v2.color.g() as f32 * w2)
                            .clamp(0.0, 255.0) as u8;
                        let vb = (v0.color.b() as f32 * w0
                            + v1.color.b() as f32 * w1
                            + v2.color.b() as f32 * w2)
                            .clamp(0.0, 255.0) as u8;
                        let va = (v0.color.a() as f32 * w0
                            + v1.color.a() as f32 * w1
                            + v2.color.a() as f32 * w2)
                            .clamp(0.0, 255.0) as u8;
                        let tex = self.sample(mesh.texture_id, u, v);
                        let src = mul_c32(Color32::from_rgba_premultiplied(vr, vg, vb, va), tex);
                        let dst_idx = (py * w + px) * 4;
                        let inv_sa = 1.0 - src[3];
                        buf[dst_idx] = src[0] + buf[dst_idx] * inv_sa;
                        buf[dst_idx + 1] = src[1] + buf[dst_idx + 1] * inv_sa;
                        buf[dst_idx + 2] = src[2] + buf[dst_idx + 2] * inv_sa;
                    }
                }
            }
        }

        let mut img = RgbaImage::new(w as u32, h as u32);
        for (idx, px) in img.pixels_mut().enumerate() {
            let base = idx * 4;
            px.0 = [
                (buf[base] * 255.0).round().clamp(0.0, 255.0) as u8,
                (buf[base + 1] * 255.0).round().clamp(0.0, 255.0) as u8,
                (buf[base + 2] * 255.0).round().clamp(0.0, 255.0) as u8,
                255,
            ];
        }
        Ok(img)
    }
}

fn snapshot_opts() -> SnapshotOptions {
    SnapshotOptions::new()
        .threshold(OsThreshold::new(0.8).windows(0.8))
        .max_failed_pixels(OsThreshold::new(20).windows(20))
}

fn run_home_snapshot(name: &str, tab: HomeViewTab) {
    let ctx = egui::Context::default();
    let mut app = PlayerApp::new_for_test(&ctx);
    app.seed_snapshot_items_for_test();
    app.set_home_tab_for_test(tab);
    let mut harness = Harness::builder()
        .renderer(SoftwareTestRenderer::default())
        .with_size(Vec2::new(1280.0, 720.0))
        .with_theme(Theme::Dark)
        .with_os(OperatingSystem::Windows)
        .build_ui_state(
            |ui, state: &mut (PlayerApp, bool)| {
                if !state.1 {
                    playx::ui_kit::setup_style(ui.ctx());
                    state.1 = true;
                    ui.ctx().request_repaint();
                    return;
                }
                state.0.ui_headless(ui);
            },
            (app, false),
        );
    harness.run_steps(3);
    harness.snapshot_options(name, &snapshot_opts());
}

#[test]
fn snapshot_home() {
    run_home_snapshot("phase4_home", HomeViewTab::Explorer);
}

#[test]
fn snapshot_library() {
    run_home_snapshot("phase4_library", HomeViewTab::AllVideos);
}

#[test]
fn snapshot_settings() {
    run_home_snapshot("phase4_settings", HomeViewTab::Settings);
}

#[test]
fn snapshot_together() {
    run_home_snapshot("phase4_together", HomeViewTab::WatchTogether);
}

#[test]
fn snapshot_player_hud() {
    let ctx = egui::Context::default();
    let mut app = PlayerApp::new_for_test(&ctx);
    app.open_demo_player_for_test();
    app.seek_for_test(5.0);
    let mut harness = Harness::builder()
        .renderer(SoftwareTestRenderer::default())
        .with_size(Vec2::new(1280.0, 720.0))
        .with_theme(Theme::Dark)
        .with_os(OperatingSystem::Windows)
        .build_ui_state(
            |ui, state: &mut (PlayerApp, bool)| {
                if !state.1 {
                    playx::ui_kit::setup_style(ui.ctx());
                    state.1 = true;
                    ui.ctx().request_repaint();
                    return;
                }
                state.0.ui_headless(ui);
            },
            (app, false),
        );
    harness.run_steps(3);
    harness.snapshot_options("phase4_player_hud", &snapshot_opts());
}
