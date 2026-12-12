//! Apple-inspired Cinema Ambient Video Light: linear-light sampling, baked-bar detection,
//! critically-damped spring transitions, and GPU-filtered dithered lightmaps.

use eframe::egui::{self, pos2, Color32, ColorImage, Rect, TextureHandle, TextureOptions};
use std::sync::OnceLock;

pub const COLS: usize = 12;
pub const ROWS: usize = 8;
pub const CELLS: usize = COLS * ROWS;

const SAMPLE_W: usize = 24;
const SAMPLE_H: usize = 16;
const LIGHTMAP_MAX_SIDE: usize = 128;
const LIGHTMAP_MIN_SIDE: usize = 48;
const BLACK_BAR_PIXEL_MAX: f32 = 22.0;

#[derive(Clone, Copy, Debug)]
pub struct AmbientSample {
    /// Linear-light RGB (`0.0..=1.0`) arranged row-major `[ROWS][COLS]`.
    pub grid: [[f32; 3]; CELLS],
    /// Detected symmetric baked-in black bar fractions `[left, top, right, bottom]` in `0.0..=0.40`.
    pub insets: [f32; 4],
    /// Whether this frame contained enough luminance to trust updating `insets`.
    pub valid_bounds: bool,
}

impl Default for AmbientSample {
    fn default() -> Self {
        Self {
            grid: [[0.0; 3]; CELLS],
            insets: [0.0; 4],
            valid_bounds: false,
        }
    }
}

fn srgb_lut() -> &'static [f32; 256] {
    static LUT: OnceLock<[f32; 256]> = OnceLock::new();
    LUT.get_or_init(|| {
        let mut t = [0.0_f32; 256];
        for (i, slot) in t.iter_mut().enumerate() {
            let x = i as f32 / 255.0;
            *slot = if x <= 0.04045 {
                x / 12.92
            } else {
                ((x + 0.055) / 1.055).powf(2.4)
            };
        }
        t
    })
}

#[inline]
pub fn srgb_u8_to_linear(v: u8) -> f32 {
    srgb_lut()[v as usize]
}

#[inline]
pub fn linear_to_srgb(c: f32) -> f32 {
    let c = c.clamp(0.0, 1.0);
    if c <= 0.0031308 {
        c * 12.92
    } else {
        1.055 * c.powf(1.0 / 2.4) - 0.055
    }
}

#[inline]
fn smoothstep(edge0: f32, edge1: f32, x: f32) -> f32 {
    let t = ((x - edge0) / (edge1 - edge0)).clamp(0.0, 1.0);
    t * t * (3.0 - 2.0 * t)
}

#[inline]
fn linear_luma(rgb: [f32; 3]) -> f32 {
    0.2126 * rgb[0] + 0.7152 * rgb[1] + 0.0722 * rgb[2]
}

/// Static Interleaved Gradient Noise (`-0.5..=0.5`) to eliminate 8-bit contour banding
/// on dark cinema backdrops without temporal shimmer.
#[inline]
fn static_dither(x: usize, y: usize) -> f32 {
    let fx = x as f32;
    let fy = y as f32;
    (52.982_918 * (0.06711056 * fx + 0.00583715 * fy).fract()).fract() - 0.5
}

/// Applies restrained Apple-style color calibration in linear light:
/// silences compression noise in near-black regions, gently purifies chromatic hues
/// without shifting hue or tinting neutral grays, and softens harsh pure-white glare.
fn calibrate_linear_rgb(rgb: [f32; 3]) -> [f32; 3] {
    let y = linear_luma(rgb);
    if y <= 1e-6 {
        return [0.0; 3];
    }
    let dark_gate = smoothstep(0.0018, 0.016, y);
    let max_c = rgb[0].max(rgb[1]).max(rgb[2]);
    let min_c = rgb[0].min(rgb[1]).min(rgb[2]);
    let sat = (max_c - min_c) / max_c.max(1e-4);

    // Keep grays/monochrome strictly neutral; gently refine chromatic hues like Apple TV ambient light.
    let boost = 1.0 + 0.18 * smoothstep(0.04, 0.24, sat);
    let mut d = [rgb[0] - y, rgb[1] - y, rgb[2] - y];
    let mut scale = boost;
    for &dc in &d {
        let cand = y + dc * scale;
        if cand < 0.0 && dc < -1e-6 {
            scale = scale.min((-y / dc).max(0.0));
        } else if cand > 1.0 && dc > 1e-6 {
            scale = scale.min(((1.0 - y) / dc).max(0.0));
        }
    }
    for c in &mut d {
        *c *= scale;
    }

    // Velvety highlight shoulder softens glaring whites into serene studio bloom.
    let luma_scale = (1.0 / (1.0 + 0.34 * y)) * dark_gate;
    [
        ((y + d[0]) * luma_scale).clamp(0.0, 1.0),
        ((y + d[1]) * luma_scale).clamp(0.0, 1.0),
        ((y + d[2]) * luma_scale).clamp(0.0, 1.0),
    ]
}

fn detect_symmetric_bars(w: usize, h: usize, rgba: &[u8]) -> ([f32; 4], bool) {
    let mut row_bright = [0usize; SAMPLE_H];
    let mut row_edge_max = [0.0_f32; SAMPLE_H];
    let mut col_bright = [0usize; SAMPLE_W];
    let mut col_edge_max = [0.0_f32; SAMPLE_W];
    let mut total_peak = 0.0_f32;

    for iy in 0..SAMPLE_H {
        let v = (iy as f32 + 0.5) / SAMPLE_H as f32;
        let py = ((v * h as f32) as usize).min(h - 1);
        for ix in 0..SAMPLE_W {
            let u = (ix as f32 + 0.5) / SAMPLE_W as f32;
            let px = ((u * w as f32) as usize).min(w - 1);
            let idx = (py * w + px) * 4;
            let mc = rgba[idx].max(rgba[idx + 1]).max(rgba[idx + 2]) as f32;
            total_peak = total_peak.max(mc);
            if mc > BLACK_BAR_PIXEL_MAX {
                row_bright[iy] += 1;
                col_bright[ix] += 1;
            }
            if !(SAMPLE_W / 4..(3 * SAMPLE_W) / 4).contains(&ix) {
                row_edge_max[iy] = row_edge_max[iy].max(mc);
            }
            if !(SAMPLE_H / 4..(3 * SAMPLE_H) / 4).contains(&iy) {
                col_edge_max[ix] = col_edge_max[ix].max(mc);
            }
        }
    }

    if total_peak <= 28.0 {
        return ([0.0; 4], false);
    }

    let is_black_row =
        |iy: usize| (row_bright[iy] as f32 / SAMPLE_W as f32) <= 0.09 && row_edge_max[iy] <= 24.0;
    let is_black_col =
        |ix: usize| (col_bright[ix] as f32 / SAMPLE_H as f32) <= 0.09 && col_edge_max[ix] <= 24.0;

    let max_bar_rows = SAMPLE_H / 3;
    let mut top = 0usize;
    while top < max_bar_rows && is_black_row(top) {
        top += 1;
    }
    let mut bot = 0usize;
    while bot < max_bar_rows && is_black_row(SAMPLE_H - 1 - bot) {
        bot += 1;
    }
    let (top_inset, bot_inset) = if top >= 1 && bot >= 1 && (top as isize - bot as isize).abs() <= 2
    {
        (top as f32 / SAMPLE_H as f32, bot as f32 / SAMPLE_H as f32)
    } else {
        (0.0, 0.0)
    };

    let max_bar_cols = SAMPLE_W / 3;
    let mut left = 0usize;
    while left < max_bar_cols && is_black_col(left) {
        left += 1;
    }
    let mut right = 0usize;
    while right < max_bar_cols && is_black_col(SAMPLE_W - 1 - right) {
        right += 1;
    }
    let (left_inset, right_inset) =
        if left >= 1 && right >= 1 && (left as isize - right as isize).abs() <= 2 {
            (
                left as f32 / SAMPLE_W as f32,
                right as f32 / SAMPLE_W as f32,
            )
        } else {
            (0.0, 0.0)
        };

    ([left_inset, top_inset, right_inset, bot_inset], true)
}

/// Samples a `COLS x ROWS` calibrated linear-light field from an RGBA8 video frame,
/// automatically cropping out symmetric baked-in letterbox/pillarbox black bars.
pub fn sample_frame(w: usize, h: usize, rgba: &[u8]) -> AmbientSample {
    if w == 0 || h == 0 || rgba.len() < w * h * 4 {
        return AmbientSample::default();
    }

    let (insets, valid_bounds) = detect_symmetric_bars(w, h, rgba);
    let u0 = insets[0];
    let v0 = insets[1];
    let uw = (1.0 - insets[0] - insets[2]).max(0.25);
    let vh = (1.0 - insets[1] - insets[3]).max(0.25);

    let mut sum = [[0.0_f32; 3]; CELLS];
    let mut weight = [0.0_f32; CELLS];

    for iy in 0..SAMPLE_H {
        let ty = (iy as f32 + 0.5) / SAMPLE_H as f32;
        let v = v0 + ty * vh;
        let py = ((v * h as f32) as usize).min(h - 1);
        let gy = ty * (ROWS - 1) as f32;
        let y0 = (gy.floor() as usize).min(ROWS - 1);
        let y1 = (y0 + 1).min(ROWS - 1);
        let fy = gy - gy.floor();

        for ix in 0..SAMPLE_W {
            let tx = (ix as f32 + 0.5) / SAMPLE_W as f32;
            let u = u0 + tx * uw;
            let px = ((u * w as f32) as usize).min(w - 1);
            let idx = (py * w + px) * 4;

            let r = srgb_u8_to_linear(rgba[idx]);
            let g = srgb_u8_to_linear(rgba[idx + 1]);
            let b = srgb_u8_to_linear(rgba[idx + 2]);

            let gx = tx * (COLS - 1) as f32;
            let x0 = (gx.floor() as usize).min(COLS - 1);
            let x1 = (x0 + 1).min(COLS - 1);
            let fx = gx - gx.floor();

            let weights = [
                (y0 * COLS + x0, (1.0 - fx) * (1.0 - fy)),
                (y0 * COLS + x1, fx * (1.0 - fy)),
                (y1 * COLS + x0, (1.0 - fx) * fy),
                (y1 * COLS + x1, fx * fy),
            ];
            for (cell, cw) in weights {
                sum[cell][0] += r * cw;
                sum[cell][1] += g * cw;
                sum[cell][2] += b * cw;
                weight[cell] += cw;
            }
        }
    }

    let mut grid = [[0.0_f32; 3]; CELLS];
    for i in 0..CELLS {
        let w_cell = weight[i];
        if w_cell > 1e-4 {
            grid[i] =
                calibrate_linear_rgb([sum[i][0] / w_cell, sum[i][1] / w_cell, sum[i][2] / w_cell]);
        }
    }

    // Two light 3x3 separable passes melt adjacent patches into one silky Apple studio wash.
    let mut tmp = [[0.0_f32; 3]; CELLS];
    for _ in 0..2 {
        for y in 0..ROWS {
            for x in 0..COLS {
                let xl = x.saturating_sub(1);
                let xr = (x + 1).min(COLS - 1);
                for c in 0..3 {
                    tmp[y * COLS + x][c] = 0.16 * grid[y * COLS + xl][c]
                        + 0.68 * grid[y * COLS + x][c]
                        + 0.16 * grid[y * COLS + xr][c];
                }
            }
        }
        for y in 0..ROWS {
            let yt = y.saturating_sub(1);
            let yb = (y + 1).min(ROWS - 1);
            for x in 0..COLS {
                for c in 0..3 {
                    grid[y * COLS + x][c] = 0.16 * tmp[yt * COLS + x][c]
                        + 0.68 * tmp[y * COLS + x][c]
                        + 0.16 * tmp[yb * COLS + x][c];
                }
            }
        }
    }

    AmbientSample {
        grid,
        insets,
        valid_bounds,
    }
}

/// Generates a calm, monochrome studio-silver ambient halo synchronized with the Reference Studio Reel.
pub fn demo_sample(pos: f64) -> AmbientSample {
    let mut grid = [[0.0_f32; 3]; CELLS];
    let t = pos as f32;
    for y in 0..ROWS {
        let ny = y as f32 / (ROWS - 1) as f32 - 0.5;
        for x in 0..COLS {
            let nx = x as f32 / (COLS - 1) as f32 - 0.5;
            let wave = ((t * 0.45 + nx * 2.1).sin() * (t * 0.30 + ny * 1.6).cos()) * 0.5 + 0.5;
            let luma = 0.022 + 0.036 * wave;
            // Subtle cool studio silver tint (`#DCE2EB` balanced in linear light)
            grid[y * COLS + x] = [luma * 0.94, luma * 0.98, luma * 1.06];
        }
    }
    AmbientSample {
        grid,
        insets: [0.0; 4],
        valid_bounds: true,
    }
}

#[inline]
fn sample_grid_bilinear(grid: &[[f32; 3]; CELLS], u: f32, v: f32) -> [f32; 3] {
    let gx = u.clamp(0.0, 1.0) * (COLS - 1) as f32;
    let gy = v.clamp(0.0, 1.0) * (ROWS - 1) as f32;
    let x0 = (gx.floor() as usize).min(COLS - 1);
    let x1 = (x0 + 1).min(COLS - 1);
    let y0 = (gy.floor() as usize).min(ROWS - 1);
    let y1 = (y0 + 1).min(ROWS - 1);
    let fx = gx - gx.floor();
    let fy = gy - gy.floor();

    let c00 = grid[y0 * COLS + x0];
    let c10 = grid[y0 * COLS + x1];
    let c01 = grid[y1 * COLS + x0];
    let c11 = grid[y1 * COLS + x1];
    let w00 = (1.0 - fx) * (1.0 - fy);
    let w10 = fx * (1.0 - fy);
    let w01 = (1.0 - fx) * fy;
    let w11 = fx * fy;
    [
        c00[0] * w00 + c10[0] * w10 + c01[0] * w01 + c11[0] * w11,
        c00[1] * w00 + c10[1] * w10 + c01[1] * w01 + c11[1] * w11,
        c00[2] * w00 + c10[2] * w10 + c01[2] * w01 + c11[2] * w11,
    ]
}

#[inline]
fn inset_rect(r: Rect, insets: [f32; 4]) -> Rect {
    let w = r.width();
    let h = r.height();
    let left = (r.left() + w * insets[0]).min(r.center().x - 2.0);
    let right = (r.right() - w * insets[2]).max(r.center().x + 2.0);
    let top = (r.top() + h * insets[1]).min(r.center().y - 2.0);
    let bottom = (r.bottom() - h * insets[3]).max(r.center().y + 2.0);
    Rect::from_min_max(pos2(left, top), pos2(right, bottom))
}

fn lightmap_dims(size: egui::Vec2) -> (usize, usize) {
    let w = size.x.max(1.0);
    let h = size.y.max(1.0);
    if w >= h {
        let gh = ((LIGHTMAP_MAX_SIDE as f32 * (h / w)).round() as usize)
            .clamp(LIGHTMAP_MIN_SIDE, LIGHTMAP_MAX_SIDE);
        (LIGHTMAP_MAX_SIDE, gh)
    } else {
        let gw = ((LIGHTMAP_MAX_SIDE as f32 * (w / h)).round() as usize)
            .clamp(LIGHTMAP_MIN_SIDE, LIGHTMAP_MAX_SIDE);
        (gw, LIGHTMAP_MAX_SIDE)
    }
}

/// 5-tap separable Gaussian blur `[0.12, 0.22, 0.32, 0.22, 0.12]` for `Channels` (`3` or `4`).
fn blur_rgba_or_rgb<const C: usize>(
    buf: &mut [[f32; C]],
    tmp: &mut Vec<[f32; C]>,
    w: usize,
    h: usize,
    passes: usize,
) {
    tmp.resize(w * h, [0.0; C]);
    const K: [f32; 5] = [0.12, 0.22, 0.32, 0.22, 0.12];
    for _ in 0..passes {
        for y in 0..h {
            let row = y * w;
            for x in 0..w {
                let mut acc = [0.0_f32; C];
                for (ki, kw) in K.iter().enumerate() {
                    let sx = (x as isize + ki as isize - 2).clamp(0, w as isize - 1) as usize;
                    let src = buf[row + sx];
                    for ch in 0..C {
                        acc[ch] += src[ch] * kw;
                    }
                }
                tmp[row + x] = acc;
            }
        }
        for y in 0..h {
            for x in 0..w {
                let mut acc = [0.0_f32; C];
                for (ki, kw) in K.iter().enumerate() {
                    let sy = (y as isize + ki as isize - 2).clamp(0, h as isize - 1) as usize;
                    let src = tmp[sy * w + x];
                    for ch in 0..C {
                        acc[ch] += src[ch] * kw;
                    }
                }
                buf[y * w + x] = acc;
            }
        }
    }
}

#[inline]
fn apple_gaussian_falloff(dist: f32, spread: f32) -> f32 {
    let nd = dist / spread.max(1.0);
    if nd > 3.0 {
        0.0
    } else {
        0.56 * (-2.6 * nd * nd).exp() + 0.44 * (-0.95 * nd * nd).exp()
    }
}

/// Builds the opaque black-backed GPU-interpolated lightmap strictly for the background behind the
/// video frame (`paint_ambient`). Zero foreground overlay on video, zero Mach bands, and pure `#000000` fade.
pub fn build_glow_image(
    canvas: Rect,
    video: Rect,
    grid: &[[f32; 3]; CELLS],
    insets: [f32; 4],
    vis: f32,
) -> ColorImage {
    let (gw, gh) = lightmap_dims(canvas.size());
    let active = inset_rect(video, insets);
    let aw = active.width().max(1.0);
    let ah = active.height().max(1.0);
    let spread = (canvas.width().max(canvas.height()) * 0.32).clamp(180.0, 460.0);
    let gain = 0.120 * vis.clamp(0.0, 1.0);

    let mut lin = vec![[0.0_f32; 3]; gw * gh];
    for iy in 0..gh {
        let py = canvas.top() + ((iy as f32 + 0.5) / gh as f32) * canvas.height();
        let dy = (video.top() - py).max(py - video.bottom()).max(0.0);
        let v = ((py - active.top()) / ah).clamp(0.0, 1.0);
        for ix in 0..gw {
            let px = canvas.left() + ((ix as f32 + 0.5) / gw as f32) * canvas.width();
            let dx = (video.left() - px).max(px - video.right()).max(0.0);
            let dist = (dx * dx + dy * dy).sqrt();
            let falloff = apple_gaussian_falloff(dist, spread);
            if falloff > 1e-4 {
                let u = ((px - active.left()) / aw).clamp(0.0, 1.0);
                let c = sample_grid_bilinear(grid, u, v);
                let s = falloff * gain;
                lin[iy * gw + ix] = [c[0] * s, c[1] * s, c[2] * s];
            }
        }
    }

    let mut tmp = Vec::new();
    blur_rgba_or_rgb(&mut lin, &mut tmp, gw, gh, 3);

    let mut pixels = Vec::with_capacity(gw * gh);
    for iy in 0..gh {
        for ix in 0..gw {
            let p = lin[iy * gw + ix];
            if p[0] <= 1e-5 && p[1] <= 1e-5 && p[2] <= 1e-5 {
                pixels.push(Color32::BLACK);
            } else {
                let d = static_dither(ix, iy) * 1.15;
                let r = (linear_to_srgb(p[0]) * 255.0 + d).round().clamp(0.0, 255.0) as u8;
                let g = (linear_to_srgb(p[1]) * 255.0 + d).round().clamp(0.0, 255.0) as u8;
                let b = (linear_to_srgb(p[2]) * 255.0 + d).round().clamp(0.0, 255.0) as u8;
                pixels.push(Color32::from_rgb(r, g, b));
            }
        }
    }
    ColorImage::new([gw, gh], pixels)
}

/// Critically damped spring step (`damping_ratio = 1.0`, zero overshoot, continuous velocity).
#[inline]
fn step_critically_damped(
    pos: &mut f32,
    vel: &mut f32,
    target: f32,
    dt: f32,
    response_secs: f32,
) -> bool {
    let omega = std::f32::consts::TAU / response_secs.max(0.08);
    let k = omega * omega;
    let c = 2.0 * omega;
    let h = dt * 0.5;
    for _ in 0..2 {
        let acc = (target - *pos) * k - *vel * c;
        *vel += acc * h;
        *pos += *vel * h;
    }
    if (target - *pos).abs() < 0.0005 && vel.abs() < 0.003 {
        *pos = target;
        *vel = 0.0;
        false
    } else {
        true
    }
}

#[derive(Clone, Copy, PartialEq)]
struct LayoutKey {
    canvas: [i32; 4],
    video: [i32; 4],
}

impl LayoutKey {
    fn from_rects(canvas: Rect, video: Rect) -> Self {
        let q = |v: f32| (v * 2.0).round() as i32;
        Self {
            canvas: [
                q(canvas.left()),
                q(canvas.top()),
                q(canvas.right()),
                q(canvas.bottom()),
            ],
            video: [
                q(video.left()),
                q(video.top()),
                q(video.right()),
                q(video.bottom()),
            ],
        }
    }
}

pub struct AmbientLightState {
    current: [[f32; 3]; CELLS],
    vel: [[f32; 3]; CELLS],
    target: [[f32; 3]; CELLS],
    insets: [f32; 4],
    insets_vel: [f32; 4],
    target_insets: [f32; 4],
    vis: f32,
    vis_vel: f32,
    dirty_glow: bool,
    last_glow_key: Option<LayoutKey>,
    glow_tex: Option<TextureHandle>,
}

impl Default for AmbientLightState {
    fn default() -> Self {
        Self::new()
    }
}

impl AmbientLightState {
    pub fn new() -> Self {
        Self {
            current: [[0.0; 3]; CELLS],
            vel: [[0.0; 3]; CELLS],
            target: [[0.0; 3]; CELLS],
            insets: [0.0; 4],
            insets_vel: [0.0; 4],
            target_insets: [0.0; 4],
            vis: 0.0,
            vis_vel: 0.0,
            dirty_glow: true,
            last_glow_key: None,
            glow_tex: None,
        }
    }

    pub fn reset(&mut self) {
        self.target = [[0.0; 3]; CELLS];
        self.target_insets = [0.0; 4];
        self.vis = 0.0;
        self.vis_vel = 0.0;
        self.dirty_glow = true;
    }

    pub fn set_sample(&mut self, sample: AmbientSample) {
        self.target = sample.grid;
        if sample.valid_bounds {
            self.target_insets = sample.insets;
        }
    }

    /// Advances critically-damped ambient color & fade springs, painting the smooth glow strictly
    /// on the background canvas behind the video rectangle. Requests repaint while actively settling.
    #[allow(clippy::too_many_arguments)]
    pub fn step_and_paint_glow(
        &mut self,
        painter: &egui::Painter,
        canvas: Rect,
        video: Rect,
        ctx: &egui::Context,
        tint: Color32,
        enabled: bool,
        reduce_motion: bool,
    ) {
        let dt = ctx.input(|i| i.stable_dt).clamp(0.001, 0.05);
        let vis_target = if enabled { 1.0 } else { 0.0 };
        let vis_resp = if reduce_motion {
            0.45
        } else if enabled {
            0.40
        } else {
            0.28
        };
        let mut moving =
            step_critically_damped(&mut self.vis, &mut self.vis_vel, vis_target, dt, vis_resp);
        if moving {
            self.dirty_glow = true;
        }

        if self.vis > 0.002 || enabled {
            let color_resp = if reduce_motion { 1.25 } else { 0.58 };
            let mut color_moving = false;
            for i in 0..CELLS {
                for c in 0..3 {
                    color_moving |= step_critically_damped(
                        &mut self.current[i][c],
                        &mut self.vel[i][c],
                        self.target[i][c],
                        dt,
                        color_resp,
                    );
                }
            }
            for s in 0..4 {
                color_moving |= step_critically_damped(
                    &mut self.insets[s],
                    &mut self.insets_vel[s],
                    self.target_insets[s],
                    dt,
                    0.65,
                );
            }
            if color_moving {
                self.dirty_glow = true;
                moving = true;
            }
        }

        if moving {
            ctx.request_repaint();
        }

        if self.vis <= 0.002
            || canvas.width() < 4.0
            || canvas.height() < 4.0
            || video.width() < 2.0
            || video.height() < 2.0
        {
            return;
        }
        if video.contains_rect(canvas.shrink(0.5)) {
            return;
        }

        let key = LayoutKey::from_rects(canvas, video);
        if self.dirty_glow || self.last_glow_key != Some(key) || self.glow_tex.is_none() {
            let img = build_glow_image(canvas, video, &self.current, self.insets, self.vis);
            match &mut self.glow_tex {
                Some(t) => t.set(img, TextureOptions::LINEAR),
                None => {
                    self.glow_tex =
                        Some(ctx.load_texture("ambient-glow", img, TextureOptions::LINEAR))
                }
            }
            self.dirty_glow = false;
            self.last_glow_key = Some(key);
        }

        if let Some(tex) = &self.glow_tex {
            painter.image(
                tex.id(),
                canvas,
                Rect::from_min_max(pos2(0.0, 0.0), pos2(1.0, 1.0)),
                tint,
            );
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use eframe::egui::vec2;

    #[test]
    fn glow_lightmap_has_smooth_outer_fade_and_aspect_accurate_edge_colors() {
        let (w, h) = (32usize, 24usize);
        let mut rgba = vec![0u8; w * h * 4];
        for y in 0..h {
            for x in 0..w {
                let idx = (y * w + x) * 4;
                if x < w / 2 {
                    // Left half warm amber
                    rgba[idx] = 225;
                    rgba[idx + 1] = 115;
                    rgba[idx + 2] = 40;
                } else {
                    // Right half cool cyan
                    rgba[idx] = 40;
                    rgba[idx + 1] = 180;
                    rgba[idx + 2] = 235;
                }
                rgba[idx + 3] = 255;
            }
        }
        let sample = sample_frame(w, h, &rgba);
        assert!(sample.valid_bounds);
        // Left grid columns warm (R > B); right grid columns cool (B > R)
        let left_cell = sample.grid[3 * COLS];
        let right_cell = sample.grid[3 * COLS + (COLS - 1)];
        assert!(
            left_cell[0] > left_cell[2],
            "left edge must lean warm amber: {left_cell:?}"
        );
        assert!(
            right_cell[2] > right_cell[0],
            "right edge must lean cool cyan: {right_cell:?}"
        );

        let canvas = Rect::from_min_size(pos2(0.0, 0.0), vec2(1280.0, 720.0));
        let video = Rect::from_min_size(pos2(240.0, 110.0), vec2(800.0, 500.0));
        let img = build_glow_image(canvas, video, &sample.grid, sample.insets, 1.0);
        assert!(img.size[0] == LIGHTMAP_MAX_SIDE && img.size[1] >= LIGHTMAP_MIN_SIDE);

        let mid_y = img.size[1] / 2;
        let near_left = img.pixels[mid_y * img.size[0] + (img.size[0] * 17 / 100)];
        let near_right = img.pixels[mid_y * img.size[0] + (img.size[0] * 83 / 100)];
        assert!(
            near_left.r() > near_left.b() + 12,
            "left halo must glow warm amber: {near_left:?}"
        );
        assert!(
            near_right.b() > near_right.r() + 12,
            "right halo must glow cool cyan: {near_right:?}"
        );

        // Far corner fades smoothly toward pure dark obsidian without abrupt banding or high-alpha washout.
        let corner = img.pixels[0];
        assert!(corner.r() < near_left.r() && corner.b() < near_right.b());
        assert_eq!(corner.a(), 255);
    }

    #[test]
    fn baked_letterbox_detection_feeds_background_glow_cleanly() {
        // Baked-in black bars (including legal TV black RGB=16) do not muddy movie ambient color.
        let (w, h) = (32usize, 24usize);
        let mut rgba = vec![0u8; w * h * 4];
        for y in 0..h {
            for x in 0..w {
                let idx = (y * w + x) * 4;
                if y < 4 || y >= h - 4 {
                    rgba[idx] = 16;
                    rgba[idx + 1] = 16;
                    rgba[idx + 2] = 16;
                } else {
                    rgba[idx] = 40;
                    rgba[idx + 1] = 150;
                    rgba[idx + 2] = 240;
                }
                rgba[idx + 3] = 255;
            }
        }
        let sample = sample_frame(w, h, &rgba);
        assert!(sample.valid_bounds);
        assert!(
            sample.insets[1] > 0.1 && sample.insets[3] > 0.1,
            "expected letterbox bars detected: {:?}",
            sample.insets
        );
        let top_cell = sample.grid[COLS / 2];
        assert!(
            top_cell[2] > top_cell[0] * 2.0 && top_cell[2] > 0.25,
            "expected clean ocean blue: {top_cell:?}"
        );

        let canvas = Rect::from_min_size(pos2(0.0, 0.0), vec2(1280.0, 720.0));
        let video = Rect::from_min_size(pos2(240.0, 110.0), vec2(800.0, 500.0));
        let glow = build_glow_image(canvas, video, &sample.grid, sample.insets, 1.0);
        let left_margin = glow.pixels[(glow.size[1] / 2) * glow.size[0] + (glow.size[0] / 8)];
        assert!(
            left_margin.b() > left_margin.r() + 10,
            "background margin should glow clean ocean blue even with baked bars: {left_margin:?}"
        );
    }

    #[test]
    fn dark_scenes_stay_obsidian_black_and_springs_settle_smoothly() {
        let mut rgba = vec![0u8; 16 * 12 * 4];
        for px in rgba.as_chunks_mut::<4>().0 {
            px[0] = 6;
            px[1] = 6;
            px[2] = 7;
            px[3] = 255;
        }
        let dark = sample_frame(16, 12, &rgba);
        assert!(!dark.valid_bounds);
        assert!(dark
            .grid
            .iter()
            .all(|c| c[0] < 0.001 && c[1] < 0.001 && c[2] < 0.001));

        // Critically damped spring converges cleanly with zero overshoot.
        let mut pos = 0.0_f32;
        let mut vel = 0.0_f32;
        for _ in 0..80 {
            step_critically_damped(&mut pos, &mut vel, 1.0, 0.016, 0.48);
            assert!(
                (0.0..=1.0001).contains(&pos),
                "critically damped spring must not overshoot: {pos}"
            );
        }
        assert!((pos - 1.0).abs() < 0.01);
    }
}
