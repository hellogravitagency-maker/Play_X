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
const LIGHTMAP_MIN_SIDE: usize = 40;
const RIM_MARGIN_CUTOFF: f32 = 14.0;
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
    let dark_gate = smoothstep(0.0012, 0.012, y);
    let max_c = rgb[0].max(rgb[1]).max(rgb[2]);
    let min_c = rgb[0].min(rgb[1]).min(rgb[2]);
    let sat = (max_c - min_c) / max_c.max(1e-4);

    // Keep grays/monochrome strictly neutral; enrich chromatic hues cleanly.
    let boost = 1.0 + 0.28 * smoothstep(0.03, 0.22, sat);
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

    // Gentle highlight shoulder compresses blinding pure-white into calm studio light.
    let luma_scale = (1.0 / (1.0 + 0.26 * y)) * dark_gate;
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

    // Light 3x3 separable spatial filter smooths single-pixel spikes before temporal easing.
    let mut tmp = [[0.0_f32; 3]; CELLS];
    for y in 0..ROWS {
        for x in 0..COLS {
            let xl = x.saturating_sub(1);
            let xr = (x + 1).min(COLS - 1);
            for c in 0..3 {
                tmp[y * COLS + x][c] = 0.18 * grid[y * COLS + xl][c]
                    + 0.64 * grid[y * COLS + x][c]
                    + 0.18 * grid[y * COLS + xr][c];
            }
        }
    }
    for y in 0..ROWS {
        let yt = y.saturating_sub(1);
        let yb = (y + 1).min(ROWS - 1);
        for x in 0..COLS {
            for c in 0..3 {
                grid[y * COLS + x][c] = 0.18 * tmp[yt * COLS + x][c]
                    + 0.64 * tmp[y * COLS + x][c]
                    + 0.18 * tmp[yb * COLS + x][c];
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
fn dual_gaussian_falloff(dist: f32, spread: f32) -> f32 {
    let nd = dist / spread.max(1.0);
    if nd > 2.8 {
        0.0
    } else {
        0.68 * (-3.4 * nd * nd).exp() + 0.32 * (-1.15 * nd * nd).exp()
    }
}

/// Builds the opaque black-backed GPU-interpolated lightmap behind the video frame (`paint_ambient`).
/// Zero alpha premultiplication loss, zero Mach bands, and pure `#000000` outer fade.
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
    let spread = (canvas.width().max(canvas.height()) * 0.26).clamp(150.0, 360.0);
    let gain = 0.145 * vis.clamp(0.0, 1.0);

    let mut lin = vec![[0.0_f32; 3]; gw * gh];
    for iy in 0..gh {
        let py = canvas.top() + ((iy as f32 + 0.5) / gh as f32) * canvas.height();
        let dy = (active.top() - py).max(py - active.bottom()).max(0.0);
        let v = ((py - active.top()) / ah).clamp(0.0, 1.0);
        for ix in 0..gw {
            let px = canvas.left() + ((ix as f32 + 0.5) / gw as f32) * canvas.width();
            let dx = (active.left() - px).max(px - active.right()).max(0.0);
            let dist = (dx * dx + dy * dy).sqrt();
            let falloff = dual_gaussian_falloff(dist, spread);
            if falloff > 1e-4 {
                let u = ((px - active.left()) / aw).clamp(0.0, 1.0);
                let c = sample_grid_bilinear(grid, u, v);
                let s = falloff * gain;
                lin[iy * gw + ix] = [c[0] * s, c[1] * s, c[2] * s];
            }
        }
    }

    let mut tmp = Vec::new();
    blur_rgba_or_rgb(&mut lin, &mut tmp, gw, gh, 2);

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

/// Builds a whisper-clean, transparent-interior rim overlay ONLY for edges that sit flush against
/// the viewport border (`margin < 14px`) or inside detected baked-in black letterbox/pillarbox bars.
/// Returns `None` when the video has clean outer margins and no baked-in bars (keeping video 100% untouched).
pub fn build_rim_image(
    canvas: Rect,
    video: Rect,
    grid: &[[f32; 3]; CELLS],
    insets: [f32; 4],
    vis: f32,
) -> Option<(Rect, ColorImage)> {
    let paint_rect = canvas.intersect(video);
    if paint_rect.width() < 8.0 || paint_rect.height() < 8.0 || vis <= 0.005 {
        return None;
    }

    let m_left = (video.left() - canvas.left()).max(0.0);
    let m_right = (canvas.right() - video.right()).max(0.0);
    let m_top = (video.top() - canvas.top()).max(0.0);
    let m_bottom = (canvas.bottom() - video.bottom()).max(0.0);

    let flush_l = m_left < RIM_MARGIN_CUTOFF && insets[0] <= 0.03;
    let flush_r = m_right < RIM_MARGIN_CUTOFF && insets[2] <= 0.03;
    let flush_t = m_top < RIM_MARGIN_CUTOFF && insets[1] <= 0.03;
    let flush_b = m_bottom < RIM_MARGIN_CUTOFF && insets[3] <= 0.03;
    let has_bars = insets[0] > 0.03 || insets[1] > 0.03 || insets[2] > 0.03 || insets[3] > 0.03;

    if !flush_l && !flush_r && !flush_t && !flush_b && !has_bars {
        return None;
    }

    let (rw, rh) = lightmap_dims(paint_rect.size());
    let active = inset_rect(video, insets);
    let aw = active.width().max(1.0);
    let ah = active.height().max(1.0);
    let spread = (canvas.width().max(canvas.height()) * 0.26).clamp(150.0, 360.0);
    let rim_depth = (canvas.width().min(canvas.height()) * 0.044).clamp(18.0, 34.0);

    let s_l = if flush_l {
        (1.0 - m_left / RIM_MARGIN_CUTOFF).clamp(0.0, 1.0)
    } else {
        0.0
    };
    let s_r = if flush_r {
        (1.0 - m_right / RIM_MARGIN_CUTOFF).clamp(0.0, 1.0)
    } else {
        0.0
    };
    let s_t = if flush_t {
        (1.0 - m_top / RIM_MARGIN_CUTOFF).clamp(0.0, 1.0)
    } else {
        0.0
    };
    let s_b = if flush_b {
        (1.0 - m_bottom / RIM_MARGIN_CUTOFF).clamp(0.0, 1.0)
    } else {
        0.0
    };

    // Premultiplied sRGB channels + alpha `[pr, pg, pb, a]`
    let mut premul = vec![[0.0_f32; 4]; rw * rh];

    for iy in 0..rh {
        let py = paint_rect.top() + ((iy as f32 + 0.5) / rh as f32) * paint_rect.height();
        let dy_bar = (active.top() - py).max(py - active.bottom()).max(0.0);
        let v = ((py - active.top()) / ah).clamp(0.0, 1.0);

        for ix in 0..rw {
            let px = paint_rect.left() + ((ix as f32 + 0.5) / rw as f32) * paint_rect.width();
            let dx_bar = (active.left() - px).max(px - active.right()).max(0.0);
            let u = ((px - active.left()) / aw).clamp(0.0, 1.0);

            if dx_bar > 0.0 || dy_bar > 0.0 {
                // Inside baked-in black bar: match `build_glow_image` intensity seamlessly across the video border.
                let dist = (dx_bar * dx_bar + dy_bar * dy_bar).sqrt();
                let falloff = dual_gaussian_falloff(dist, spread);
                if falloff > 1e-4 {
                    let c = sample_grid_bilinear(grid, u, v);
                    let lum = linear_luma(c);
                    let lum_gate = smoothstep(0.004, 0.04, lum);
                    let s = falloff * 0.145 * vis.clamp(0.0, 1.0) * lum_gate;
                    let pr = linear_to_srgb((c[0] * s).clamp(0.0, 1.0));
                    let pg = linear_to_srgb((c[1] * s).clamp(0.0, 1.0));
                    let pb = linear_to_srgb((c[2] * s).clamp(0.0, 1.0));
                    let a = pr.max(pg).max(pb).clamp(0.0, 1.0);
                    premul[iy * rw + ix] = [pr, pg, pb, a];
                }
            } else {
                // Active movie edge: ultra-slim bezel reflection only on flush viewport edges.
                let edge_w = |d_in: f32, strength: f32| -> f32 {
                    if strength <= 0.0 || d_in >= rim_depth {
                        0.0
                    } else {
                        (1.0 - d_in / rim_depth).powf(2.8) * strength
                    }
                };
                let wl = edge_w((px - paint_rect.left()).max(0.0), s_l);
                let wr = edge_w((paint_rect.right() - px).max(0.0), s_r);
                let wt = edge_w((py - paint_rect.top()).max(0.0), s_t);
                let wb = edge_w((paint_rect.bottom() - py).max(0.0), s_b);
                let bezel = 1.0 - (1.0 - wl) * (1.0 - wr) * (1.0 - wt) * (1.0 - wb);
                if bezel > 1e-3 {
                    let c = sample_grid_bilinear(grid, u, v);
                    let lum = linear_luma(c);
                    let lum_gate = smoothstep(0.008, 0.12, lum);
                    let a = (0.105 * bezel * vis * lum_gate).clamp(0.0, 0.13);
                    let sr = linear_to_srgb(c[0].clamp(0.0, 1.0));
                    let sg = linear_to_srgb(c[1].clamp(0.0, 1.0));
                    let sb = linear_to_srgb(c[2].clamp(0.0, 1.0));
                    premul[iy * rw + ix] = [sr * a, sg * a, sb * a, a];
                }
            }
        }
    }

    let mut tmp = Vec::new();
    blur_rgba_or_rgb(&mut premul, &mut tmp, rw, rh, 1);

    let mut pixels = Vec::with_capacity(rw * rh);
    let mut any_visible = false;
    for iy in 0..rh {
        for ix in 0..rw {
            let p = premul[iy * rw + ix];
            let d = static_dither(ix, iy) * 0.75;
            let a = (p[3] * 255.0 + d).round().clamp(0.0, 255.0) as u8;
            if a == 0 {
                pixels.push(Color32::TRANSPARENT);
            } else {
                any_visible = true;
                let pr = (p[0] * 255.0 + d).round().clamp(0.0, a as f32) as u8;
                let pg = (p[1] * 255.0 + d).round().clamp(0.0, a as f32) as u8;
                let pb = (p[2] * 255.0 + d).round().clamp(0.0, a as f32) as u8;
                pixels.push(Color32::from_rgba_premultiplied(pr, pg, pb, a));
            }
        }
    }

    any_visible.then_some((paint_rect, ColorImage::new([rw, rh], pixels)))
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
    dirty_rim: bool,
    last_glow_key: Option<LayoutKey>,
    last_rim_key: Option<LayoutKey>,
    glow_tex: Option<TextureHandle>,
    rim_tex: Option<TextureHandle>,
    rim_rect: Option<Rect>,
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
            dirty_rim: true,
            last_glow_key: None,
            last_rim_key: None,
            glow_tex: None,
            rim_tex: None,
            rim_rect: None,
        }
    }

    pub fn reset(&mut self) {
        self.target = [[0.0; 3]; CELLS];
        self.target_insets = [0.0; 4];
        self.vis = 0.0;
        self.vis_vel = 0.0;
        self.dirty_glow = true;
        self.dirty_rim = true;
    }

    pub fn set_sample(&mut self, sample: AmbientSample) {
        self.target = sample.grid;
        if sample.valid_bounds {
            self.target_insets = sample.insets;
        }
    }

    /// Advances critically-damped ambient color & fade springs, returning whether the light
    /// is visible (`vis > 0.002`). Requests repaint from `ctx` only while actively settling.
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
            0.42
        } else if enabled {
            0.34
        } else {
            0.24
        };
        let mut moving =
            step_critically_damped(&mut self.vis, &mut self.vis_vel, vis_target, dt, vis_resp);
        if moving {
            self.dirty_glow = true;
            self.dirty_rim = true;
        }

        if self.vis > 0.002 || enabled {
            let color_resp = if reduce_motion { 1.15 } else { 0.48 };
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
                self.dirty_rim = true;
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
        if video.contains_rect(canvas) {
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

    pub fn paint_rim(
        &mut self,
        painter: &egui::Painter,
        canvas: Rect,
        video: Rect,
        ctx: &egui::Context,
        tint: Color32,
        enabled: bool,
    ) {
        if !enabled || self.vis <= 0.002 {
            return;
        }
        let key = LayoutKey::from_rects(canvas, video);
        if self.dirty_rim || self.last_rim_key != Some(key) {
            match build_rim_image(canvas, video, &self.current, self.insets, self.vis) {
                Some((rect, img)) => {
                    match &mut self.rim_tex {
                        Some(t) => t.set(img, TextureOptions::LINEAR),
                        None => {
                            self.rim_tex =
                                Some(ctx.load_texture("ambient-rim", img, TextureOptions::LINEAR))
                        }
                    }
                    self.rim_rect = Some(rect);
                }
                None => {
                    self.rim_rect = None;
                }
            }
            self.dirty_rim = false;
            self.last_rim_key = Some(key);
        }

        if let (Some(tex), Some(rect)) = (&self.rim_tex, self.rim_rect) {
            painter.image(
                tex.id(),
                rect,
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

        // With generous outer margins and no baked bars, the video itself stays 100% untouched.
        assert!(build_rim_image(canvas, video, &sample.grid, sample.insets, 1.0).is_none());
    }

    #[test]
    fn baked_letterbox_detection_and_clean_fullscreen_rim_behave_properly() {
        // 1. Baked-in black bars (including legal TV black RGB=16) do not muddy movie ambient color.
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
        // Fullscreen letterboxed movie: black bars glow cleanly while movie center stays transparent.
        let (_, bar_rim) = build_rim_image(canvas, canvas, &sample.grid, sample.insets, 1.0)
            .expect("letterboxed fullscreen emits rim");
        let top_bar_px = bar_rim.pixels[bar_rim.size[0] / 2];
        let center_px =
            bar_rim.pixels[(bar_rim.size[1] / 2) * bar_rim.size[0] + bar_rim.size[0] / 2];
        assert!(
            top_bar_px.a() > 20,
            "baked black bar should receive ambient glow"
        );
        assert_eq!(
            center_px,
            Color32::TRANSPARENT,
            "active movie center must stay 100% transparent"
        );

        // 2. True edge-to-edge fullscreen video keeps >= 90% of video completely transparent and bezel gentle.
        let (_, fs_rim) = build_rim_image(canvas, canvas, &sample.grid, [0.0; 4], 1.0)
            .expect("fullscreen emits subtle bezel rim");
        let edge_px = fs_rim.pixels[(fs_rim.size[1] / 2) * fs_rim.size[0]];
        let inner_px = fs_rim.pixels[(fs_rim.size[1] / 2) * fs_rim.size[0] + fs_rim.size[0] / 2];
        assert!(
            edge_px.a() > 0 && edge_px.a() <= 36,
            "fullscreen bezel rim must stay subtle (<= 36): {:?}",
            edge_px
        );
        assert_eq!(
            inner_px,
            Color32::TRANSPARENT,
            "fullscreen interior must stay crystal clear"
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
