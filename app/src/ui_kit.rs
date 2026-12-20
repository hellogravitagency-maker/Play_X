//! Echo Calm design system for Play-x Windows (Inter + pure canvas + Echo Indigo accent).

use eframe::egui::{
    self, pos2, vec2, Align2, Color32, ColorImage, FontFamily, FontId, Id, Margin, Mesh, Painter,
    Pos2, Rect, Response, RichText, Sense, Shape, Stroke, StrokeKind, TextStyle, TextureHandle,
    TextureOptions, Ui,
};
use std::f32::consts::PI;
use std::sync::atomic::{AtomicBool, AtomicU32, Ordering};
use std::sync::{Arc, OnceLock};

const BRAND_LOGO_DARK_PNG: &[u8] = include_bytes!("../assets/playx_icon.png");
const BRAND_LOGO_LIGHT_PNG: &[u8] = include_bytes!("../assets/playx_icon_white.png");
const BRAND_MARK_PNG: &[u8] = include_bytes!("../assets/gx_mark.png");
const INTER_VARIABLE_TTF: &[u8] = include_bytes!("../assets/fonts/inter_variable.ttf");

use crate::gx_tokens::{self as tok, colors, elevation, radius, spacing, typography};

static DARK_THEME: AtomicBool = AtomicBool::new(true);
static ACCENT_COLOR: AtomicU32 = AtomicU32::new(0);
static CARD_COLOR: AtomicU32 = AtomicU32::new(0);
static REDUCE_TRANSPARENCY: AtomicBool = AtomicBool::new(false);

#[inline]
fn tok_c(c: [u8; 4]) -> Color32 {
    Color32::from_rgba_unmultiplied(c[0], c[1], c[2], c[3])
}

#[inline]
const fn const_tok_c(c: [u8; 4]) -> Color32 {
    if c[3] == 255 {
        Color32::from_rgb(c[0], c[1], c[2])
    } else {
        // Exact integer premultiplication for compile-time const palette tokens.
        let a = c[3] as u32;
        Color32::from_rgba_premultiplied(
            ((c[0] as u32 * a + 127) / 255) as u8,
            ((c[1] as u32 * a + 127) / 255) as u8,
            ((c[2] as u32 * a + 127) / 255) as u8,
            c[3],
        )
    }
}

const DARK_SIDEBAR: Color32 = Color32::BLACK;
const DARK_SIDEBAR_HOVER: Color32 = Color32::from_rgb(20, 20, 25);
const DARK_CARD: Color32 = Color32::from_rgb(17, 17, 20);
const DARK_CARD_HI: Color32 = Color32::from_rgb(28, 28, 34);
const DARK_SHEET: Color32 = Color32::from_rgb(17, 17, 20);
const DARK_GLASS: Color32 = Color32::from_rgba_premultiplied(18, 18, 22, 232);
const DARK_HUD_GLASS: Color32 = Color32::from_rgba_premultiplied(14, 14, 18, 222);
const DARK_SEPARATOR: Color32 = Color32::from_rgba_premultiplied(20, 20, 20, 20);
const DARK_TRACK: Color32 = Color32::from_rgba_premultiplied(28, 28, 28, 28);

const LIGHT_CARD_BASE: Color32 = Color32::from_rgb(245, 246, 250);

const MONO_LIGHT: Color32 = Color32::from_rgb(29, 29, 31);
const MONO_DARK: Color32 = Color32::from_rgb(245, 245, 247);
const ON_MONO_DARK: Color32 = Color32::from_rgb(10, 10, 12);

pub fn set_accent_color(argb: u32) {
    ACCENT_COLOR.store(argb, Ordering::Relaxed);
}

pub fn accent_color_argb() -> u32 {
    ACCENT_COLOR.load(Ordering::Relaxed)
}

pub fn set_card_color(argb: u32) {
    CARD_COLOR.store(argb, Ordering::Relaxed);
}

pub fn card_color_argb() -> u32 {
    CARD_COLOR.load(Ordering::Relaxed)
}

fn srgb_channel(v: u8) -> f32 {
    let x = v as f32 / 255.0;
    if x <= 0.03928 {
        x / 12.92
    } else {
        ((x + 0.055) / 1.055).powf(2.4)
    }
}

pub fn color_luminance(c: Color32) -> f32 {
    0.2126 * srgb_channel(c.r()) + 0.7152 * srgb_channel(c.g()) + 0.0722 * srgb_channel(c.b())
}

pub fn contrast_on(bg: Color32) -> Color32 {
    let dark_ink = Color32::from_rgb(17, 18, 20);
    let l_bg = color_luminance(bg);
    let l_dark = color_luminance(dark_ink);
    let r_dark = (l_bg.max(l_dark) + 0.05) / (l_bg.min(l_dark) + 0.05);
    let r_white = (1.0 + 0.05) / (l_bg + 0.05);
    if r_dark >= r_white {
        dark_ink
    } else {
        Color32::WHITE
    }
}

pub const PITCH: Color32 = const_tok_c(colors::dark::BACKGROUND);
pub const CINEMA_GLASS: Color32 = DARK_HUD_GLASS;
#[allow(dead_code)]
pub const CINEMA_CHIP: Color32 = DARK_CARD_HI;
pub const CINEMA_INK: Color32 = const_tok_c(colors::video_hud::TEXT);
pub const CINEMA_INK2: Color32 = const_tok_c(colors::dark::SECONDARY_LABEL);

pub fn is_dark() -> bool {
    DARK_THEME.load(Ordering::Relaxed)
}

pub fn set_reduce_transparency(ctx: &egui::Context, reduce: bool) {
    REDUCE_TRANSPARENCY.store(reduce, Ordering::Relaxed);
    ctx.data_mut(|d| d.insert_temp(egui::Id::new("gx-reduce-transparency"), reduce));
}

pub fn reduce_transparency_enabled() -> bool {
    REDUCE_TRANSPARENCY.load(Ordering::Relaxed)
}

pub fn cinema_glass_color() -> Color32 {
    if reduce_transparency_enabled() {
        DARK_CARD
    } else {
        DARK_HUD_GLASS
    }
}

pub fn cinema_glass_stroke() -> Stroke {
    if reduce_transparency_enabled() {
        Stroke::NONE
    } else {
        Stroke::new(tok::size::BORDER_PX, tok_c(colors::video_hud::BORDER))
    }
}

// ---------- Echo Calm Design System Token Accessors ----------

pub fn bg() -> Color32 {
    if is_dark() {
        Color32::BLACK
    } else {
        Color32::WHITE
    }
}

pub fn bg_grouped() -> Color32 {
    if is_dark() {
        Color32::BLACK
    } else {
        Color32::from_rgb(236, 238, 244)
    }
}

pub fn sidebar() -> Color32 {
    if is_dark() {
        DARK_SIDEBAR
    } else {
        Color32::from_rgb(248, 248, 250)
    }
}

pub fn sidebar_row_hover() -> Color32 {
    if is_dark() {
        DARK_SIDEBAR_HOVER
    } else {
        Color32::from_black_alpha(10)
    }
}

pub fn sidebar_row_active() -> Color32 {
    accent_fill()
}

pub fn cinema_sidebar() -> Color32 {
    DARK_SIDEBAR
}

pub fn card() -> Color32 {
    let argb = card_color_argb();
    if argb == 0 {
        return if is_dark() {
            DARK_CARD
        } else {
            LIGHT_CARD_BASE
        };
    }
    if argb == 0xFFFF_FFFF {
        let a = accent();
        return if is_dark() {
            mix(DARK_CARD, a, 0.11)
        } else {
            mix(LIGHT_CARD_BASE, a, 0.08)
        };
    }
    let raw = Color32::from_rgb(
        ((argb >> 16) & 0xFF) as u8,
        ((argb >> 8) & 0xFF) as u8,
        (argb & 0xFF) as u8,
    );
    if is_dark() {
        if color_luminance(raw) > 0.06 {
            mix(DARK_CARD, raw, 0.25)
        } else {
            raw
        }
    } else {
        // Derive a soft tinted light surface from the chosen preset so dark text remains crisp.
        let boosted = mix(raw, Color32::WHITE, 0.52);
        mix(LIGHT_CARD_BASE, boosted, 0.22)
    }
}

pub fn card_hi() -> Color32 {
    let base = card();
    if is_dark() {
        mix(base, Color32::WHITE, 0.075)
    } else {
        mix(base, Color32::BLACK, 0.045)
    }
}

pub fn card_max() -> Color32 {
    let base = card();
    if is_dark() {
        mix(base, Color32::WHITE, 0.145)
    } else {
        mix(base, Color32::BLACK, 0.09)
    }
}

pub fn border_subtle() -> Color32 {
    if is_dark() {
        DARK_SEPARATOR
    } else {
        Color32::from_rgba_unmultiplied(60, 60, 67, 42)
    }
}

pub fn border() -> Color32 {
    border_subtle()
}

pub fn text() -> Color32 {
    if is_dark() {
        Color32::from_rgb(245, 245, 247)
    } else {
        Color32::from_rgb(29, 29, 31)
    }
}

pub fn text2() -> Color32 {
    if is_dark() {
        Color32::from_rgb(160, 160, 168)
    } else {
        Color32::from_rgb(110, 110, 115)
    }
}

pub fn text3() -> Color32 {
    if is_dark() {
        Color32::from_rgb(132, 132, 141)
    } else {
        Color32::from_rgb(142, 142, 147)
    }
}

pub fn pill_fill() -> Color32 {
    accent()
}

pub fn pill_text() -> Color32 {
    let argb = accent_color_argb();
    if argb == 0 || argb == 0xFFA1_A1A6 || argb == 0xFF3A_3A3C {
        if is_dark() {
            ON_MONO_DARK
        } else {
            Color32::WHITE
        }
    } else {
        contrast_on(pill_fill())
    }
}

pub fn accent() -> Color32 {
    let argb = accent_color_argb();
    if argb == 0 || argb == 0xFFA1_A1A6 || argb == 0xFF3A_3A3C {
        return if is_dark() { MONO_DARK } else { MONO_LIGHT };
    }
    let raw = Color32::from_rgb(
        ((argb >> 16) & 0xFF) as u8,
        ((argb >> 8) & 0xFF) as u8,
        (argb & 0xFF) as u8,
    );
    let lum = color_luminance(raw);
    if is_dark() {
        if lum < 0.25 {
            mix(raw, Color32::WHITE, 0.28)
        } else {
            raw
        }
    } else if lum > 0.44 {
        mix(raw, Color32::BLACK, 0.24)
    } else {
        raw
    }
}

pub fn accent_fill() -> Color32 {
    let argb = accent_color_argb();
    let is_mono = argb == 0 || argb == 0xFFA1_A1A6 || argb == 0xFF3A_3A3C;
    let a = accent();
    let alpha = match (is_dark(), is_mono) {
        (true, true) => 26,
        (false, true) => 18,
        (true, false) => 40,
        (false, false) => 26,
    };
    Color32::from_rgba_unmultiplied(a.r(), a.g(), a.b(), alpha)
}

pub fn sys_blue() -> Color32 {
    if is_dark() {
        tok_c(colors::dark::BLUE)
    } else {
        tok_c(colors::light::BLUE)
    }
}

pub fn sys_green() -> Color32 {
    if is_dark() {
        tok_c(colors::dark::GREEN)
    } else {
        tok_c(colors::light::GREEN)
    }
}

pub fn sys_orange() -> Color32 {
    if is_dark() {
        tok_c(colors::dark::ORANGE)
    } else {
        tok_c(colors::light::ORANGE)
    }
}

pub fn sys_red() -> Color32 {
    if is_dark() {
        tok_c(colors::dark::RED)
    } else {
        tok_c(colors::light::RED)
    }
}

pub fn track_neutral() -> Color32 {
    if is_dark() {
        DARK_TRACK
    } else {
        tok_c(colors::light::FILL_TRACK)
    }
}

pub fn glass() -> Color32 {
    if reduce_transparency_enabled() {
        if is_dark() {
            DARK_CARD
        } else {
            tok_c(colors::light::DOCK_SOLID_FALLBACK)
        }
    } else if is_dark() {
        DARK_GLASS
    } else {
        tok_c(colors::light::DOCK_GLASS)
    }
}

pub fn sheet() -> Color32 {
    if is_dark() {
        DARK_SHEET
    } else {
        tok_c(colors::light::SURFACE)
    }
}

/// Paints the accessible `2 px` keyboard focus ring when focused via Tab/keyboard navigation.
pub fn paint_focus_ring(ui: &Ui, resp: &Response, corner_radius: f32) {
    if resp.has_focus() {
        ui.painter().rect_stroke(
            resp.rect.expand(2.0),
            corner_radius,
            Stroke::new(2.0, accent()),
            egui::StrokeKind::Outside,
        );
    }
}

pub const SEMIBOLD: &str = "semibold";

pub fn semibold() -> FontFamily {
    FontFamily::Name(SEMIBOLD.into())
}

pub fn set_reduce_motion(ctx: &egui::Context, reduce: bool) {
    ctx.data_mut(|d| d.insert_temp(egui::Id::new("gravit-reduce-motion"), reduce));
}

pub fn reduce_motion(ctx: &egui::Context) -> bool {
    ctx.data(|d| d.get_temp::<bool>(egui::Id::new("gravit-reduce-motion")))
        .unwrap_or(false)
}

pub fn install_fonts(ctx: &egui::Context) {
    let mut fonts = egui::FontDefinitions::default();
    let read = |paths: &[&str]| paths.iter().find_map(|p| std::fs::read(p).ok());
    fonts.font_data.insert(
        "inter".into(),
        std::sync::Arc::new(egui::FontData::from_static(INTER_VARIABLE_TTF)),
    );
    let fallback_reg = read(&[
        r"C:\Windows\Fonts\SegUIVar.ttf",
        r"C:\Windows\Fonts\segoeui.ttf",
        "/System/Library/Fonts/SFNS.ttf",
    ]);
    let semi = read(&[
        r"C:\Windows\Fonts\seguisb.ttf",
        r"C:\Windows\Fonts\segoeuib.ttf",
        "/System/Library/Fonts/SFNS.ttf",
    ]);
    let mut prop = fonts
        .families
        .get(&FontFamily::Proportional)
        .cloned()
        .unwrap_or_default();
    if let Some(bytes) = fallback_reg {
        fonts.font_data.insert(
            "ui".into(),
            std::sync::Arc::new(egui::FontData::from_owned(bytes)),
        );
        prop.insert(0, "ui".into());
    }
    prop.insert(0, "inter".into());
    fonts
        .families
        .insert(FontFamily::Proportional, prop.clone());
    let mut semi_family = prop;
    if let Some(bytes) = semi {
        fonts.font_data.insert(
            "ui-semibold".into(),
            std::sync::Arc::new(egui::FontData::from_owned(bytes)),
        );
        // Keep Inter as primary family; Segoe UI SemiBold sits right after for missing glyphs.
        if semi_family.len() > 1 {
            semi_family.insert(1, "ui-semibold".into());
        } else {
            semi_family.push("ui-semibold".into());
        }
    }
    fonts.families.insert(semibold(), semi_family);
    ctx.set_fonts(fonts);
}

pub fn soft_shadow() -> egui::Shadow {
    egui::Shadow {
        offset: [0, elevation::FLOATING_OFFSET_Y as i8],
        blur: elevation::FLOATING_BLUR as u8,
        spread: 0,
        color: Color32::from_black_alpha((255.0 * elevation::FLOATING_SHADOW_ALPHA).round() as u8),
    }
}

pub fn card_shadow() -> egui::Shadow {
    egui::Shadow::NONE
}

pub fn setup_style(ctx: &egui::Context) {
    install_fonts(ctx);
    apply_theme(ctx, true);
}

pub fn apply_theme(ctx: &egui::Context, dark: bool) {
    let accent_argb = accent_color_argb();
    let card_argb = card_color_argb();
    let prev_dark = ctx.data(|d| d.get_temp::<bool>(egui::Id::new("gravit-applied-dark")));
    let prev_acc = ctx.data(|d| d.get_temp::<u32>(egui::Id::new("gravit-applied-accent")));
    let prev_card = ctx.data(|d| d.get_temp::<u32>(egui::Id::new("gravit-applied-card")));
    DARK_THEME.store(dark, Ordering::Relaxed);
    if prev_dark == Some(dark) && prev_acc == Some(accent_argb) && prev_card == Some(card_argb) {
        return;
    }
    ctx.data_mut(|d| {
        d.insert_temp(egui::Id::new("gravit-applied-dark"), dark);
        d.insert_temp(egui::Id::new("gravit-applied-accent"), accent_argb);
        d.insert_temp(egui::Id::new("gravit-applied-card"), card_argb);
    });

    let mut style = (*ctx.global_style()).clone();
    style.visuals = if dark {
        egui::Visuals::dark()
    } else {
        egui::Visuals::light()
    };
    let v = &mut style.visuals;
    v.panel_fill = bg();
    v.window_fill = card();
    v.extreme_bg_color = sidebar();
    v.override_text_color = Some(text());
    v.selection.bg_fill = accent().gamma_multiply(0.28);
    v.selection.stroke = Stroke::new(2.0, accent());
    v.slider_trailing_fill = true;

    v.widgets.noninteractive.bg_fill = card();
    v.widgets.noninteractive.weak_bg_fill = card();
    v.widgets.noninteractive.fg_stroke = Stroke::new(1.0_f32, text2());
    v.widgets.noninteractive.bg_stroke = Stroke::NONE;

    v.widgets.inactive.bg_fill = track_neutral();
    v.widgets.inactive.weak_bg_fill = track_neutral();
    v.widgets.inactive.fg_stroke = Stroke::new(1.0_f32, text());
    v.widgets.inactive.bg_stroke = Stroke::NONE;

    v.widgets.hovered.bg_fill = card_hi();
    v.widgets.hovered.weak_bg_fill = card_hi();
    v.widgets.hovered.fg_stroke = Stroke::new(1.2_f32, text());
    v.widgets.hovered.bg_stroke = Stroke::NONE;

    v.widgets.active.bg_fill = pill_fill();
    v.widgets.active.weak_bg_fill = pill_fill();
    v.widgets.active.fg_stroke = Stroke::new(1.5_f32, pill_text());
    v.widgets.active.bg_stroke = Stroke::NONE;

    v.widgets.open.bg_fill = card_hi();
    v.widgets.open.weak_bg_fill = card_hi();
    v.widgets.open.fg_stroke = Stroke::new(1.0_f32, text());
    v.widgets.open.bg_stroke = Stroke::NONE;

    for w in [
        &mut v.widgets.noninteractive,
        &mut v.widgets.inactive,
        &mut v.widgets.hovered,
        &mut v.widgets.active,
        &mut v.widgets.open,
    ] {
        w.corner_radius = (radius::CARD as u8).into();
    }
    v.window_corner_radius = (radius::SHEET as u8).into();
    v.window_stroke = Stroke::NONE;
    v.window_shadow = soft_shadow();
    v.popup_shadow = soft_shadow();
    v.handle_shape = egui::style::HandleShape::Circle;
    style.animation_time = (tok::motion::FADE_DURATION_MS as f32) / 1000.0;
    style.spacing.item_spacing = vec2(spacing::S8, spacing::S8);
    style.spacing.button_padding = vec2(spacing::S12, spacing::S8);
    style.spacing.slider_width = 210.0;
    style.spacing.interact_size.y = tok::size::TOUCH_TARGET_DESKTOP;
    style.spacing.scroll = egui::style::ScrollStyle {
        floating: true,
        bar_width: 3.0,
        handle_min_length: 24.0,
        bar_inner_margin: 2.0,
        bar_outer_margin: 2.0,
        floating_width: 3.0,
        floating_allocated_width: 0.0,
        foreground_color: false,
        dormant_background_opacity: 0.0,
        active_background_opacity: 0.0,
        interact_background_opacity: 0.0,
        dormant_handle_opacity: 0.0,
        active_handle_opacity: 0.45,
        interact_handle_opacity: 0.72,
        ..egui::style::ScrollStyle::floating()
    };
    style.text_styles = [
        (
            TextStyle::Heading,
            FontId::new(typography::TITLE.size, semibold()),
        ),
        (
            TextStyle::Body,
            FontId::new(typography::BODY.size, FontFamily::Proportional),
        ),
        (
            TextStyle::Button,
            FontId::new(typography::SUBHEAD.size, FontFamily::Proportional),
        ),
        (
            TextStyle::Small,
            FontId::new(typography::FOOTNOTE.size, FontFamily::Proportional),
        ),
        (
            TextStyle::Monospace,
            FontId::new(typography::CAPTION.size, FontFamily::Monospace),
        ),
    ]
    .into();
    ctx.set_global_style(style);
}

pub fn ease_out(t: f32) -> f32 {
    let t = t.clamp(0.0, 1.0);
    1.0 - (1.0 - t).powi(3)
}

pub fn ease_back(t: f32) -> f32 {
    let t = t.clamp(0.0, 1.0);
    let c1 = 1.70158;
    let c3 = c1 + 1.0;
    1.0 + c3 * (t - 1.0).powi(3) + c1 * (t - 1.0).powi(2)
}

pub fn spring_f32(
    ctx: &egui::Context,
    id: egui::Id,
    target: f32,
    response_secs: f32,
    damping_ratio: f32,
    reduce: bool,
) -> f32 {
    if reduce || reduce_motion(ctx) {
        ctx.data_mut(|d| d.insert_temp(id, (target, 0.0_f32)));
        return target;
    }
    let dt = ctx.input(|i| i.stable_dt).clamp(0.001, 0.04);
    let (mut pos, mut vel) = ctx
        .data(|d| d.get_temp::<(f32, f32)>(id))
        .unwrap_or((target, 0.0));
    let omega = (2.0 * PI) / response_secs.max(0.08);
    let stiffness = omega * omega;
    let damping = 2.0 * damping_ratio.clamp(0.4, 1.4) * omega;

    let h = dt * 0.5;
    for _ in 0..2 {
        let acc = (target - pos) * stiffness - vel * damping;
        vel += acc * h;
        pos += vel * h;
    }

    if (target - pos).abs() < 0.0008 && vel.abs() < 0.008 {
        pos = target;
        vel = 0.0;
    } else {
        ctx.request_repaint();
    }
    ctx.data_mut(|d| d.insert_temp(id, (pos, vel)));
    pos
}

pub fn spring_bool(
    ctx: &egui::Context,
    id: egui::Id,
    on: bool,
    response_secs: f32,
    damping_ratio: f32,
    reduce: bool,
) -> f32 {
    spring_f32(
        ctx,
        id,
        if on { 1.0 } else { 0.0 },
        response_secs,
        damping_ratio,
        reduce,
    )
}

pub fn click_pulse(ui: &Ui, id: egui::Id, secs: f64) -> f32 {
    if reduce_motion(ui.ctx()) {
        return 0.0;
    }
    let now = ui.input(|i| i.time);
    let t: Option<f64> = ui.ctx().data(|d| d.get_temp(id.with("clicked-at")));
    match t {
        Some(t) if now - t < secs => {
            ui.ctx().request_repaint();
            1.0 - ((now - t) / secs) as f32
        }
        _ => 0.0,
    }
}

fn mark_clicked(ui: &Ui, id: egui::Id) {
    let now = ui.input(|i| i.time);
    ui.ctx()
        .data_mut(|d| d.insert_temp(id.with("clicked-at"), now));
}

pub fn mix(a: Color32, b: Color32, t: f32) -> Color32 {
    let t = t.clamp(0.0, 1.0);
    let l = |x: u8, y: u8| (x as f32 + (y as f32 - x as f32) * t).round() as u8;
    Color32::from_rgba_premultiplied(
        l(a.r(), b.r()),
        l(a.g(), b.g()),
        l(a.b(), b.b()),
        l(a.a(), b.a()),
    )
}

/// Paints a clean flat monochrome backdrop with zero gradients.
pub fn paint_backdrop(p: &Painter, rect: Rect) {
    p.rect_filled(rect, 0.0, bg());
}

#[cfg(test)]
fn brand_color_image(dark: bool) -> Option<&'static ColorImage> {
    static DARK_IMG: OnceLock<Option<ColorImage>> = OnceLock::new();
    static LIGHT_IMG: OnceLock<Option<ColorImage>> = OnceLock::new();
    let slot = if dark { &DARK_IMG } else { &LIGHT_IMG };
    slot.get_or_init(|| {
        let bytes = if dark {
            BRAND_LOGO_DARK_PNG
        } else {
            BRAND_LOGO_LIGHT_PNG
        };
        let dyn_img = image::load_from_memory(bytes).ok()?;
        let rgba = dyn_img.to_rgba8();
        let size = [rgba.width() as usize, rgba.height() as usize];
        Some(ColorImage::from_rgba_unmultiplied(size, rgba.as_raw()))
    })
    .as_ref()
}

fn brand_mark_source() -> Option<&'static image::RgbaImage> {
    static MARK_IMG: OnceLock<Option<image::RgbaImage>> = OnceLock::new();
    MARK_IMG
        .get_or_init(|| {
            image::load_from_memory(BRAND_MARK_PNG)
                .ok()
                .map(|d| d.to_rgba8())
        })
        .as_ref()
}

fn brand_mark_texture(ctx: &egui::Context, dark: bool, px: u32) -> Option<TextureHandle> {
    let key = Id::new(("gravit-mark-tex", dark, px));
    if let Some(tex) = ctx.data(|d| d.get_temp::<TextureHandle>(key)) {
        return Some(tex);
    }
    let src = brand_mark_source()?;
    let resized = image::imageops::resize(src, px, px, image::imageops::FilterType::Lanczos3);
    let (r, g, b): (u8, u8, u8) = if dark { (255, 255, 255) } else { (14, 14, 18) };
    let sharpen = px <= 48;
    let mut pixels = Vec::with_capacity((px * px * 4) as usize);
    for p in resized.pixels() {
        let mut a = p[3] as f32 / 255.0;
        if sharpen && a > 0.0 && a < 1.0 {
            // Subtle contrast boost keeps thin inner channels crisp at small nav sizes.
            a = ((a - 0.45) * 1.25 + 0.5).clamp(0.0, 1.0);
        }
        let au = (a * 255.0).round() as u8;
        pixels.extend_from_slice(&[r, g, b, au]);
    }
    let img = ColorImage::from_rgba_unmultiplied([px as usize, px as usize], &pixels);
    let tex = ctx.load_texture(
        format!("gx-mark-{}-{px}", if dark { "dark" } else { "light" }),
        img,
        TextureOptions::LINEAR,
    );
    ctx.data_mut(|d| d.insert_temp(key, tex.clone()));
    Some(tex)
}

/// Keeps the OS window/taskbar icon synchronized with the user's selected theme.
pub fn sync_window_icon(ctx: &egui::Context, dark: bool) {
    let key = Id::new("gravit-window-icon-dark");
    let prev = ctx.data(|d| d.get_temp::<bool>(key));
    if prev == Some(dark) {
        return;
    }
    ctx.data_mut(|d| d.insert_temp(key, dark));
    let bytes = if dark {
        BRAND_LOGO_DARK_PNG
    } else {
        BRAND_LOGO_LIGHT_PNG
    };
    if let Ok(icon) = eframe::icon_data::from_png_bytes(bytes) {
        ctx.send_viewport_cmd(egui::ViewportCommand::Icon(Some(Arc::new(icon))));
    }
}

/// Paints the borderless, DPI-exact crisp GX Player brand badge.
pub fn paint_brand_badge(p: &Painter, rect: Rect) {
    let dark = is_dark();
    let c = rect.center();
    let rad = rect.width().min(rect.height()) * 0.5;
    let badge_bg = if dark {
        Color32::from_rgb(13, 13, 16)
    } else {
        Color32::from_rgb(238, 238, 244)
    };
    p.circle_filled(c, rad, badge_bg);

    let ppp = p.ctx().pixels_per_point().max(1.0);
    let mark_logical = (rect.width().min(rect.height()) * 0.78).max(10.0);
    let mark_px = (mark_logical * ppp).round().clamp(12.0, 512.0) as u32;
    if let Some(tex) = brand_mark_texture(p.ctx(), dark, mark_px) {
        let exact_sz = mark_px as f32 / ppp;
        let x0 = (c.x * ppp - mark_px as f32 * 0.5).round() / ppp;
        let y0 = (c.y * ppp - mark_px as f32 * 0.5).round() / ppp;
        let snapped = Rect::from_min_size(pos2(x0, y0), vec2(exact_sz, exact_sz));
        p.image(
            tex.id(),
            snapped,
            Rect::from_min_max(pos2(0.0, 0.0), pos2(1.0, 1.0)),
            Color32::WHITE,
        );
        return;
    }
    paint_icon(
        p,
        Icon::Play,
        Rect::from_center_size(c + vec2(rect.width() * 0.04, 0.0), rect.size() * 0.44),
        pill_text(),
    );
}

/// Paints a sleek, borderless Echo squircle icon well using unified Echo accent styling.
pub fn paint_icon_tile(p: &Painter, rect: Rect, radius: f32, icon: Icon, tint: Color32) {
    let use_accent =
        tint == Color32::TRANSPARENT || tint == text() || tint == accent() || tint == pill_fill();
    let bg_col = if use_accent {
        accent_fill()
    } else {
        Color32::from_rgba_unmultiplied(tint.r(), tint.g(), tint.b(), 34)
    };
    p.rect_filled(rect, radius, bg_col);
    let ic_sz = rect.width().min(rect.height()) * 0.52;
    let fg = if use_accent { accent() } else { tint };
    paint_icon(
        p,
        icon,
        Rect::from_center_size(rect.center(), vec2(ic_sz, ic_sz)),
        fg,
    );
}

/// Paints a small monochrome status badge pill (e.g. "4K", "1080p", "NEW", "CC").
pub fn paint_badge_pill(
    p: &Painter,
    pos: Pos2,
    align: Align2,
    label: &str,
    bg_col: Color32,
    fg_col: Color32,
    border_col: Option<Color32>,
) -> Rect {
    let font = FontId::new(10.0, semibold());
    let g = p.layout_no_wrap(label.to_string(), font, fg_col);
    let size = g.size() + vec2(11.0, 5.0);
    let rect = align.anchor_size(pos, size);
    p.rect_filled(rect, rect.height() * 0.5, bg_col);
    if let Some(bc) = border_col {
        if bc.a() > 0 {
            p.rect_stroke(
                rect,
                rect.height() * 0.5,
                Stroke::new(1.0_f32, bc.gamma_multiply(0.7)),
                StrokeKind::Inside,
            );
        }
    }
    p.galley(rect.center() - g.size() * 0.5, g, fg_col);
    rect
}

pub fn cinema_glass_frame() -> egui::Frame {
    egui::Frame::new()
        .fill(cinema_glass_color())
        .stroke(cinema_glass_stroke())
        .corner_radius(radius::SHEET)
        .inner_margin(Margin::symmetric(spacing::S16 as i8, spacing::S8 as i8))
        .shadow(soft_shadow())
}

pub fn sheet_frame() -> egui::Frame {
    egui::Frame::new()
        .fill(sheet())
        .stroke(Stroke::NONE)
        .corner_radius(radius::SHEET)
        .inner_margin(Margin::same(spacing::S16 as i8))
        .shadow(soft_shadow())
}

pub fn bento_frame() -> egui::Frame {
    egui::Frame::new()
        .fill(card())
        .stroke(if is_dark() {
            Stroke::new(1.0, Color32::from_rgba_unmultiplied(255, 255, 255, 20))
        } else {
            Stroke::new(1.0, border_subtle().gamma_multiply(0.5))
        })
        .corner_radius(16.0)
        .inner_margin(Margin::same(spacing::S16 as i8))
        .shadow(card_shadow())
}

/// Echo inset-grouped surface card for Settings, Tools, and Inspector panels.
pub fn clean_card_frame() -> egui::Frame {
    egui::Frame::new()
        .fill(card())
        .stroke(if is_dark() {
            Stroke::new(1.0, Color32::from_rgba_unmultiplied(255, 255, 255, 20))
        } else {
            Stroke::new(1.0, border_subtle().gamma_multiply(0.5))
        })
        .corner_radius(16.0)
        .inner_margin(Margin::same(14))
}

pub fn echo_hairline(ui: &mut Ui, indent: f32) {
    let avail = ui.available_width().max(24.0);
    let (rect, _) = ui.allocate_exact_size(vec2(avail, 1.0), Sense::hover());
    let divider_col = if is_dark() {
        Color32::from_rgba_unmultiplied(255, 255, 255, 20)
    } else {
        border_subtle()
    };
    ui.painter().line_segment(
        [
            pos2(rect.left() + indent, rect.center().y),
            pos2(rect.right(), rect.center().y),
        ],
        Stroke::new(1.0, divider_col.gamma_multiply(0.75)),
    );
}

#[allow(dead_code)]
pub fn echo_section_eyebrow(ui: &mut Ui, label: &str) {
    ui.label(
        RichText::new(label.to_uppercase())
            .size(11.0)
            .family(semibold())
            .color(text2()),
    );
}

pub fn popover_frame() -> egui::Frame {
    egui::Frame::new()
        .fill(sheet())
        .stroke(Stroke::NONE)
        .corner_radius(radius::SHEET)
        .inner_margin(Margin::same(spacing::S12 as i8))
        .shadow(soft_shadow())
}

#[allow(dead_code)]
pub fn two_tone_heading(ui: &mut Ui, primary: &str, secondary: &str, size: f32) {
    let full = if secondary.is_empty() {
        primary.to_string()
    } else {
        format!("{primary} {secondary}")
    };
    ui.label(
        RichText::new(full)
            .size(size)
            .family(semibold())
            .color(text()),
    );
}

pub fn paint_vertical_scrim(p: &Painter, rect: Rect, top_to_bottom: bool, max_alpha: u8) {
    if rect.width() <= 0.5 || rect.height() <= 0.5 || max_alpha == 0 {
        return;
    }
    let edge = Color32::from_black_alpha(max_alpha);
    let mid = Color32::from_black_alpha((max_alpha as f32 * 0.36).round() as u8);
    let (top_c, mid_c, bot_c) = if top_to_bottom {
        (edge, mid, Color32::TRANSPARENT)
    } else {
        (Color32::TRANSPARENT, mid, edge)
    };
    let mid_y = rect.top() + rect.height() * 0.52;
    let mut mesh = Mesh::default();
    mesh.colored_vertex(rect.left_top(), top_c);
    mesh.colored_vertex(rect.right_top(), top_c);
    mesh.colored_vertex(pos2(rect.left(), mid_y), mid_c);
    mesh.colored_vertex(pos2(rect.right(), mid_y), mid_c);
    mesh.colored_vertex(rect.left_bottom(), bot_c);
    mesh.colored_vertex(rect.right_bottom(), bot_c);
    mesh.add_triangle(0, 1, 3);
    mesh.add_triangle(0, 3, 2);
    mesh.add_triangle(2, 3, 5);
    mesh.add_triangle(2, 5, 4);
    p.add(Shape::mesh(mesh));
}

/// Paints a clean flat Apple-style borderless surface card with zero gradients.
pub fn paint_surface_card(
    p: &Painter,
    rect: Rect,
    radius: f32,
    bg_col: Color32,
    _border_col: Color32,
) {
    if rect.width() <= 1.0 || rect.height() <= 1.0 {
        return;
    }
    p.rect_filled(rect, radius, bg_col);
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
#[allow(dead_code)]
pub enum Icon {
    Play,
    Pause,
    Rewind,
    Forward,
    Prev,
    Next,
    Lock,
    Unlock,
    Camera,
    Sidebar,
    Eq,
    Subs,
    Info,
    Mini,
    Tune,
    Fullscreen,
    Folder,
    Link,
    Refresh,
    Plus,
    Close,
    Volume,
    Mute,
    Sun,
    Moon,
    Speed,
    Chevron,
    Zoom,
    Star,
    StarOutline,
    Home,
    Clock,
    Settings,
    Groups,
    Replay,
    Search,
    Check,
    Back,
    Drive,
    VideoFile,
    Sparkles,
    Flame,
    Compass,
    Repeat,
    Shuffle,
    Bookmark,
    Palette,
    Eye,
    Keyboard,
    Shield,
    Download,
    Trash,
    Copy,
    Grid,
    List,
    Details,
    Flex,
    Headphones,
    Timer,
    FolderPlus,
    Rotate,
    Aspect,
    SortAlpha,
    Calendar,
    DataSize,
    Tag,
    Hd,
    ListNumbered,
    ArrowUp,
    ArrowDown,
    DensityStandard,
    DensityCompact,
    DensityClean,
    Timelapse,
    Bolt,
    Movie,
}

fn tri(p: &Painter, pts: [Pos2; 3], c: Color32) {
    let [a, b, d] = pts;
    let ab = b - a;
    let ad = d - a;
    let bd = d - b;
    if ab.length_sq() < 1e-3 || ad.length_sq() < 1e-3 || bd.length_sq() < 1e-3 {
        return;
    }
    let cross = (ab.x * ad.y - ab.y * ad.x).abs();
    let max_len = ab.length().max(ad.length()).max(bd.length());
    if cross <= max_len * 0.02 {
        return;
    }
    p.add(Shape::convex_polygon(pts.to_vec(), c, Stroke::NONE));
}

fn round_line(p: &Painter, a: Pos2, b: Pos2, st: Stroke) {
    p.line_segment([a, b], st);
    let r = st.width * 0.5;
    if r > 0.35 {
        p.circle_filled(a, r, st.color);
        p.circle_filled(b, r, st.color);
    }
}

fn round_polyline(p: &Painter, pts: &[Pos2], st: Stroke) {
    if pts.len() < 2 {
        return;
    }
    for w in pts.windows(2) {
        p.line_segment([w[0], w[1]], st);
    }
    let r = st.width * 0.5;
    if r > 0.35 {
        for &pt in pts {
            p.circle_filled(pt, r, st.color);
        }
    }
}

pub fn arc(p: &Painter, c: Pos2, r: f32, a0: f32, a1: f32, st: Stroke) {
    let n = 28;
    let pts: Vec<Pos2> = (0..=n)
        .map(|i| {
            let a = a0 + (a1 - a0) * i as f32 / n as f32;
            pos2(c.x + r * a.cos(), c.y + r * a.sin())
        })
        .collect();
    p.add(Shape::line(pts, st));
}

fn round_arc(p: &Painter, c: Pos2, r: f32, a0: f32, a1: f32, st: Stroke) {
    arc(p, c, r, a0, a1, st);
    let cap = st.width * 0.5;
    if cap > 0.35 {
        p.circle_filled(pos2(c.x + r * a0.cos(), c.y + r * a0.sin()), cap, st.color);
        p.circle_filled(pos2(c.x + r * a1.cos(), c.y + r * a1.sin()), cap, st.color);
    }
}

fn contrast_cutout(color: Color32) -> Color32 {
    let lum = 0.299 * color.r() as f32 + 0.587 * color.g() as f32 + 0.114 * color.b() as f32;
    if lum > 140.0 {
        Color32::from_rgb(18, 18, 22)
    } else {
        Color32::from_rgb(248, 248, 250)
    }
}

fn fill_fan(p: &Painter, center: Pos2, ring: &[Pos2], c: Color32) {
    if ring.len() < 3 {
        return;
    }
    let mut mesh = Mesh::default();
    mesh.colored_vertex(center, c);
    for &pt in ring {
        mesh.colored_vertex(pt, c);
    }
    let n = ring.len() as u32;
    for i in 0..n {
        let next = (i + 1) % n;
        mesh.add_triangle(0, 1 + i, 1 + next);
    }
    p.add(Shape::mesh(mesh));
    p.add(egui::epaint::PathShape::closed_line(
        ring.to_vec(),
        Stroke::new(0.65_f32, c),
    ));
}

fn rounded_triangle(p: &Painter, v: [Pos2; 3], corner_r: f32, c: Color32) {
    let mut pts = Vec::with_capacity(18);
    for i in 0..3 {
        let prev = v[(i + 2) % 3];
        let curr = v[i];
        let next = v[(i + 1) % 3];
        let d1 = (prev - curr).normalized();
        let d2 = (next - curr).normalized();
        let bis = (d1 + d2).normalized();
        let half_angle = ((d1.dot(d2)).clamp(-0.99, 0.99)).acos() * 0.5;
        let sin_ha = half_angle.sin().max(0.2);
        let dist = (corner_r / sin_ha)
            .min((prev - curr).length() * 0.35)
            .min((next - curr).length() * 0.35);
        let arc_c = curr + bis * dist;
        let actual_r = dist * sin_ha;
        let p1 = curr + d1 * (dist * half_angle.cos());
        let p2 = curr + d2 * (dist * half_angle.cos());
        let a1 = (p1.y - arc_c.y).atan2(p1.x - arc_c.x);
        let mut a2 = (p2.y - arc_c.y).atan2(p2.x - arc_c.x);
        while a2 - a1 > PI {
            a2 -= 2.0 * PI;
        }
        while a2 - a1 < -PI {
            a2 += 2.0 * PI;
        }
        for step in 0..=4 {
            let a = a1 + (a2 - a1) * (step as f32 / 4.0);
            pts.push(pos2(
                arc_c.x + actual_r * a.cos(),
                arc_c.y + actual_r * a.sin(),
            ));
        }
    }
    p.add(Shape::convex_polygon(pts, c, Stroke::NONE));
}

fn paint_crescent_moon(p: &Painter, c: Pos2, s: f32, color: Color32, _st: Stroke, _dark: bool) {
    let r_out = s * 0.78;
    // Outer circle centered at c, inner cutout centered at c + (0.44*s, -0.34*s) with radius 0.66*s
    let cut_c = c + vec2(s * 0.44, -s * 0.34);
    let r_in = s * 0.66;
    let dx = cut_c.x - c.x;
    let dy = cut_c.y - c.y;
    let d = (dx * dx + dy * dy).sqrt().max(0.001);
    let base_a = dy.atan2(dx);
    let cos_off = ((r_out * r_out + d * d - r_in * r_in) / (2.0 * r_out * d)).clamp(-0.98, 0.98);
    let off = cos_off.acos();
    // Outer arc goes the long way around from base_a + off to base_a + 2*PI - off
    let a_start = base_a + off;
    let a_end = base_a + 2.0 * PI - off;
    let steps = 28;
    let mut outer_pts = Vec::with_capacity(steps + 1);
    let mut inner_pts = Vec::with_capacity(steps + 1);
    let p_top = pos2(c.x + r_out * a_start.cos(), c.y + r_out * a_start.sin());
    let p_bot = pos2(c.x + r_out * a_end.cos(), c.y + r_out * a_end.sin());
    let b_start = (p_top.y - cut_c.y).atan2(p_top.x - cut_c.x);
    let mut b_end = (p_bot.y - cut_c.y).atan2(p_bot.x - cut_c.x);
    while b_end - b_start > PI {
        b_end -= 2.0 * PI;
    }
    while b_end - b_start < -PI {
        b_end += 2.0 * PI;
    }
    for i in 0..=steps {
        let f = i as f32 / steps as f32;
        let ao = a_start + (a_end - a_start) * f;
        let ai = b_start + (b_end - b_start) * f;
        outer_pts.push(pos2(c.x + r_out * ao.cos(), c.y + r_out * ao.sin()));
        inner_pts.push(pos2(cut_c.x + r_in * ai.cos(), cut_c.y + r_in * ai.sin()));
    }
    let mut mesh = Mesh::default();
    for i in 0..=steps {
        let base = mesh.vertices.len() as u32;
        mesh.colored_vertex(outer_pts[i], color);
        mesh.colored_vertex(inner_pts[i], color);
        if i > 0 {
            let prev = base - 2;
            mesh.add_triangle(prev, base, base + 1);
            mesh.add_triangle(prev, base + 1, prev + 1);
        }
    }
    p.add(Shape::mesh(mesh));
    p.add(Shape::line(outer_pts, Stroke::new(0.65_f32, color)));
    p.add(Shape::line(inner_pts, Stroke::new(0.65_f32, color)));
}

fn cubic_pt(p0: Pos2, p1: Pos2, p2: Pos2, p3: Pos2, t: f32) -> Pos2 {
    let u = 1.0 - t;
    let uu = u * u;
    let tt = t * t;
    let w0 = uu * u;
    let w1 = 3.0 * uu * t;
    let w2 = 3.0 * u * tt;
    let w3 = tt * t;
    pos2(
        w0 * p0.x + w1 * p1.x + w2 * p2.x + w3 * p3.x,
        w0 * p0.y + w1 * p1.y + w2 * p2.y + w3 * p3.y,
    )
}

fn paint_sparkle_4pt(p: &Painter, c: Pos2, r_out: f32, r_in: f32, color: Color32) {
    let mut ring = Vec::with_capacity(40);
    let tips = [
        pos2(c.x, c.y - r_out),
        pos2(c.x + r_out, c.y),
        pos2(c.x, c.y + r_out),
        pos2(c.x - r_out, c.y),
    ];
    let w_off = r_in * 0.65;
    let waist = [
        pos2(c.x + w_off, c.y - w_off),
        pos2(c.x + w_off, c.y + w_off),
        pos2(c.x - w_off, c.y + w_off),
        pos2(c.x - w_off, c.y - w_off),
    ];
    for q in 0..4 {
        let a = tips[q];
        let w = waist[q];
        let b = tips[(q + 1) % 4];
        for i in 0..10 {
            let t = i as f32 / 10.0;
            let u = 1.0 - t;
            ring.push(pos2(
                u * u * a.x + 2.0 * u * t * w.x + t * t * b.x,
                u * u * a.y + 2.0 * u * t * w.y + t * t * b.y,
            ));
        }
    }
    fill_fan(p, c, &ring, color);
}

pub fn paint_play_pause(p: &Painter, rect: Rect, color: Color32, t: f32) {
    let c = rect.center();
    let s = rect.width().min(rect.height()) * 0.5;
    let at = |x: f32, y: f32| pos2(c.x + x * s, c.y + y * s);
    let play = [
        [(-0.5, -0.78), (0.16, -0.405), (0.16, 0.405), (-0.5, 0.78)],
        [(0.16, -0.405), (0.82, -0.01), (0.82, 0.01), (0.16, 0.405)],
    ];
    let pause = [
        [(-0.62, -0.72), (-0.16, -0.72), (-0.16, 0.72), (-0.62, 0.72)],
        [(0.16, -0.72), (0.62, -0.72), (0.62, 0.72), (0.16, 0.72)],
    ];
    let t = ease_out(t);
    for (a, b) in play.iter().zip(pause.iter()) {
        let pts: Vec<Pos2> = a
            .iter()
            .zip(b.iter())
            .map(|(pa, pb)| at(pa.0 + (pb.0 - pa.0) * t, pa.1 + (pb.1 - pa.1) * t))
            .collect();
        p.add(Shape::convex_polygon(pts, color, Stroke::NONE));
    }
}

pub fn paint_icon_live(p: &Painter, icon: Icon, rect: Rect, color: Color32, phase: f32) {
    let c = rect.center();
    let s = rect.width().min(rect.height()) * 0.5;
    let at = |x: f32, y: f32| pos2(c.x + x * s, c.y + y * s);
    let st = Stroke::new((s * 0.16).max(1.4), color);
    match icon {
        Icon::Refresh => {
            let a0 = -0.35 * PI + phase;
            round_arc(p, c, s * 0.64, a0, a0 + 1.62 * PI, st);
            let tip = pos2(c.x + s * 0.64 * a0.cos(), c.y + s * 0.64 * a0.sin());
            let radial = vec2(a0.cos(), a0.sin());
            let tangent = vec2(-a0.sin(), a0.cos());
            let arm = s * 0.28;
            round_polyline(
                p,
                &[
                    tip - radial * arm * 0.85 + tangent * arm * 0.45,
                    tip,
                    tip + radial * arm * 0.30 + tangent * arm * 0.92,
                ],
                st,
            );
        }
        Icon::Volume | Icon::Mute => {
            let pts = vec![
                at(-0.84, -0.28),
                at(-0.40, -0.28),
                at(0.04, -0.72),
                at(0.04, 0.72),
                at(-0.40, 0.28),
                at(-0.84, 0.28),
            ];
            p.add(Shape::convex_polygon(pts, color, Stroke::NONE));
            if icon == Icon::Mute || phase <= 0.001 {
                round_line(p, at(0.32, -0.32), at(0.88, 0.32), st);
                round_line(p, at(0.88, -0.32), at(0.32, 0.32), st);
            } else {
                let waves = if phase > 1.0 {
                    3
                } else if phase > 0.5 {
                    2
                } else {
                    1
                };
                for w in 0..waves {
                    let r = s * (0.36 + 0.30 * w as f32);
                    round_arc(p, at(0.04, 0.0), r, -0.28 * PI, 0.28 * PI, st);
                }
            }
        }
        Icon::Sun if phase >= 0.0 => {
            let f = phase.clamp(0.0, 1.0);
            p.circle_filled(c, s * (0.28 + 0.10 * f), color);
            let rot = f * (PI / 4.0);
            let r_in = 0.54;
            let r_out = 0.62 + 0.26 * f;
            for i in 0..8 {
                let a = i as f32 * PI / 4.0 + rot;
                round_line(
                    p,
                    at(r_in * a.cos(), r_in * a.sin()),
                    at(r_out * a.cos(), r_out * a.sin()),
                    st,
                );
            }
        }
        Icon::Speed => {
            round_arc(p, at(0.0, 0.24), s * 0.80, PI, 2.0 * PI, st);
            let f = ((phase - 0.25) / 3.75).clamp(0.0, 1.0);
            let a = PI + f * PI;
            round_line(
                p,
                at(0.0, 0.24),
                at(0.0, 0.24) + vec2(a.cos(), a.sin()) * s * 0.62,
                st,
            );
            p.circle_filled(at(0.0, 0.24), s * 0.15, color);
        }
        _ => paint_icon(p, icon, rect, color),
    }
}

pub fn paint_icon(p: &Painter, icon: Icon, rect: Rect, color: Color32) {
    paint_icon_themed(p, icon, rect, color, is_dark());
}

/// Paints crisp, theme-adapted vector glyphs: sculpted high-contrast fills in Dark Theme,
/// and architectural rounded-cap duotone icons in White Theme.
pub fn paint_icon_themed(p: &Painter, icon: Icon, rect: Rect, color: Color32, dark: bool) {
    let c = rect.center();
    let s = rect.width().min(rect.height()) * 0.5;
    let at = |x: f32, y: f32| pos2(c.x + x * s, c.y + y * s);
    let st = Stroke::new((s * 0.165).max(1.45), color);
    let thin = Stroke::new((s * 0.13).max(1.15), color);
    let fill_rect = |a: Pos2, b: Pos2, r: f32| p.rect_filled(Rect::from_two_pos(a, b), r, color);
    let cutout = contrast_cutout(color);
    let duotone = color.gamma_multiply(0.11);

    match icon {
        Icon::Play => {
            rounded_triangle(
                p,
                [at(-0.52, -0.78), at(0.82, 0.0), at(-0.52, 0.78)],
                s * 0.14,
                color,
            );
            // Subtle folded inner crease echoing the signature PlayX ribbon glyph
            if s >= 7.0 {
                p.line_segment(
                    [at(-0.42, -0.60), at(0.10, 0.0)],
                    Stroke::new((s * 0.08).max(0.8), cutout.gamma_multiply(0.28)),
                );
            }
        }
        Icon::Pause => {
            fill_rect(at(-0.62, -0.72), at(-0.16, 0.72), s * 0.18);
            fill_rect(at(0.16, -0.72), at(0.62, 0.72), s * 0.18);
        }
        Icon::Rewind => {
            rounded_triangle(
                p,
                [at(0.02, -0.60), at(0.02, 0.60), at(-0.88, 0.0)],
                s * 0.10,
                color,
            );
            rounded_triangle(
                p,
                [at(0.88, -0.60), at(0.88, 0.60), at(-0.02, 0.0)],
                s * 0.10,
                color,
            );
        }
        Icon::Forward => {
            rounded_triangle(
                p,
                [at(-0.88, -0.60), at(0.02, 0.0), at(-0.88, 0.60)],
                s * 0.10,
                color,
            );
            rounded_triangle(
                p,
                [at(-0.02, -0.60), at(0.88, 0.0), at(-0.02, 0.60)],
                s * 0.10,
                color,
            );
        }
        Icon::Prev => {
            fill_rect(at(-0.80, -0.64), at(-0.56, 0.64), s * 0.11);
            rounded_triangle(
                p,
                [at(0.74, -0.64), at(0.74, 0.64), at(-0.44, 0.0)],
                s * 0.11,
                color,
            );
        }
        Icon::Next => {
            fill_rect(at(0.56, -0.64), at(0.80, 0.64), s * 0.11);
            rounded_triangle(
                p,
                [at(-0.74, -0.64), at(0.44, 0.0), at(-0.74, 0.64)],
                s * 0.11,
                color,
            );
        }
        Icon::Lock | Icon::Unlock => {
            let body = Rect::from_two_pos(at(-0.64, -0.10), at(0.64, 0.84));
            let lift = if icon == Icon::Unlock { -0.22 } else { 0.0 };
            let top = -0.36 + lift;
            round_arc(p, at(0.0, top), s * 0.38, PI, 2.0 * PI, st);
            round_line(p, at(-0.38, top), at(-0.38, -0.10), st);
            if icon == Icon::Lock {
                round_line(p, at(0.38, top), at(0.38, -0.10), st);
            }
            if dark {
                p.rect_filled(body, s * 0.22, color);
                p.circle_filled(at(0.0, 0.28), s * 0.12, cutout);
                round_line(
                    p,
                    at(0.0, 0.34),
                    at(0.0, 0.56),
                    Stroke::new((s * 0.12).max(1.1), cutout),
                );
            } else {
                p.rect_filled(body, s * 0.22, duotone);
                p.rect_stroke(body, s * 0.22, st, StrokeKind::Middle);
                p.circle_filled(at(0.0, 0.30), s * 0.12, color);
                round_line(
                    p,
                    at(0.0, 0.36),
                    at(0.0, 0.56),
                    Stroke::new((s * 0.11).max(1.0), color),
                );
            }
        }
        Icon::Camera => {
            let body = Rect::from_two_pos(at(-0.84, -0.44), at(0.84, 0.70));
            if !dark {
                p.rect_filled(body, s * 0.24, duotone);
            }
            p.rect_stroke(body, s * 0.24, st, StrokeKind::Middle);
            fill_rect(at(-0.30, -0.70), at(0.30, -0.44), s * 0.10);
            p.circle_stroke(at(0.0, 0.13), s * 0.29, st);
            p.circle_filled(at(0.0, 0.13), s * 0.10, color);
        }
        Icon::Sidebar => {
            let frame = Rect::from_two_pos(at(-0.88, -0.72), at(0.88, 0.72));
            let rail = Rect::from_two_pos(at(-0.88, -0.72), at(-0.26, 0.72));
            p.rect_filled(
                rail,
                s * 0.16,
                color.gamma_multiply(if dark { 0.26 } else { 0.14 }),
            );
            p.rect_stroke(frame, s * 0.22, st, StrokeKind::Middle);
            round_line(p, at(-0.26, -0.66), at(-0.26, 0.66), st);
        }
        Icon::Eq => {
            for (x, h) in [(-0.58, 0.22), (0.0, -0.34), (0.58, 0.04)] {
                round_line(p, at(x, -0.72), at(x, 0.72), thin);
                p.circle_filled(at(x, h), s * 0.20, color);
            }
        }
        Icon::Subs => {
            let box_r = Rect::from_two_pos(at(-0.88, -0.58), at(0.88, 0.58));
            if !dark {
                p.rect_filled(box_r, s * 0.22, duotone);
            }
            p.rect_stroke(box_r, s * 0.22, st, StrokeKind::Middle);
            p.text(
                c,
                Align2::CENTER_CENTER,
                "CC",
                FontId::new(s * 0.80, semibold()),
                color,
            );
        }
        Icon::Info => {
            if !dark {
                p.circle_filled(c, s * 0.82, duotone);
            }
            p.circle_stroke(c, s * 0.82, st);
            p.circle_filled(at(0.0, -0.36), s * 0.12, color);
            round_line(p, at(0.0, -0.08), at(0.0, 0.46), st);
        }
        Icon::Mini => {
            let outer = Rect::from_two_pos(at(-0.88, -0.66), at(0.88, 0.66));
            p.rect_stroke(outer, s * 0.20, st, StrokeKind::Middle);
            fill_rect(at(0.02, 0.02), at(0.68, 0.46), s * 0.12);
        }
        Icon::Tune => {
            for (y, k) in [(-0.56, 0.34), (0.0, -0.34), (0.56, 0.18)] {
                round_line(p, at(-0.82, y), at(0.82, y), st);
                p.circle_filled(at(k, y), s * 0.22, color);
                if !dark {
                    p.circle_filled(at(k, y), s * 0.09, cutout);
                }
            }
        }
        Icon::Fullscreen => {
            for (sx, sy) in [(-1.0, -1.0), (1.0, -1.0), (-1.0, 1.0), (1.0, 1.0)] {
                round_polyline(
                    p,
                    &[
                        at(sx * 0.80, sy * 0.28),
                        at(sx * 0.80, sy * 0.80),
                        at(sx * 0.28, sy * 0.80),
                    ],
                    st,
                );
            }
        }
        Icon::Folder => {
            let tab = Rect::from_two_pos(at(-0.86, -0.64), at(-0.08, -0.18));
            let body = Rect::from_two_pos(at(-0.86, -0.40), at(0.86, 0.68));
            if dark {
                p.rect_filled(tab, s * 0.18, color);
                p.rect_filled(body, s * 0.22, color);
                p.line_segment(
                    [at(-0.74, -0.32), at(0.74, -0.32)],
                    Stroke::new((s * 0.09).max(0.9), cutout.gamma_multiply(0.32)),
                );
            } else {
                p.rect_filled(body, s * 0.22, duotone);
                round_polyline(
                    p,
                    &[
                        at(-0.86, -0.36),
                        at(-0.86, -0.60),
                        at(-0.24, -0.60),
                        at(-0.04, -0.40),
                        at(0.86, -0.40),
                    ],
                    st,
                );
                p.rect_stroke(body, s * 0.22, st, StrokeKind::Middle);
            }
        }
        Icon::Link => {
            p.rect_stroke(
                Rect::from_two_pos(at(-0.92, -0.34), at(-0.08, 0.34)),
                s * 0.34,
                st,
                StrokeKind::Middle,
            );
            p.rect_stroke(
                Rect::from_two_pos(at(0.08, -0.34), at(0.92, 0.34)),
                s * 0.34,
                st,
                StrokeKind::Middle,
            );
            round_line(p, at(-0.34, 0.0), at(0.34, 0.0), st);
        }
        Icon::Refresh => {
            let a0 = -0.35 * PI;
            round_arc(p, c, s * 0.64, a0, a0 + 1.62 * PI, st);
            let tip = pos2(c.x + s * 0.64 * a0.cos(), c.y + s * 0.64 * a0.sin());
            let radial = vec2(a0.cos(), a0.sin());
            let tangent = vec2(-a0.sin(), a0.cos());
            let arm = s * 0.28;
            round_polyline(
                p,
                &[
                    tip - radial * arm * 0.85 + tangent * arm * 0.45,
                    tip,
                    tip + radial * arm * 0.30 + tangent * arm * 0.92,
                ],
                st,
            );
        }
        Icon::Plus => {
            round_line(p, at(-0.68, 0.0), at(0.68, 0.0), st);
            round_line(p, at(0.0, -0.68), at(0.0, 0.68), st);
        }
        Icon::Close => {
            round_line(p, at(-0.54, -0.54), at(0.54, 0.54), st);
            round_line(p, at(0.54, -0.54), at(-0.54, 0.54), st);
        }
        Icon::Volume | Icon::Mute => {
            let pts = vec![
                at(-0.84, -0.28),
                at(-0.40, -0.28),
                at(0.04, -0.72),
                at(0.04, 0.72),
                at(-0.40, 0.28),
                at(-0.84, 0.28),
            ];
            p.add(Shape::convex_polygon(pts, color, Stroke::NONE));
            if icon == Icon::Mute {
                round_line(p, at(0.32, -0.32), at(0.88, 0.32), st);
                round_line(p, at(0.88, -0.32), at(0.32, 0.32), st);
            } else {
                round_arc(p, at(0.04, 0.0), s * 0.40, -0.28 * PI, 0.28 * PI, st);
                round_arc(p, at(0.04, 0.0), s * 0.74, -0.28 * PI, 0.28 * PI, st);
            }
        }
        Icon::Sun => {
            if dark {
                p.circle_filled(c, s * 0.36, color);
            } else {
                p.circle_filled(c, s * 0.36, duotone);
                p.circle_stroke(c, s * 0.36, st);
            }
            for i in 0..8 {
                let a = i as f32 * PI / 4.0;
                round_line(
                    p,
                    at(0.60 * a.cos(), 0.60 * a.sin()),
                    at(0.84 * a.cos(), 0.84 * a.sin()),
                    st,
                );
            }
        }
        Icon::Moon => paint_crescent_moon(p, c, s, color, st, dark),
        Icon::Speed => {
            round_arc(p, at(0.0, 0.24), s * 0.80, PI, 2.0 * PI, st);
            round_line(p, at(0.0, 0.24), at(0.46, -0.30), st);
            p.circle_filled(at(0.0, 0.24), s * 0.15, color);
        }
        Icon::Chevron => round_polyline(p, &[at(-0.24, -0.56), at(0.32, 0.0), at(-0.24, 0.56)], st),
        Icon::Zoom => {
            p.circle_filled(at(-0.15, -0.15), s * 0.54, duotone);
            p.circle_stroke(at(-0.15, -0.15), s * 0.54, st);
            round_line(p, at(0.24, 0.24), at(0.78, 0.78), st);
        }
        Icon::Star | Icon::StarOutline => {
            let mut pts = Vec::with_capacity(10);
            for i in 0..10 {
                let r = if i % 2 == 0 { 0.88 } else { 0.40 };
                let a = -PI * 0.5 + (i as f32) * PI / 5.0;
                pts.push(at(r * a.cos(), r * a.sin()));
            }
            if icon == Icon::Star {
                fill_fan(p, c, &pts, color);
            } else {
                if !dark {
                    fill_fan(p, c, &pts, duotone);
                }
                pts.push(pts[0]);
                round_polyline(p, &pts, Stroke::new((s * 0.14).max(1.2), color));
            }
        }
        Icon::Home => {
            if dark {
                let roof = [at(0.0, -0.82), at(0.86, -0.04), at(-0.86, -0.04)];
                tri(p, roof, color);
                let base = Rect::from_two_pos(at(-0.58, -0.10), at(0.58, 0.78));
                p.rect_filled(base, s * 0.14, color);
                p.rect_filled(
                    Rect::from_two_pos(at(-0.16, 0.22), at(0.16, 0.78)),
                    s * 0.08,
                    cutout,
                );
            } else {
                let base = Rect::from_two_pos(at(-0.56, -0.08), at(0.56, 0.76));
                p.rect_filled(base, s * 0.14, duotone);
                round_polyline(p, &[at(-0.84, 0.02), at(0.0, -0.78), at(0.84, 0.02)], st);
                round_polyline(
                    p,
                    &[
                        at(-0.56, -0.06),
                        at(-0.56, 0.76),
                        at(0.56, 0.76),
                        at(0.56, -0.06),
                    ],
                    st,
                );
                round_line(p, at(0.0, 0.34), at(0.0, 0.74), thin);
            }
        }
        Icon::Clock => {
            if !dark {
                p.circle_filled(c, s * 0.78, duotone);
            }
            p.circle_stroke(c, s * 0.78, st);
            round_polyline(p, &[at(0.0, -0.44), c, at(0.36, 0.14)], st);
        }
        Icon::Settings => {
            let teeth = 8;
            let ring_r = s * 0.50;
            let ring_st = Stroke::new((s * 0.20).max(1.55), color);
            for i in 0..teeth {
                let a = i as f32 * PI / 4.0;
                round_line(
                    p,
                    at(0.56 * a.cos(), 0.56 * a.sin()),
                    at(0.80 * a.cos(), 0.80 * a.sin()),
                    Stroke::new((s * 0.22).max(1.65), color),
                );
            }
            p.circle_stroke(c, ring_r, ring_st);
        }
        Icon::Groups => {
            if dark {
                p.circle_filled(at(-0.24, -0.34), s * 0.26, color);
                let body1 = Rect::from_two_pos(at(-0.78, 0.08), at(0.30, 0.72));
                p.rect_filled(body1, s * 0.30, color);
                p.circle_filled(at(0.42, -0.24), s * 0.21, color.gamma_multiply(0.75));
                let body2 = Rect::from_two_pos(at(0.18, 0.14), at(0.86, 0.70));
                p.rect_filled(body2, s * 0.26, color.gamma_multiply(0.75));
            } else {
                p.circle_filled(at(-0.24, -0.32), s * 0.26, duotone);
                p.circle_stroke(at(-0.24, -0.32), s * 0.26, st);
                round_arc(p, at(-0.24, 0.72), s * 0.52, PI * 1.15, PI * 1.85, st);
                p.circle_stroke(at(0.40, -0.24), s * 0.21, st);
                round_arc(p, at(0.40, 0.68), s * 0.42, PI * 1.25, PI * 1.9, st);
            }
        }
        Icon::Replay => {
            round_arc(p, c, s * 0.64, -0.45 * PI, 1.25 * PI, st);
            let a = -0.45 * PI;
            let tip = pos2(c.x + s * 0.64 * a.cos(), c.y + s * 0.64 * a.sin());
            rounded_triangle(
                p,
                [
                    tip + vec2(-s * 0.36, -s * 0.22),
                    tip + vec2(s * 0.12, -s * 0.28),
                    tip + vec2(-s * 0.16, s * 0.26),
                ],
                s * 0.05,
                color,
            );
        }
        Icon::Search => {
            if !dark {
                p.circle_filled(at(-0.14, -0.14), s * 0.52, duotone);
            }
            p.circle_stroke(at(-0.14, -0.14), s * 0.52, st);
            round_line(p, at(0.24, 0.24), at(0.76, 0.76), st);
        }
        Icon::Check => round_polyline(p, &[at(-0.62, 0.04), at(-0.18, 0.48), at(0.68, -0.46)], st),
        Icon::Back => {
            round_line(p, at(-0.62, 0.0), at(0.72, 0.0), st);
            round_polyline(p, &[at(-0.12, -0.52), at(-0.66, 0.0), at(-0.12, 0.52)], st);
        }
        Icon::Drive => {
            let box_r = Rect::from_two_pos(at(-0.84, -0.54), at(0.84, 0.54));
            if dark {
                p.rect_filled(box_r, s * 0.24, color);
                p.line_segment(
                    [at(-0.74, 0.06), at(0.74, 0.06)],
                    Stroke::new((s * 0.10).max(1.0), cutout.gamma_multiply(0.5)),
                );
                p.circle_filled(at(0.46, 0.30), s * 0.12, cutout);
                round_line(
                    p,
                    at(-0.48, 0.30),
                    at(0.0, 0.30),
                    Stroke::new((s * 0.10).max(1.0), cutout),
                );
            } else {
                p.rect_filled(box_r, s * 0.24, duotone);
                p.rect_stroke(box_r, s * 0.24, st, StrokeKind::Middle);
                p.line_segment([at(-0.80, 0.08), at(0.80, 0.08)], thin);
                p.circle_filled(at(0.46, 0.31), s * 0.11, color);
                round_line(p, at(-0.48, 0.31), at(0.0, 0.31), thin);
            }
        }
        Icon::VideoFile => {
            let frame = Rect::from_two_pos(at(-0.86, -0.66), at(0.86, 0.66));
            if dark {
                p.rect_filled(frame, s * 0.24, color);
                rounded_triangle(
                    p,
                    [at(-0.22, -0.34), at(0.40, 0.0), at(-0.22, 0.34)],
                    s * 0.06,
                    cutout,
                );
            } else {
                p.rect_filled(frame, s * 0.24, duotone);
                p.rect_stroke(frame, s * 0.24, st, StrokeKind::Middle);
                rounded_triangle(
                    p,
                    [at(-0.20, -0.32), at(0.38, 0.0), at(-0.20, 0.32)],
                    s * 0.06,
                    color,
                );
            }
        }
        Icon::Sparkles => {
            paint_sparkle_4pt(p, at(-0.14, 0.08), s * 0.74, s * 0.20, color);
            paint_sparkle_4pt(
                p,
                at(0.56, -0.54),
                s * 0.34,
                s * 0.10,
                color.gamma_multiply(if dark { 0.85 } else { 0.72 }),
            );
        }
        Icon::Flame => {
            let mut ring = Vec::with_capacity(24);
            let top = at(0.04, -0.88);
            let bot = at(0.0, 0.82);
            for i in 0..=12 {
                let t = i as f32 / 12.0;
                ring.push(cubic_pt(top, at(0.68, -0.34), at(0.76, 0.56), bot, t));
            }
            for i in 1..12 {
                let t = i as f32 / 12.0;
                ring.push(cubic_pt(bot, at(-0.76, 0.56), at(-0.66, -0.26), top, t));
            }
            if dark {
                fill_fan(p, at(0.0, 0.20), &ring, color);
                p.circle_filled(at(0.0, 0.38), s * 0.18, cutout.gamma_multiply(0.55));
            } else {
                fill_fan(p, at(0.0, 0.20), &ring, duotone);
                ring.push(ring[0]);
                round_polyline(p, &ring, st);
            }
        }
        Icon::Compass => {
            if !dark {
                p.circle_filled(c, s * 0.82, duotone);
            }
            p.circle_stroke(c, s * 0.82, st);
            tri(
                p,
                [at(0.46, -0.46), at(0.15, 0.15), at(-0.15, -0.15)],
                color,
            );
            tri(
                p,
                [at(-0.46, 0.46), at(-0.15, -0.15), at(0.15, 0.15)],
                color.gamma_multiply(0.45),
            );
        }
        Icon::Repeat => {
            round_polyline(
                p,
                &[at(-0.72, -0.14), at(-0.72, -0.48), at(0.64, -0.48)],
                st,
            );
            rounded_triangle(
                p,
                [at(0.44, -0.74), at(0.86, -0.48), at(0.44, -0.22)],
                s * 0.04,
                color,
            );
            round_polyline(p, &[at(0.72, 0.14), at(0.72, 0.48), at(-0.64, 0.48)], st);
            rounded_triangle(
                p,
                [at(-0.44, 0.22), at(-0.86, 0.48), at(-0.44, 0.74)],
                s * 0.04,
                color,
            );
        }
        Icon::Shuffle => {
            round_polyline(
                p,
                &[
                    at(-0.80, -0.42),
                    at(-0.20, -0.42),
                    at(0.28, 0.42),
                    at(0.72, 0.42),
                ],
                st,
            );
            round_polyline(
                p,
                &[
                    at(-0.80, 0.42),
                    at(-0.20, 0.42),
                    at(0.28, -0.42),
                    at(0.72, -0.42),
                ],
                st,
            );
            rounded_triangle(
                p,
                [at(0.54, -0.66), at(0.90, -0.42), at(0.54, -0.18)],
                s * 0.04,
                color,
            );
            rounded_triangle(
                p,
                [at(0.54, 0.18), at(0.90, 0.42), at(0.54, 0.66)],
                s * 0.04,
                color,
            );
        }
        Icon::Bookmark => {
            let pts = [
                at(-0.52, -0.80),
                at(0.52, -0.80),
                at(0.52, 0.80),
                at(0.0, 0.36),
                at(-0.52, 0.80),
            ];
            if dark {
                fill_fan(p, at(0.0, -0.12), &pts, color);
            } else {
                fill_fan(p, at(0.0, -0.12), &pts, duotone);
                let mut closed = pts.to_vec();
                closed.push(pts[0]);
                round_polyline(p, &closed, st);
            }
        }
        Icon::Palette => {
            if !dark {
                p.circle_filled(c, s * 0.78, duotone);
            }
            p.circle_stroke(c, s * 0.78, st);
            p.circle_filled(at(-0.34, -0.22), s * 0.13, color);
            p.circle_filled(at(0.06, -0.42), s * 0.13, color);
            p.circle_filled(at(0.40, -0.14), s * 0.13, color);
            p.circle_filled(at(-0.20, 0.26), s * 0.16, color);
        }
        Icon::Eye => {
            round_arc(p, at(0.0, 0.42), s * 0.92, -0.78 * PI, -0.22 * PI, st);
            round_arc(p, at(0.0, -0.42), s * 0.92, 0.22 * PI, 0.78 * PI, st);
            p.circle_filled(c, s * 0.26, color);
        }
        Icon::Keyboard => {
            let kb = Rect::from_two_pos(at(-0.88, -0.52), at(0.88, 0.52));
            if !dark {
                p.rect_filled(kb, s * 0.20, duotone);
            }
            p.rect_stroke(kb, s * 0.20, st, StrokeKind::Middle);
            for x in [-0.50, -0.16, 0.18, 0.52] {
                p.circle_filled(at(x, -0.16), s * 0.085, color);
            }
            round_line(p, at(-0.46, 0.22), at(0.46, 0.22), st);
        }
        Icon::Shield => {
            let pts = [
                at(0.0, -0.86),
                at(0.74, -0.54),
                at(0.64, 0.22),
                at(0.0, 0.88),
                at(-0.64, 0.22),
                at(-0.74, -0.54),
            ];
            if dark {
                fill_fan(p, at(0.0, -0.04), &pts, color);
                round_polyline(
                    p,
                    &[at(-0.24, 0.02), at(-0.04, 0.22), at(0.28, -0.16)],
                    Stroke::new((s * 0.13).max(1.1), cutout),
                );
            } else {
                fill_fan(p, at(0.0, -0.04), &pts, duotone);
                let mut closed = pts.to_vec();
                closed.push(pts[0]);
                round_polyline(p, &closed, st);
            }
        }
        Icon::Download => {
            round_line(p, at(0.0, -0.74), at(0.0, 0.36), st);
            round_polyline(p, &[at(-0.38, 0.02), at(0.0, 0.42), at(0.38, 0.02)], st);
            round_line(p, at(-0.70, 0.74), at(0.70, 0.74), st);
        }
        Icon::Trash => {
            round_line(p, at(-0.72, -0.52), at(0.72, -0.52), st);
            round_line(p, at(-0.28, -0.76), at(0.28, -0.76), st);
            let bin = Rect::from_two_pos(at(-0.54, -0.52), at(0.54, 0.76));
            if !dark {
                p.rect_filled(bin, s * 0.18, duotone);
            }
            p.rect_stroke(bin, s * 0.18, st, StrokeKind::Middle);
            round_line(p, at(-0.18, -0.20), at(-0.18, 0.46), thin);
            round_line(p, at(0.18, -0.20), at(0.18, 0.46), thin);
        }
        Icon::Copy => {
            let front = Rect::from_two_pos(at(-0.32, -0.32), at(0.74, 0.78));
            if !dark {
                p.rect_filled(front, s * 0.18, duotone);
            }
            p.rect_stroke(front, s * 0.18, st, StrokeKind::Middle);
            round_polyline(p, &[at(-0.72, 0.34), at(-0.72, -0.76), at(0.34, -0.76)], st);
        }
        Icon::Grid => {
            for (x0, y0) in [(-0.74, -0.74), (0.14, -0.74), (-0.74, 0.14), (0.14, 0.14)] {
                let cell = Rect::from_two_pos(at(x0, y0), at(x0 + 0.60, y0 + 0.60));
                if dark {
                    p.rect_filled(cell, s * 0.18, color);
                } else {
                    p.rect_filled(cell, s * 0.18, duotone);
                    p.rect_stroke(cell, s * 0.18, thin, StrokeKind::Middle);
                }
            }
        }
        Icon::List => {
            for y in [-0.52, 0.0, 0.52] {
                p.circle_filled(at(-0.66, y), s * 0.13, color);
                round_line(p, at(-0.30, y), at(0.78, y), st);
            }
        }
        Icon::Details => {
            for y in [-0.52, 0.0, 0.52] {
                fill_rect(at(-0.82, y - 0.14), at(-0.42, y + 0.14), s * 0.09);
                round_line(p, at(-0.16, y), at(0.82, y), st);
            }
        }
        Icon::Flex => {
            let top = Rect::from_two_pos(at(-0.78, -0.74), at(0.78, -0.10));
            let bl = Rect::from_two_pos(at(-0.78, 0.10), at(-0.08, 0.74));
            let br = Rect::from_two_pos(at(0.08, 0.10), at(0.78, 0.74));
            for r in [top, bl, br] {
                if dark {
                    p.rect_filled(r, s * 0.16, color);
                } else {
                    p.rect_filled(r, s * 0.16, duotone);
                    p.rect_stroke(r, s * 0.16, thin, StrokeKind::Middle);
                }
            }
        }
        Icon::Headphones => {
            round_arc(p, at(0.0, 0.06), s * 0.72, PI, 2.0 * PI, st);
            fill_rect(at(-0.84, 0.02), at(-0.46, 0.68), s * 0.18);
            fill_rect(at(0.46, 0.02), at(0.84, 0.68), s * 0.18);
        }
        Icon::Timer => {
            round_line(p, at(-0.28, -0.84), at(0.28, -0.84), st);
            if !dark {
                p.circle_filled(at(0.0, 0.08), s * 0.70, duotone);
            }
            p.circle_stroke(at(0.0, 0.08), s * 0.70, st);
            round_line(p, at(0.0, 0.08), at(0.34, -0.24), st);
        }
        Icon::FolderPlus => {
            let tab = Rect::from_two_pos(at(-0.86, -0.64), at(-0.08, -0.18));
            let body = Rect::from_two_pos(at(-0.86, -0.40), at(0.86, 0.68));
            if dark {
                p.rect_filled(tab, s * 0.18, color);
                p.rect_filled(body, s * 0.22, color);
                let plus_st = Stroke::new((s * 0.14).max(1.2), cutout);
                round_line(p, at(-0.28, 0.14), at(0.28, 0.14), plus_st);
                round_line(p, at(0.0, -0.14), at(0.0, 0.42), plus_st);
            } else {
                p.rect_filled(body, s * 0.22, duotone);
                round_polyline(
                    p,
                    &[
                        at(-0.86, -0.36),
                        at(-0.86, -0.60),
                        at(-0.24, -0.60),
                        at(-0.04, -0.40),
                        at(0.86, -0.40),
                    ],
                    st,
                );
                p.rect_stroke(body, s * 0.22, st, StrokeKind::Middle);
                round_line(p, at(-0.28, 0.14), at(0.28, 0.14), st);
                round_line(p, at(0.0, -0.14), at(0.0, 0.42), st);
            }
        }
        Icon::Rotate => {
            let a0 = -0.2 * PI;
            round_arc(p, c, s * 0.64, a0, a0 + 1.62 * PI, st);
            let tip = pos2(c.x + s * 0.64 * a0.cos(), c.y + s * 0.64 * a0.sin());
            let radial = vec2(a0.cos(), a0.sin());
            let tangent = vec2(-a0.sin(), a0.cos());
            let arm = s * 0.28;
            round_polyline(
                p,
                &[
                    tip - radial * arm * 0.85 + tangent * arm * 0.45,
                    tip,
                    tip + radial * arm * 0.30 + tangent * arm * 0.92,
                ],
                st,
            );
        }
        Icon::Aspect => {
            let box_r = Rect::from_two_pos(at(-0.88, -0.60), at(0.88, 0.60));
            if !dark {
                p.rect_filled(box_r, s * 0.20, duotone);
            }
            p.rect_stroke(box_r, s * 0.20, st, StrokeKind::Middle);
            round_polyline(
                p,
                &[at(-0.56, 0.06), at(-0.56, -0.28), at(-0.22, -0.28)],
                thin,
            );
            round_polyline(p, &[at(0.56, -0.06), at(0.56, 0.28), at(0.22, 0.28)], thin);
        }
        Icon::SortAlpha => {
            p.text(
                c,
                Align2::CENTER_CENTER,
                "AZ",
                FontId::new((s * 0.96).max(9.0), semibold()),
                color,
            );
        }
        Icon::Calendar => {
            let box_r = Rect::from_two_pos(at(-0.78, -0.54), at(0.78, 0.78));
            if !dark {
                p.rect_filled(box_r, s * 0.22, duotone);
            }
            p.rect_stroke(box_r, s * 0.22, st, StrokeKind::Middle);
            round_line(p, at(-0.36, -0.82), at(-0.36, -0.44), st);
            round_line(p, at(0.36, -0.82), at(0.36, -0.44), st);
            round_line(p, at(-0.72, -0.14), at(0.72, -0.14), thin);
            p.circle_filled(at(0.0, 0.30), s * 0.16, color);
        }
        Icon::DataSize => {
            if !dark {
                p.circle_filled(c, s * 0.76, duotone);
            }
            p.circle_stroke(c, s * 0.76, st);
            round_line(p, c, at(0.0, -0.74), thin);
            round_line(p, c, at(0.66, 0.34), thin);
            p.circle_filled(c, s * 0.16, color);
        }
        Icon::Tag => {
            let pts = [
                at(-0.76, -0.22),
                at(-0.22, -0.76),
                at(0.74, -0.76),
                at(0.74, 0.22),
                at(-0.22, 0.76),
                at(-0.76, 0.22),
            ];
            if !dark {
                fill_fan(p, c, &pts, duotone);
            }
            let mut closed = pts.to_vec();
            closed.push(pts[0]);
            round_polyline(p, &closed, st);
            p.circle_filled(at(0.28, -0.28), s * 0.15, color);
        }
        Icon::Hd => {
            let box_r = Rect::from_two_pos(at(-0.88, -0.58), at(0.88, 0.58));
            if !dark {
                p.rect_filled(box_r, s * 0.22, duotone);
            }
            p.rect_stroke(box_r, s * 0.22, st, StrokeKind::Middle);
            p.text(
                c,
                Align2::CENTER_CENTER,
                "HD",
                FontId::new((s * 0.78).max(8.5), semibold()),
                color,
            );
        }
        Icon::ListNumbered => {
            round_line(p, at(-0.34, -0.72), at(-0.46, 0.72), st);
            round_line(p, at(0.42, -0.72), at(0.30, 0.72), st);
            round_line(p, at(-0.74, -0.26), at(0.74, -0.26), st);
            round_line(p, at(-0.78, 0.28), at(0.70, 0.28), st);
        }
        Icon::ArrowUp => {
            round_line(p, at(0.0, 0.68), at(0.0, -0.64), st);
            round_polyline(p, &[at(-0.46, -0.18), at(0.0, -0.68), at(0.46, -0.18)], st);
        }
        Icon::ArrowDown => {
            round_line(p, at(0.0, -0.68), at(0.0, 0.64), st);
            round_polyline(p, &[at(-0.46, 0.18), at(0.0, 0.68), at(0.46, 0.18)], st);
        }
        Icon::DensityStandard => {
            for (y0, y1) in [(-0.72, -0.12), (0.12, 0.72)] {
                let r = Rect::from_two_pos(at(-0.78, y0), at(0.78, y1));
                if dark {
                    p.rect_filled(r, s * 0.18, color);
                } else {
                    p.rect_filled(r, s * 0.18, duotone);
                    p.rect_stroke(r, s * 0.18, thin, StrokeKind::Middle);
                }
            }
        }
        Icon::DensityCompact => {
            for y in [-0.52, 0.0, 0.52] {
                round_line(p, at(-0.78, y), at(0.78, y), st);
            }
        }
        Icon::DensityClean => {
            let box_r = Rect::from_two_pos(at(-0.82, -0.58), at(0.82, 0.58));
            if !dark {
                p.rect_filled(box_r, s * 0.22, duotone);
            }
            p.rect_stroke(box_r, s * 0.22, st, StrokeKind::Middle);
        }
        Icon::Timelapse => {
            p.circle_stroke(c, s * 0.78, st);
            let mut wedge = Vec::with_capacity(14);
            for i in 0..=12 {
                let a = -PI * 0.5 + PI * (i as f32 / 12.0);
                wedge.push(at(0.48 * a.cos(), 0.48 * a.sin()));
            }
            fill_fan(p, c, &wedge, color);
        }
        Icon::Bolt => {
            let pts = [
                at(0.14, -0.86),
                at(-0.54, 0.08),
                at(-0.02, 0.08),
                at(-0.18, 0.86),
                at(0.56, -0.10),
                at(0.04, -0.10),
            ];
            if dark {
                fill_fan(p, c, &pts, color);
            } else {
                fill_fan(p, c, &pts, duotone);
                let mut closed = pts.to_vec();
                closed.push(pts[0]);
                round_polyline(p, &closed, thin);
            }
        }
        Icon::Movie => {
            let box_r = Rect::from_two_pos(at(-0.82, -0.62), at(0.82, 0.68));
            if !dark {
                p.rect_filled(box_r, s * 0.20, duotone);
            }
            p.rect_stroke(box_r, s * 0.20, st, StrokeKind::Middle);
            round_line(p, at(-0.78, -0.16), at(0.78, -0.16), thin);
            round_line(p, at(-0.34, -0.58), at(-0.10, -0.18), thin);
            round_line(p, at(0.16, -0.58), at(0.40, -0.18), thin);
        }
    }
}

pub fn icon_button(ui: &mut Ui, icon: Icon, size: f32, active: bool, tip: &str) -> Response {
    icon_button_live(ui, icon, size, active, tip, -1.0)
}

pub fn icon_button_live(
    ui: &mut Ui,
    icon: Icon,
    size: f32,
    active: bool,
    tip: &str,
    phase: f32,
) -> Response {
    let (rect, resp) = ui.allocate_exact_size(vec2(size, size), Sense::click());
    if resp.clicked() {
        mark_clicked(ui, resp.id);
    }
    let hover = spring_bool(
        ui.ctx(),
        resp.id.with("hover"),
        resp.hovered(),
        0.14,
        1.0,
        false,
    );
    let on = spring_bool(ui.ctx(), resp.id.with("active"), active, 0.2, 1.0, false);
    let press = if resp.is_pointer_button_down_on() {
        1.0
    } else {
        0.0
    };
    let pulse = click_pulse(ui, resp.id, 0.32);
    let p = ui.painter();
    let dark = is_dark();
    let rest_fill = if dark {
        Color32::from_white_alpha(8)
    } else {
        Color32::from_black_alpha(11)
    };
    let hover_fill = if dark {
        Color32::from_rgb(24, 24, 28)
    } else {
        Color32::from_rgb(232, 232, 239)
    };
    let idle_bg = mix(rest_fill, hover_fill, hover);
    let bg_col = mix(idle_bg, pill_fill(), on);
    let rad = size * 0.5 * (0.94 + 0.06 * hover.max(on)) * (1.0 - 0.06 * press);
    p.circle_filled(rect.center(), rad, bg_col);
    let bounce = (pulse * PI).sin() * 0.1;
    let scale = (1.0 - 0.11 * press + bounce) * (1.0 + 0.04 * hover);
    let nudge = match icon {
        Icon::Rewind | Icon::Prev => -size * 0.11 * (pulse * PI).sin(),
        Icon::Forward | Icon::Next => size * 0.11 * (pulse * PI).sin(),
        _ => 0.0,
    };
    let r = Rect::from_center_size(
        rect.center() + vec2(nudge, 0.0),
        vec2(size * 0.46 * scale, size * 0.46 * scale),
    );
    let color = mix(text(), pill_text(), on);
    if phase >= 0.0 || icon == Icon::Refresh {
        let spin = if icon == Icon::Refresh {
            phase.max(0.0) + pulse * 2.0 * PI
        } else {
            phase
        };
        paint_icon_live(p, icon, r, color, spin);
    } else {
        let glyph_dark = color_luminance(bg_col) < 0.45;
        paint_icon_themed(p, icon, r, color, glyph_dark);
    }
    paint_focus_ring(ui, &resp, rad);
    resp.on_hover_text(tip)
}

pub fn cinema_back_button(ui: &mut Ui, size: f32, tip: &str) -> Response {
    let (rect, resp) = ui.allocate_exact_size(vec2(size, size), Sense::click());
    if resp.clicked() {
        mark_clicked(ui, resp.id);
    }
    let hover = spring_bool(
        ui.ctx(),
        resp.id.with("bhov"),
        resp.hovered(),
        0.14,
        1.0,
        false,
    );
    let press = if resp.is_pointer_button_down_on() {
        1.0
    } else {
        0.0
    };
    let pulse = click_pulse(ui, resp.id, 0.28);
    let scale = (1.0 - 0.08 * press) * (1.0 + 0.03 * hover);
    let radius = size * 0.5 * scale;
    let p = ui.painter();
    let fill = mix(
        Color32::from_rgba_unmultiplied(14, 14, 17, 214),
        Color32::from_rgba_unmultiplied(26, 26, 30, 232),
        hover,
    );
    p.circle_filled(rect.center(), radius, fill);
    let nudge = -size * 0.08 * (pulse * PI).sin();
    let icon_sz = size * 0.44 * (1.0 - 0.06 * press);
    paint_icon(
        p,
        Icon::Back,
        Rect::from_center_size(rect.center() + vec2(nudge, 0.0), vec2(icon_sz, icon_sz)),
        CINEMA_INK,
    );
    paint_focus_ring(ui, &resp, radius);
    resp.on_hover_text(tip)
}

pub fn cinema_icon_button(ui: &mut Ui, icon: Icon, size: f32, active: bool, tip: &str) -> Response {
    let (rect, resp) = ui.allocate_exact_size(vec2(size, size), Sense::click());
    if resp.clicked() {
        mark_clicked(ui, resp.id);
    }
    let hover = spring_bool(
        ui.ctx(),
        resp.id.with("chov"),
        resp.hovered(),
        0.14,
        1.0,
        false,
    );
    let on = spring_bool(ui.ctx(), resp.id.with("cact"), active, 0.2, 1.0, false);
    let press = if resp.is_pointer_button_down_on() {
        1.0
    } else {
        0.0
    };
    let pulse = click_pulse(ui, resp.id, 0.32);
    let p = ui.painter();
    let idle_bg = Color32::from_rgba_unmultiplied(12, 12, 15, (64.0 + 78.0 * hover) as u8);
    let bg_col = mix(idle_bg, accent_fill(), on);
    let rad = size * 0.5 * (0.94 + 0.06 * hover.max(on)) * (1.0 - 0.06 * press);
    p.circle_filled(rect.center(), rad, bg_col);
    let scale = (1.0 - 0.11 * press + (pulse * PI).sin() * 0.08) * (1.0 + 0.04 * hover);
    let r = Rect::from_center_size(
        rect.center(),
        vec2(size * 0.46 * scale, size * 0.46 * scale),
    );
    let color = mix(CINEMA_INK, accent(), on);
    paint_icon_themed(p, icon, r, color, on < 0.5);
    paint_focus_ring(ui, &resp, rad);
    resp.on_hover_text(tip)
}

pub fn cinema_play_button(ui: &mut Ui, playing: bool, size: f32, tip: &str) -> Response {
    let (rect, resp) = ui.allocate_exact_size(vec2(size, size), Sense::click());
    if resp.clicked() {
        mark_clicked(ui, resp.id);
    }
    let morph = spring_bool(ui.ctx(), resp.id.with("morph"), playing, 0.22, 1.0, false);
    let press = if resp.is_pointer_button_down_on() {
        1.0
    } else {
        0.0
    };
    let hover = spring_bool(
        ui.ctx(),
        resp.id.with("hover"),
        resp.hovered(),
        0.15,
        1.0,
        false,
    );
    let scale = 1.0 - 0.08 * press + 0.05 * hover;
    let p = ui.painter();
    let rad = size * 0.5 * scale;
    if hover > 0.04 {
        p.circle_filled(
            rect.center(),
            rad + 4.0 * hover,
            Color32::from_white_alpha((32.0 * hover) as u8),
        );
    }
    p.circle_filled(rect.center(), rad, mix(CINEMA_INK, Color32::WHITE, hover));
    let r = Rect::from_center_size(
        rect.center(),
        vec2(size * 0.39 * scale, size * 0.39 * scale),
    );
    paint_play_pause(p, r, PITCH, morph);
    paint_focus_ring(ui, &resp, rad);
    resp.on_hover_text(tip)
}

pub fn cinema_chip(ui: &mut Ui, text_str: &str, active: bool) -> Response {
    let font = FontId::new(
        12.0,
        if active {
            semibold()
        } else {
            FontFamily::Proportional
        },
    );
    let galley = ui
        .painter()
        .layout_no_wrap(text_str.to_string(), font, CINEMA_INK);
    let size = galley.size() + vec2(20.0, 10.0);
    let (rect, resp) = ui.allocate_exact_size(size, Sense::click());
    let on = spring_bool(ui.ctx(), resp.id.with("on"), active, 0.2, 1.0, false);
    let hover = spring_bool(
        ui.ctx(),
        resp.id.with("hover"),
        resp.hovered(),
        0.14,
        1.0,
        false,
    );
    let press = if resp.is_pointer_button_down_on() {
        0.96
    } else {
        1.0
    };
    let r = Rect::from_center_size(rect.center(), rect.size() * press);
    let idle_fill = Color32::from_rgba_unmultiplied(14, 14, 17, 196);
    let hover_fill = Color32::from_rgba_unmultiplied(26, 26, 30, 228);
    let bg_col = mix(mix(idle_fill, hover_fill, hover), accent_fill(), on);
    ui.painter().rect_filled(r, r.height() / 2.0, bg_col);
    let col = mix(mix(CINEMA_INK2, CINEMA_INK, hover), accent(), on);
    ui.painter()
        .galley_with_override_text_color(r.center() - galley.size() * 0.5, galley, col);
    resp
}

pub fn chip(ui: &mut Ui, text_str: &str, active: bool) -> Response {
    chip_colored(ui, None, text_str, active, pill_fill())
}

pub fn chip_icon(
    ui: &mut Ui,
    icon: Icon,
    text_str: &str,
    active: bool,
    _tint: Color32,
) -> Response {
    chip_colored(ui, Some(icon), text_str, active, pill_fill())
}

pub fn chip_colored(
    ui: &mut Ui,
    icon: Option<Icon>,
    text_str: &str,
    active: bool,
    _tint: Color32,
) -> Response {
    let font = FontId::new(
        12.5,
        if active {
            semibold()
        } else {
            FontFamily::Proportional
        },
    );
    let galley = ui
        .painter()
        .layout_no_wrap(text_str.to_string(), font, text());
    let icon_w = if icon.is_some() { 18.0 } else { 0.0 };
    let size = galley.size() + vec2(22.0 + icon_w, 12.0);
    let (rect, resp) = ui.allocate_exact_size(size, Sense::click());
    if resp.clicked() {
        mark_clicked(ui, resp.id);
    }
    let on = spring_bool(ui.ctx(), resp.id.with("on"), active, 0.2, 1.0, false);
    let hover = spring_bool(
        ui.ctx(),
        resp.id.with("hover"),
        resp.hovered(),
        0.14,
        1.0,
        false,
    );
    let press = if resp.is_pointer_button_down_on() {
        0.96
    } else {
        1.0
    };
    let r = Rect::from_center_size(rect.center(), rect.size() * press);
    let base = card_hi();
    let hover_bg = card_max();
    let idle = mix(base, hover_bg, hover);
    let bg_col = mix(idle, mix(pill_fill(), pill_text(), hover * 0.12), on);
    ui.painter().rect_filled(r, r.height() / 2.0, bg_col);
    if !is_dark() && on < 0.5 {
        ui.painter().rect_stroke(
            r,
            r.height() / 2.0,
            Stroke::new(1.0, border_subtle().gamma_multiply(0.75)),
            StrokeKind::Inside,
        );
    }
    let fg_col = mix(mix(text2(), text(), hover), pill_text(), on);
    let start_x = r.center().x - (galley.size().x + icon_w) * 0.5;
    if let Some(ic) = icon {
        let ic_col = mix(text2(), pill_text(), on);
        let glyph_dark = color_luminance(bg_col) < 0.45;
        paint_icon_themed(
            ui.painter(),
            ic,
            Rect::from_center_size(pos2(start_x + 6.5, r.center().y), vec2(12.5, 12.5)),
            ic_col,
            glyph_dark,
        );
    }
    ui.painter().galley_with_override_text_color(
        pos2(start_x + icon_w, r.center().y - galley.size().y / 2.0),
        galley,
        fg_col,
    );
    let rad = r.height() / 2.0;
    paint_focus_ring(ui, &resp, rad);
    resp
}

/// Fixed-width pill chip for uniform segmented rows and grids.
pub fn chip_fixed(ui: &mut Ui, text_str: &str, width: f32, active: bool) -> Response {
    chip_fixed_icon(ui, None, text_str, width, active, pill_fill())
}

pub fn chip_fixed_icon(
    ui: &mut Ui,
    icon: Option<Icon>,
    text_str: &str,
    width: f32,
    active: bool,
    _tint: Color32,
) -> Response {
    let font = FontId::new(
        12.5,
        if active {
            semibold()
        } else {
            FontFamily::Proportional
        },
    );
    let galley = ui
        .painter()
        .layout_no_wrap(text_str.to_string(), font, text());
    let icon_w = if icon.is_some() { 16.0 } else { 0.0 };
    let size = vec2(width.max(44.0), 31.0);
    let (rect, resp) = ui.allocate_exact_size(size, Sense::click());
    if resp.clicked() {
        mark_clicked(ui, resp.id);
    }
    let on = spring_bool(ui.ctx(), resp.id.with("on"), active, 0.2, 1.0, false);
    let hover = spring_bool(
        ui.ctx(),
        resp.id.with("hover"),
        resp.hovered(),
        0.14,
        1.0,
        false,
    );
    let press = if resp.is_pointer_button_down_on() {
        0.96
    } else {
        1.0
    };
    let r = Rect::from_center_size(rect.center(), rect.size() * press);
    let idle = mix(card_hi(), card_max(), hover);
    let bg_col = mix(idle, mix(pill_fill(), pill_text(), hover * 0.12), on);
    ui.painter().rect_filled(r, r.height() / 2.0, bg_col);
    let color = mix(mix(text2(), text(), hover), pill_text(), on);
    let cp = ui.painter().with_clip_rect(r.shrink2(vec2(5.0, 2.0)));
    let start_x = (r.center().x - (galley.size().x + icon_w) * 0.5).max(r.left() + 6.0);
    if let Some(ic) = icon {
        let glyph_dark = color_luminance(bg_col) < 0.45;
        paint_icon_themed(
            &cp,
            ic,
            Rect::from_center_size(pos2(start_x + 6.0, r.center().y), vec2(12.0, 12.0)),
            color,
            glyph_dark,
        );
    }
    cp.galley_with_override_text_color(
        pos2(start_x + icon_w, r.center().y - galley.size().y / 2.0),
        galley,
        color,
    );
    paint_focus_ring(ui, &resp, r.height() / 2.0);
    resp
}

/// Sleek segmented pill tray with spring-gliding glass indicator.
pub fn segmented_tabs<T: Copy + PartialEq>(
    ui: &mut Ui,
    id: egui::Id,
    active: T,
    items: &[(T, &str)],
    height: f32,
) -> Option<T> {
    let w = ui.available_width().max(120.0);
    let (rect, _) = ui.allocate_exact_size(vec2(w, height), Sense::hover());
    let p = ui.painter().clone();
    let r_outer = height * 0.5;
    let r_inner = (r_outer - 3.0).max(6.0);
    p.rect_filled(rect, r_outer, card());
    let idx = items.iter().position(|(t, _)| *t == active).unwrap_or(0);
    let smooth_idx = spring_f32(ui.ctx(), id, idx as f32, 0.22, 1.0, false);
    let cell_w = w / items.len().max(1) as f32;
    let pill = Rect::from_min_size(
        pos2(rect.left() + smooth_idx * cell_w, rect.top()),
        vec2(cell_w, rect.height()),
    )
    .shrink(3.0);
    p.rect_filled(
        pill.translate(vec2(0.0, 1.0)),
        r_inner,
        Color32::from_black_alpha(if is_dark() { 68 } else { 14 }),
    );
    p.rect_filled(pill, r_inner, card_max());
    let mut picked = None;
    for (i, (val, label)) in items.iter().enumerate() {
        let cell = Rect::from_min_size(
            pos2(rect.left() + i as f32 * cell_w, rect.top()),
            vec2(cell_w, rect.height()),
        );
        let resp = ui.interact(cell, id.with(("seg", i)), Sense::click());
        if resp.clicked() {
            picked = Some(*val);
        }
        let col = if i == idx || resp.hovered() {
            text()
        } else {
            text2()
        };
        let font = if i == idx {
            FontId::new(12.5, semibold())
        } else {
            FontId::proportional(12.5)
        };
        p.text(cell.center(), Align2::CENTER_CENTER, *label, font, col);
    }
    picked
}

/// Segmented tabs with crisp monochrome icons beside labels.
pub fn segmented_tabs_with_icons<T: Copy + PartialEq>(
    ui: &mut Ui,
    id: egui::Id,
    active: T,
    items: &[(T, Icon, &str)],
    height: f32,
) -> Option<T> {
    let w = ui.available_width().max(120.0);
    let (rect, _) = ui.allocate_exact_size(vec2(w, height), Sense::hover());
    let p = ui.painter().clone();
    let r_outer = height * 0.5;
    let r_inner = (r_outer - 3.0).max(6.0);
    p.rect_filled(rect, r_outer, card());
    let idx = items.iter().position(|(t, _, _)| *t == active).unwrap_or(0);
    let smooth_idx = spring_f32(ui.ctx(), id, idx as f32, 0.22, 1.0, false);
    let cell_w = w / items.len().max(1) as f32;
    let pill = Rect::from_min_size(
        pos2(rect.left() + smooth_idx * cell_w, rect.top()),
        vec2(cell_w, rect.height()),
    )
    .shrink(3.0);
    p.rect_filled(
        pill.translate(vec2(0.0, 1.0)),
        r_inner,
        Color32::from_black_alpha(if is_dark() { 68 } else { 14 }),
    );
    p.rect_filled(pill, r_inner, card_max());
    let mut picked = None;
    for (i, (val, icon, label)) in items.iter().enumerate() {
        let cell = Rect::from_min_size(
            pos2(rect.left() + i as f32 * cell_w, rect.top()),
            vec2(cell_w, rect.height()),
        );
        let resp = ui.interact(cell, id.with(("segi", i)), Sense::click());
        if resp.clicked() {
            picked = Some(*val);
        }
        let col = if i == idx || resp.hovered() {
            text()
        } else {
            text2()
        };
        let font = if i == idx {
            FontId::new(12.0, semibold())
        } else {
            FontId::proportional(12.0)
        };
        let g = p.layout_no_wrap(label.to_string(), font, col);
        let show_ic = cell_w >= 82.0 && (g.size().x + 22.0) <= cell_w;
        let ic_w = if show_ic { 14.0 } else { 0.0 };
        let cp = p.with_clip_rect(cell.shrink2(vec2(3.0, 1.0)));
        let start_x = (cell.center().x - (g.size().x + ic_w) * 0.5).max(cell.left() + 4.0);
        if show_ic {
            paint_icon(
                &cp,
                *icon,
                Rect::from_center_size(pos2(start_x + 5.0, cell.center().y), vec2(11.5, 11.5)),
                col,
            );
        }
        cp.galley_with_override_text_color(
            pos2(start_x + ic_w, cell.center().y - g.size().y * 0.5),
            g,
            col,
        );
    }
    picked
}

/// Compact icon-only pill button with tooltip for simplified filter & sort controls.
pub fn icon_pill(ui: &mut Ui, icon: Icon, active: bool, tip: &str) -> Response {
    icon_badge_chip(ui, icon, None, active, tip)
}

/// Compact icon pill with optional short numeric badge (e.g. count), keeping long names out of the UI.
pub fn icon_badge_chip(
    ui: &mut Ui,
    icon: Icon,
    badge: Option<&str>,
    active: bool,
    tip: &str,
) -> Response {
    let font = FontId::new(
        11.5,
        if active {
            semibold()
        } else {
            FontFamily::Proportional
        },
    );
    let badge_galley = badge.map(|b| ui.painter().layout_no_wrap(b.to_string(), font, text()));
    let w = match &badge_galley {
        Some(g) => (28.0 + g.size().x + 8.0).max(38.0),
        None => 36.0,
    };
    let (rect, resp) = ui.allocate_exact_size(vec2(w, 30.0), Sense::click());
    if resp.clicked() {
        mark_clicked(ui, resp.id);
    }
    let on = spring_bool(ui.ctx(), resp.id.with("on"), active, 0.2, 1.0, false);
    let hover = spring_bool(
        ui.ctx(),
        resp.id.with("hover"),
        resp.hovered(),
        0.14,
        1.0,
        false,
    );
    let press = if resp.is_pointer_button_down_on() {
        0.95
    } else {
        1.0
    };
    let r = Rect::from_center_size(rect.center(), rect.size() * press);
    let idle = mix(card_hi(), card_max(), hover);
    let bg_col = mix(idle, pill_fill(), on);
    ui.painter().rect_filled(r, r.height() * 0.5, bg_col);
    let fg_col = mix(mix(text2(), text(), hover), pill_text(), on);
    let glyph_dark = if on > 0.5 { !is_dark() } else { is_dark() };
    let icon_cx = if let Some(g) = &badge_galley {
        let total = 14.0 + 4.0 + g.size().x;
        let start = r.center().x - total * 0.5;
        ui.painter().galley_with_override_text_color(
            pos2(start + 18.0, r.center().y - g.size().y * 0.5),
            g.clone(),
            fg_col,
        );
        start + 7.0
    } else {
        r.center().x
    };
    paint_icon_themed(
        ui.painter(),
        icon,
        Rect::from_center_size(pos2(icon_cx, r.center().y), vec2(14.0, 14.0)),
        fg_col,
        glyph_dark,
    );
    paint_focus_ring(ui, &resp, r.height() * 0.5);
    resp.on_hover_text(tip)
}

/// Icon-only segmented tray with spring-gliding indicator and hover tooltips.
pub fn segmented_icons<T: Copy + PartialEq>(
    ui: &mut Ui,
    id: egui::Id,
    active: T,
    items: &[(T, Icon, &str)],
    height: f32,
) -> Option<T> {
    let w = ui.available_width().max(100.0);
    let (rect, _) = ui.allocate_exact_size(vec2(w, height), Sense::hover());
    let p = ui.painter().clone();
    let r_outer = height * 0.5;
    let r_inner = (r_outer - 3.0).max(6.0);
    p.rect_filled(rect, r_outer, card());
    let idx = items.iter().position(|(t, _, _)| *t == active).unwrap_or(0);
    let smooth_idx = spring_f32(ui.ctx(), id, idx as f32, 0.22, 1.0, false);
    let cell_w = w / items.len().max(1) as f32;
    let pill = Rect::from_min_size(
        pos2(rect.left() + smooth_idx * cell_w, rect.top()),
        vec2(cell_w, rect.height()),
    )
    .shrink(3.0);
    p.rect_filled(
        pill.translate(vec2(0.0, 1.0)),
        r_inner,
        Color32::from_black_alpha(if is_dark() { 68 } else { 14 }),
    );
    p.rect_filled(pill, r_inner, card_max());
    let mut picked = None;
    for (i, (val, icon, tip)) in items.iter().enumerate() {
        let cell = Rect::from_min_size(
            pos2(rect.left() + i as f32 * cell_w, rect.top()),
            vec2(cell_w, rect.height()),
        );
        let resp = ui.interact(cell, id.with(("segicon", i)), Sense::click());
        if resp.clicked() {
            picked = Some(*val);
        }
        let col = if i == idx || resp.hovered() {
            text()
        } else {
            text2()
        };
        paint_icon(
            &p,
            *icon,
            Rect::from_center_size(cell.center(), vec2(14.0, 14.0)),
            col,
        );
        let _ = resp.on_hover_text(*tip);
    }
    picked
}

pub fn pill_button(ui: &mut Ui, icon: Option<Icon>, text_str: &str, primary: bool) -> Response {
    pill_button_colored(ui, icon, text_str, pill_fill(), primary)
}

pub fn pill_button_colored(
    ui: &mut Ui,
    icon: Option<Icon>,
    text_str: &str,
    _tint: Color32,
    primary: bool,
) -> Response {
    let font = FontId::new(13.0, semibold());
    let galley = ui
        .painter()
        .layout_no_wrap(text_str.to_string(), font, text());
    let icon_w = if icon.is_some() { 20.0 } else { 0.0 };
    let size = vec2(galley.size().x + icon_w + 28.0, 35.0);
    let (rect, resp) = ui.allocate_exact_size(size, Sense::click());
    let hover = spring_bool(
        ui.ctx(),
        resp.id.with("hover"),
        resp.hovered(),
        0.14,
        1.0,
        false,
    );
    let press = if resp.is_pointer_button_down_on() {
        0.97
    } else {
        1.0
    };
    let r = Rect::from_center_size(rect.center(), rect.size() * press);
    let p = ui.painter();
    let bg_col = if primary {
        let base_c = pill_fill();
        let hov_c = mix(base_c, pill_text(), 0.14);
        let c = mix(base_c, hov_c, hover);
        p.rect_filled(r, r.height() / 2.0, c);
        c
    } else {
        let bg_col = mix(card_hi(), card_max(), hover);
        p.rect_filled(r, r.height() / 2.0, bg_col);
        p.rect_stroke(
            r,
            r.height() / 2.0,
            Stroke::new(1.0, border_subtle().gamma_multiply(0.9)),
            StrokeKind::Inside,
        );
        bg_col
    };
    let fg = if primary { pill_text() } else { text() };
    let start_x = r.center().x - (galley.size().x + icon_w) / 2.0;
    if let Some(ic) = icon {
        let ir = Rect::from_center_size(pos2(start_x + 7.0, r.center().y), vec2(14.0, 14.0));
        paint_icon_themed(p, ic, ir, fg, color_luminance(bg_col) < 0.45);
    }
    p.galley_with_override_text_color(
        pos2(start_x + icon_w, r.center().y - galley.size().y / 2.0),
        galley,
        fg,
    );
    paint_focus_ring(ui, &resp, r.height() * 0.5);
    resp
}

pub fn switch(ui: &mut Ui, on: &mut bool, label: &str) -> Response {
    switch_colored(ui, on, label, None, pill_fill())
}

pub fn switch_colored(
    ui: &mut Ui,
    on: &mut bool,
    label: &str,
    icon: Option<Icon>,
    _tint: Color32,
) -> Response {
    let w = ui.available_width();
    let (rect, mut resp) = ui.allocate_exact_size(vec2(w, 34.0), Sense::click());
    if resp.clicked() {
        *on = !*on;
        resp.mark_changed();
    }
    let t = spring_bool(ui.ctx(), resp.id, *on, 0.22, 0.9, false);
    let p = ui.painter();
    let icon_pad = if icon.is_some() { 24.0 } else { 0.0 };
    if let Some(ic) = icon {
        let ic_col = mix(text3(), text(), t);
        paint_icon(
            p,
            ic,
            Rect::from_center_size(pos2(rect.left() + 8.0, rect.center().y), vec2(14.0, 14.0)),
            ic_col,
        );
    }
    let label_w = (w - 54.0 - icon_pad).max(40.0);
    let galley = p.layout(
        label.to_string(),
        FontId::proportional(13.5),
        text(),
        label_w,
    );
    p.galley(
        pos2(
            rect.left() + icon_pad,
            rect.center().y - galley.size().y / 2.0,
        ),
        galley,
        text(),
    );
    let sw = Rect::from_min_size(
        pos2(rect.right() - 42.0, rect.center().y - 11.5),
        vec2(40.0, 23.0),
    );
    p.rect_filled(sw, 11.5, mix(track_neutral(), pill_fill(), t));
    let off_knob = if is_dark() {
        Color32::from_rgb(152, 152, 157)
    } else {
        Color32::WHITE
    };
    let knob = mix(off_knob, pill_text(), t);
    let x = egui::lerp(sw.left() + 11.5..=sw.right() - 11.5, t);
    if !is_dark() && t < 0.5 {
        p.circle_filled(
            pos2(x, sw.center().y + 0.8),
            9.0,
            Color32::from_black_alpha(28),
        );
    }
    p.circle_filled(pos2(x, sw.center().y), 9.0, knob);
    resp
}

pub fn section(ui: &mut Ui, text_str: &str) {
    ui.add_space(12.0);
    ui.label(
        RichText::new(text_str)
            .size(11.0)
            .family(semibold())
            .color(text3()),
    );
    ui.add_space(4.0);
}

#[allow(dead_code)]
pub fn section_row(ui: &mut Ui, title: &str, meta: &str, _accent_dot: bool) {
    section_row_colored(ui, title, meta, None)
}

pub fn section_row_colored(ui: &mut Ui, title: &str, meta: &str, _dot_color: Option<Color32>) {
    ui.add_space(10.0);
    ui.horizontal(|ui| {
        ui.label(
            RichText::new(title)
                .size(16.0)
                .family(semibold())
                .color(text()),
        );
        if !meta.is_empty() {
            ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                ui.label(RichText::new(meta).size(11.0).monospace().color(text3()));
            });
        }
    });
    ui.add_space(5.0);
}

/// Paints a video thumbnail with crisp rounded corners and flat monochrome placeholder.
pub fn paint_rounded_thumb(
    ui: &Ui,
    rect: Rect,
    radius: f32,
    thumb: Option<&egui::TextureHandle>,
    icon_size: f32,
) {
    let p = ui.painter();
    match thumb {
        Some(t) => {
            egui::Image::from_texture(t)
                .corner_radius(radius)
                .paint_at(ui, rect);
        }
        None => {
            p.rect_filled(rect, radius, card_hi());
            let disc_bg = if is_dark() {
                Color32::from_white_alpha(15)
            } else {
                Color32::from_white_alpha(224)
            };
            p.circle_filled(rect.center(), icon_size * 0.86, disc_bg);
            paint_icon(
                p,
                Icon::Play,
                Rect::from_center_size(
                    rect.center() + vec2(icon_size * 0.06, 0.0),
                    vec2(icon_size * 0.72, icon_size * 0.72),
                ),
                text(),
            );
        }
    }
}

pub fn fmt_count(n: usize) -> String {
    let s = n.to_string();
    let bytes = s.as_bytes();
    let mut out = String::with_capacity(s.len() + s.len() / 3);
    for (i, &b) in bytes.iter().enumerate() {
        if i > 0 && (bytes.len() - i).is_multiple_of(3) {
            out.push(',');
        }
        out.push(b as char);
    }
    out
}

/// Clean monochrome Apple-style continuous capsule slider.
pub fn gravit_slider(
    ui: &mut Ui,
    id: egui::Id,
    value: &mut f64,
    range: std::ops::RangeInclusive<f64>,
    step: f64,
    width: f32,
) -> Response {
    gravit_slider_colored(ui, id, value, range, step, width, pill_fill(), pill_fill())
}

#[allow(clippy::too_many_arguments)]
pub fn gravit_slider_colored(
    ui: &mut Ui,
    id: egui::Id,
    value: &mut f64,
    range: std::ops::RangeInclusive<f64>,
    step: f64,
    width: f32,
    _left_col: Color32,
    _right_col: Color32,
) -> Response {
    let w = width.max(60.0);
    let (rect, mut resp) = ui.allocate_exact_size(vec2(w, 26.0), Sense::click_and_drag());
    let min_v = *range.start();
    let max_v = *range.end();
    let span = (max_v - min_v).abs().max(1e-9);

    let map_x = |x: f32| -> f64 {
        let pad = 8.0;
        let usable = (rect.width() - pad * 2.0).max(1.0);
        let frac = ((x - (rect.left() + pad)) / usable).clamp(0.0, 1.0) as f64;
        let raw = min_v + frac * span;
        if step > 0.0 {
            ((raw - min_v) / step).round() * step + min_v
        } else {
            raw
        }
        .clamp(min_v.min(max_v), min_v.max(max_v))
    };

    if resp.dragged() || resp.drag_started() || resp.clicked() {
        if let Some(pp) = resp.interact_pointer_pos() {
            let next = map_x(pp.x);
            if (next - *value).abs() > 1e-9 {
                *value = next;
                resp.mark_changed();
            }
        }
    }

    let hover = spring_bool(
        ui.ctx(),
        id.with("shov"),
        resp.hovered() || resp.dragged(),
        0.14,
        1.0,
        false,
    );
    let frac = ((*value - min_v) / span).clamp(0.0, 1.0) as f32;
    let p = ui.painter();
    let pad = 8.0;
    let track = Rect::from_min_max(
        pos2(rect.left() + pad, rect.center().y - 2.2),
        pos2(rect.right() - pad, rect.center().y + 2.2),
    );
    p.rect_filled(track, 2.2, track_neutral());
    let fill_w = (track.width() * frac).max(0.0);
    if fill_w > 0.5 {
        let fill_rect = Rect::from_min_size(track.min, vec2(fill_w, 4.4));
        p.rect_filled(fill_rect, 2.2, pill_fill());
    }
    let thumb_x = track.left() + fill_w;
    let center = pos2(thumb_x, rect.center().y);
    if hover > 0.02 {
        p.circle_filled(
            center,
            11.5 + 2.5 * hover,
            text().gamma_multiply(0.14 * hover),
        );
    }
    let thumb_r = 7.0 + 1.0 * hover;
    if !is_dark() {
        p.circle_filled(
            center + vec2(0.0, 1.0),
            thumb_r,
            Color32::from_black_alpha(32),
        );
    }
    p.circle_filled(center, thumb_r, Color32::WHITE);
    resp
}

pub fn gravit_slider_row(
    ui: &mut Ui,
    id: egui::Id,
    title: &str,
    value_label: &str,
    value: &mut f64,
    range: std::ops::RangeInclusive<f64>,
    step: f64,
) -> Response {
    ui.horizontal(|ui| {
        ui.label(RichText::new(title).size(13.5).color(text()));
        ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
            ui.label(
                RichText::new(value_label)
                    .size(12.5)
                    .monospace()
                    .family(semibold())
                    .color(text()),
            );
        });
    });
    let w = ui.available_width();
    gravit_slider(ui, id, value, range, step, w)
}

/// Custom vertical monochrome fader for the 5-band Equalizer.
#[allow(dead_code)]
pub fn gravit_eq_vertical_slider(
    ui: &mut Ui,
    id: egui::Id,
    value: &mut f32,
    range: std::ops::RangeInclusive<f32>,
    step: f32,
    height: f32,
) -> Response {
    gravit_eq_vertical_slider_colored(ui, id, value, range, step, height, text())
}

pub fn gravit_eq_vertical_slider_colored(
    ui: &mut Ui,
    id: egui::Id,
    value: &mut f32,
    range: std::ops::RangeInclusive<f32>,
    step: f32,
    height: f32,
    col: Color32,
) -> Response {
    let (rect, mut resp) =
        ui.allocate_exact_size(vec2(32.0, height.max(76.0)), Sense::click_and_drag());
    let min_v = *range.start();
    let max_v = *range.end();
    let span = (max_v - min_v).abs().max(1e-5);
    let pad = 9.0;
    let usable = (rect.height() - pad * 2.0).max(1.0);

    let map_y = |y: f32| -> f32 {
        let frac = (1.0 - (y - (rect.top() + pad)) / usable).clamp(0.0, 1.0);
        let raw = min_v + frac * span;
        if step > 0.0 {
            ((raw - min_v) / step).round() * step + min_v
        } else {
            raw
        }
        .clamp(min_v.min(max_v), min_v.max(max_v))
    };

    if resp.dragged() || resp.drag_started() || resp.clicked() {
        if let Some(pp) = resp.interact_pointer_pos() {
            let next = map_y(pp.y);
            if (next - *value).abs() > 1e-4 {
                *value = next;
                resp.mark_changed();
            }
        }
    }

    let hover = spring_bool(
        ui.ctx(),
        id.with("eqhov"),
        resp.hovered() || resp.dragged(),
        0.14,
        1.0,
        false,
    );
    let frac = ((*value - min_v) / span).clamp(0.0, 1.0);
    let p = ui.painter();
    let track = Rect::from_min_max(
        pos2(rect.center().x - 2.2, rect.top() + pad),
        pos2(rect.center().x + 2.2, rect.bottom() - pad),
    );
    p.rect_filled(track, 2.2, track_neutral());
    let zero_y = track.center().y;
    let thumb_y = track.bottom() - track.height() * frac;
    let fill_top = thumb_y.min(zero_y);
    let fill_bot = thumb_y.max(zero_y);
    if fill_bot - fill_top > 0.5 {
        p.rect_filled(
            Rect::from_min_max(pos2(track.left(), fill_top), pos2(track.right(), fill_bot)),
            2.2,
            col,
        );
    }
    let center = pos2(track.center().x, thumb_y);
    if hover > 0.02 {
        p.circle_filled(center, 11.0 + 2.0 * hover, col.gamma_multiply(0.20 * hover));
    }
    let thumb_r = 6.5 + 1.0 * hover;
    if !is_dark() {
        p.circle_filled(
            center + vec2(0.0, 1.0),
            thumb_r,
            Color32::from_black_alpha(32),
        );
    }
    p.circle_filled(center, thumb_r, Color32::WHITE);
    resp
}

/// Full-capsule Apple monochrome search pill with crisp focus state.
pub fn search_field(ui: &mut Ui, id: egui::Id, query: &mut String, hint: &str, width: f32) -> bool {
    let w = width.max(140.0);
    let mut cleared = false;
    let focused = ui.ctx().memory(|m| m.has_focus(id));
    let fill_col = if is_dark() {
        if focused {
            Color32::from_rgb(32, 33, 39)
        } else {
            Color32::from_rgb(28, 29, 34)
        }
    } else if focused {
        card_max()
    } else {
        card()
    };
    let _resp = egui::Frame::new()
        .fill(fill_col)
        .stroke(Stroke::NONE)
        .corner_radius(18.0)
        .inner_margin(Margin::symmetric(14, 7))
        .show(ui, |ui| {
            ui.set_width((w - 28.0).max(100.0));
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = 8.0;
                let (ic_r, _) = ui.allocate_exact_size(vec2(14.0, 22.0), Sense::hover());
                paint_icon(
                    ui.painter(),
                    Icon::Search,
                    Rect::from_center_size(ic_r.center(), vec2(13.0, 13.0)),
                    if focused { text() } else { text3() },
                );
                let clear_reserved = if query.is_empty() { 0.0 } else { 24.0 };
                let edit_w = (ui.available_width() - clear_reserved - 4.0).max(60.0);
                ui.add(
                    egui::TextEdit::singleline(query)
                        .id(id)
                        .frame(egui::Frame::NONE)
                        .hint_text(RichText::new(hint).color(text3()))
                        .desired_width(edit_w),
                );
                if !query.is_empty() {
                    let (clr_r, clr_resp) =
                        ui.allocate_exact_size(vec2(20.0, 20.0), Sense::click());
                    let hov = if clr_resp.hovered() { 1.0 } else { 0.0 };
                    ui.painter().circle_filled(
                        clr_r.center(),
                        9.0,
                        mix(track_neutral(), card_hi(), hov),
                    );
                    paint_icon(
                        ui.painter(),
                        Icon::Close,
                        Rect::from_center_size(clr_r.center(), vec2(8.0, 8.0)),
                        text2(),
                    );
                    if clr_resp.on_hover_text("Clear search").clicked() {
                        query.clear();
                        cleared = true;
                    }
                }
            });
        })
        .response;
    cleared
}

/// Clean rounded borderless text input box.
pub fn text_input_box(ui: &mut Ui, text_buf: &mut String, hint: &str, width: f32) -> Response {
    let mut inner_resp: Option<Response> = None;
    let input_fill = if is_dark() {
        Color32::from_rgb(26, 26, 32)
    } else {
        bg()
    };
    let input_stroke = if is_dark() {
        Stroke::new(1.0, Color32::from_rgba_unmultiplied(255, 255, 255, 24))
    } else {
        Stroke::new(1.0, border_subtle().gamma_multiply(0.5))
    };
    egui::Frame::new()
        .fill(input_fill)
        .stroke(input_stroke)
        .corner_radius(12.0)
        .inner_margin(Margin::symmetric(12, 8))
        .show(ui, |ui| {
            ui.set_width((width - 24.0).max(80.0));
            let r = ui.add(
                egui::TextEdit::singleline(text_buf)
                    .frame(egui::Frame::NONE)
                    .hint_text(RichText::new(hint).color(text3()))
                    .desired_width(ui.available_width()),
            );
            inner_resp = Some(r);
        });
    inner_resp.expect("text_input_box rendered")
}

/// Bento option row with accent check indicator.
pub fn selectable_row(
    ui: &mut Ui,
    title: &str,
    subtitle: Option<&str>,
    selected: bool,
) -> Response {
    let w = ui.available_width();
    let h = if subtitle.is_some() { 46.0 } else { 36.0 };
    let (rect, resp) = ui.allocate_exact_size(vec2(w, h), Sense::click());
    let hover = spring_bool(
        ui.ctx(),
        resp.id.with("hov"),
        resp.hovered(),
        0.14,
        1.0,
        false,
    );
    let sel = spring_bool(ui.ctx(), resp.id.with("sel"), selected, 0.2, 1.0, false);
    let p = ui.painter();
    let bg_col = mix(
        mix(card().gamma_multiply(0.0), card_hi(), hover),
        card_max(),
        sel,
    );
    if bg_col.a() > 2 {
        p.rect_filled(rect, 11.0, bg_col);
    }
    let max_chars = ((w - 48.0) / 7.5).max(12.0) as usize;
    if let Some(sub) = subtitle {
        p.text(
            pos2(rect.left() + 12.0, rect.center().y - 8.0),
            Align2::LEFT_CENTER,
            ellipsize(title, max_chars),
            FontId::new(13.5, semibold()),
            text(),
        );
        p.text(
            pos2(rect.left() + 12.0, rect.center().y + 9.0),
            Align2::LEFT_CENTER,
            ellipsize(sub, max_chars + 8),
            FontId::proportional(11.5),
            text2(),
        );
    } else {
        let font = if selected {
            FontId::new(13.0, semibold())
        } else {
            FontId::proportional(13.0)
        };
        p.text(
            pos2(rect.left() + 12.0, rect.center().y),
            Align2::LEFT_CENTER,
            ellipsize(title, max_chars),
            font,
            if selected { text() } else { text2() },
        );
    }
    if selected {
        let chk_r =
            Rect::from_center_size(pos2(rect.right() - 18.0, rect.center().y), vec2(18.0, 18.0));
        p.circle_filled(chk_r.center(), 9.0, pill_fill());
        paint_icon(
            p,
            Icon::Check,
            Rect::from_center_size(chk_r.center(), vec2(10.0, 10.0)),
            pill_text(),
        );
    }
    resp
}

pub fn empty_state_card(ui: &mut Ui, icon: Icon, title: &str, subtitle: &str) {
    empty_state_card_colored(ui, icon, text(), title, subtitle);
}

pub fn empty_state_card_colored(
    ui: &mut Ui,
    icon: Icon,
    _tint: Color32,
    title: &str,
    subtitle: &str,
) {
    bento_frame()
        .inner_margin(Margin::symmetric(24, 28))
        .show(ui, |ui| {
            ui.set_width(ui.available_width());
            ui.vertical_centered(|ui| {
                let (ic_rect, _) = ui.allocate_exact_size(vec2(52.0, 52.0), Sense::hover());
                ui.painter()
                    .circle_filled(ic_rect.center(), 26.0, card_hi());
                paint_icon(
                    ui.painter(),
                    icon,
                    Rect::from_center_size(ic_rect.center(), vec2(22.0, 22.0)),
                    text(),
                );
                ui.add_space(10.0);
                ui.label(
                    RichText::new(title)
                        .size(16.0)
                        .family(semibold())
                        .color(text()),
                );
                ui.add_space(4.0);
                ui.label(RichText::new(subtitle).size(12.5).color(text2()));
            });
        });
}

pub fn fmt_time(s: f64) -> String {
    let s = s.max(0.0) as u64;
    let (h, m, sec) = (s / 3600, (s / 60) % 60, s % 60);
    if h > 0 {
        format!("{h}:{m:02}:{sec:02}")
    } else {
        format!("{m:02}:{sec:02}")
    }
}

pub fn fmt_size(b: u64) -> String {
    let b = b as f64;
    if b >= 1e9 {
        format!("{:.1} GB", b / 1e9)
    } else if b >= 1e6 {
        format!("{:.1} MB", b / 1e6)
    } else {
        format!("{:.0} KB", b / 1e3)
    }
}

pub fn ellipsize(s: &str, max_chars: usize) -> String {
    if s.chars().count() <= max_chars {
        s.to_string()
    } else {
        let cut: String = s.chars().take(max_chars.saturating_sub(1)).collect();
        format!("{cut}…")
    }
}

#[allow(dead_code)]
pub fn settings_nav_row(ui: &mut Ui, icon: Icon, title: &str, subtitle: &str) -> Response {
    settings_nav_row_colored(ui, icon, accent(), title, subtitle)
}

pub fn settings_nav_row_colored(
    ui: &mut Ui,
    icon: Icon,
    tint: Color32,
    title: &str,
    subtitle: &str,
) -> Response {
    let w = ui.available_width();
    let (rect, resp) = ui.allocate_exact_size(vec2(w, 56.0), Sense::click());
    let hover = spring_bool(
        ui.ctx(),
        resp.id.with("hover"),
        resp.hovered(),
        0.14,
        1.0,
        false,
    );
    let p = ui.painter();
    if hover > 0.02 {
        p.rect_filled(rect, 10.0, card_hi().gamma_multiply(hover));
    }
    let icon_bg =
        Rect::from_center_size(pos2(rect.left() + 23.0, rect.center().y), vec2(34.0, 34.0));
    paint_icon_tile(p, icon_bg, 9.0, icon, tint);

    let tx = icon_bg.right() + 12.0;
    let max_chars = ((rect.right() - 28.0 - tx) / 7.2).max(12.0) as usize;
    p.text(
        pos2(tx, rect.center().y - 9.0),
        Align2::LEFT_CENTER,
        ellipsize(title, max_chars),
        FontId::new(14.5, semibold()),
        text(),
    );
    p.text(
        pos2(tx, rect.center().y + 10.0),
        Align2::LEFT_CENTER,
        ellipsize(subtitle, max_chars + 8),
        FontId::proportional(12.0),
        text2(),
    );
    paint_icon(
        p,
        Icon::Chevron,
        Rect::from_center_size(pos2(rect.right() - 12.0, rect.center().y), vec2(10.0, 12.0)),
        mix(text3(), text(), hover),
    );
    resp
}

pub fn bento_divider(ui: &mut Ui) {
    ui.add_space(2.0);
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum WindowAction {
    Minimize,
    MaximizeToggle,
    Close,
}

/// Width occupied by `window_controls_bar` for the given `compact` state.
pub fn window_controls_width(compact: bool) -> f32 {
    let btn_w = if compact { 42.0 } else { 50.0 };
    let gap = 4.0_f32;
    btn_w * 3.0 + gap * 2.0
}

/// Renders spacious Apple-styled Minimize / Maximize / Close controls without an outer card.
pub fn window_controls_bar(
    ui: &mut Ui,
    maximized: bool,
    compact: bool,
    force_dark_surface: bool,
) -> (Rect, Option<WindowAction>) {
    let btn_w = if compact { 42.0 } else { 50.0 };
    let btn_h = if compact { 26.0 } else { 32.0 };
    let gap = 4.0_f32;
    let total_w = window_controls_width(compact);
    let total_h = btn_h;
    let (controls_rect, _) = ui.allocate_exact_size(vec2(total_w, total_h), Sense::hover());

    let mut action = None;
    let dark_surface = is_dark() || force_dark_surface;
    let rest_fg = if dark_surface { CINEMA_INK2 } else { text2() };
    let hover_fg = if dark_surface { CINEMA_INK } else { text() };
    let hover_bg = if dark_surface {
        Color32::from_rgb(18, 18, 22)
    } else {
        card_hi()
    };
    let close_red = Color32::from_rgb(229, 57, 53);
    let buttons = [
        (WindowAction::Minimize, "Minimize"),
        (
            WindowAction::MaximizeToggle,
            if maximized { "Restore" } else { "Maximize" },
        ),
        (WindowAction::Close, "Close"),
    ];

    for (idx, (kind, tip)) in buttons.into_iter().enumerate() {
        let bx = controls_rect.left() + idx as f32 * (btn_w + gap);
        let by = controls_rect.top();
        let btn_rect = Rect::from_min_size(pos2(bx, by), vec2(btn_w, btn_h));
        let resp = ui.interact(btn_rect, ui.id().with(("win-ctrl", idx)), Sense::click());
        let hover = spring_bool(
            ui.ctx(),
            resp.id.with("hov"),
            resp.hovered(),
            0.12,
            1.0,
            false,
        );
        let press = if resp.is_pointer_button_down_on() {
            0.92
        } else {
            1.0
        };
        let r = Rect::from_center_size(btn_rect.center(), btn_rect.size() * press);
        let r_btn = 10.0_f32;

        let is_close = kind == WindowAction::Close;
        let fill = if is_close {
            mix(Color32::TRANSPARENT, close_red, hover)
        } else {
            mix(Color32::TRANSPARENT, hover_bg, hover)
        };
        if fill.a() > 2 {
            ui.painter().rect_filled(r, r_btn, fill);
        }

        let fg = if is_close {
            mix(rest_fg, Color32::WHITE, hover)
        } else {
            mix(rest_fg, hover_fg, hover)
        };
        let c = r.center();
        let st = Stroke::new(1.65_f32, fg);
        match kind {
            WindowAction::Minimize => {
                let bar = Rect::from_center_size(c, vec2(12.0, 1.8));
                ui.painter().rect_filled(bar, 0.9, fg);
            }
            WindowAction::MaximizeToggle => {
                if maximized {
                    let front = Rect::from_center_size(c + vec2(-1.6, 1.6), vec2(9.2, 9.2));
                    ui.painter().rect_stroke(front, 2.0, st, StrokeKind::Middle);
                    let back = Rect::from_center_size(c + vec2(1.8, -1.8), vec2(9.2, 9.2));
                    ui.painter().line_segment(
                        [
                            pos2(back.left() + 1.8, back.top()),
                            pos2(back.right(), back.top()),
                        ],
                        st,
                    );
                    ui.painter().line_segment(
                        [
                            pos2(back.right(), back.top()),
                            pos2(back.right(), back.bottom() - 1.8),
                        ],
                        st,
                    );
                } else {
                    let sq = Rect::from_center_size(c, vec2(11.0, 11.0));
                    ui.painter().rect_stroke(sq, 2.4, st, StrokeKind::Middle);
                }
            }
            WindowAction::Close => {
                let d = 5.0_f32;
                ui.painter()
                    .line_segment([pos2(c.x - d, c.y - d), pos2(c.x + d, c.y + d)], st);
                ui.painter()
                    .line_segment([pos2(c.x + d, c.y - d), pos2(c.x - d, c.y + d)], st);
            }
        }
        if resp.on_hover_text(tip).clicked() {
            action = Some(kind);
        }
    }
    (controls_rect, action)
}

#[cfg(test)]
mod tests {
    use super::*;

    static TEST_THEME_LOCK: std::sync::Mutex<()> = std::sync::Mutex::new(());

    #[test]
    fn brand_logos_decode_and_render_for_both_themes() {
        let _guard = TEST_THEME_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        let dark_img = brand_color_image(true).expect("dark brand logo PNG must decode");
        let light_img = brand_color_image(false).expect("light brand logo PNG must decode");
        assert_eq!(dark_img.size, [256, 256]);
        assert_eq!(light_img.size, [256, 256]);

        let ctx = egui::Context::default();
        setup_style(&ctx);
        for dark in [true, false] {
            apply_theme(&ctx, dark);
            let mut out = ctx.run_ui(Default::default(), |ui| {
                egui::CentralPanel::default().show(ui, |ui| {
                    let (r, _) = ui.allocate_exact_size(vec2(32.0, 32.0), Sense::hover());
                    paint_brand_badge(ui.painter(), r);
                    let (tr, _) = ui.allocate_exact_size(vec2(34.0, 34.0), Sense::hover());
                    paint_icon_tile(ui.painter(), tr, 9.0, Icon::Folder, text());
                });
            });
            assert!(!out.shapes.is_empty());
            out.textures_delta.clear();
        }
    }

    #[test]
    fn all_icons_render_cleanly_in_dark_and_light_themes() {
        let _guard = TEST_THEME_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        let icons = [
            Icon::Play,
            Icon::Pause,
            Icon::Rewind,
            Icon::Forward,
            Icon::Prev,
            Icon::Next,
            Icon::Lock,
            Icon::Unlock,
            Icon::Camera,
            Icon::Sidebar,
            Icon::Eq,
            Icon::Subs,
            Icon::Info,
            Icon::Mini,
            Icon::Tune,
            Icon::Fullscreen,
            Icon::Folder,
            Icon::Link,
            Icon::Refresh,
            Icon::Plus,
            Icon::Close,
            Icon::Volume,
            Icon::Mute,
            Icon::Sun,
            Icon::Moon,
            Icon::Speed,
            Icon::Chevron,
            Icon::Zoom,
            Icon::Star,
            Icon::StarOutline,
            Icon::Home,
            Icon::Clock,
            Icon::Settings,
            Icon::Groups,
            Icon::Replay,
            Icon::Search,
            Icon::Check,
            Icon::Back,
            Icon::Drive,
            Icon::VideoFile,
            Icon::Sparkles,
            Icon::Flame,
            Icon::Compass,
            Icon::Repeat,
            Icon::Shuffle,
            Icon::Bookmark,
            Icon::Palette,
            Icon::Eye,
            Icon::Keyboard,
            Icon::Shield,
            Icon::Download,
            Icon::Trash,
            Icon::Copy,
            Icon::Grid,
            Icon::List,
            Icon::Details,
            Icon::Flex,
            Icon::Headphones,
            Icon::Timer,
            Icon::FolderPlus,
            Icon::Rotate,
            Icon::Aspect,
            Icon::SortAlpha,
            Icon::Calendar,
            Icon::DataSize,
            Icon::Tag,
            Icon::Hd,
            Icon::ListNumbered,
            Icon::ArrowUp,
            Icon::ArrowDown,
            Icon::DensityStandard,
            Icon::DensityCompact,
            Icon::DensityClean,
            Icon::Timelapse,
            Icon::Bolt,
            Icon::Movie,
        ];
        let ctx = egui::Context::default();
        setup_style(&ctx);
        for dark in [true, false] {
            apply_theme(&ctx, dark);
            let mut out = ctx.run_ui(Default::default(), |ui| {
                egui::CentralPanel::default().show(ui, |ui| {
                    for &ic in &icons {
                        let r = Rect::from_center_size(pos2(40.0, 40.0), vec2(20.0, 20.0));
                        paint_icon_themed(ui.painter(), ic, r, text(), dark);
                    }
                    for phase in [-1.0_f32, 0.05, 0.5, 1.0] {
                        let r = Rect::from_center_size(pos2(80.0, 40.0), vec2(20.0, 20.0));
                        paint_icon_live(ui.painter(), Icon::Sun, r, text(), phase);
                    }
                });
            });
            assert!(!out.shapes.is_empty());
            out.textures_delta.clear();
        }
    }

    #[test]
    fn window_controls_bar_renders_all_three_buttons_across_themes() {
        let _guard = TEST_THEME_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        let ctx = egui::Context::default();
        setup_style(&ctx);
        for dark in [true, false] {
            apply_theme(&ctx, dark);
            for compact in [false, true] {
                let mut got_rect = Rect::NOTHING;
                let mut out = ctx.run_ui(Default::default(), |ui| {
                    egui::CentralPanel::default().show(ui, |ui| {
                        let (r, _) = window_controls_bar(ui, false, compact, false);
                        got_rect = r;
                    });
                });
                assert!((got_rect.width() - window_controls_width(compact)).abs() < 0.01);
                assert!(
                    out.shapes.len() >= 3,
                    "expected Minimize, Maximize, and Close shapes"
                );
                out.textures_delta.clear();
            }
        }
    }

    #[test]
    fn accent_presets_preserve_contrast_and_neutral_default() {
        let _guard = TEST_THEME_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        let ctx = egui::Context::default();
        setup_style(&ctx);
        set_accent_color(0);
        for dark in [true, false] {
            apply_theme(&ctx, dark);
            let def = accent();
            assert!(def.r().abs_diff(def.g()) <= 6 && def.g().abs_diff(def.b()) <= 6);
        }
        for &(_, argb) in crate::settings::ACCENT_SWATCHES {
            set_accent_color(argb);
            for dark in [true, false] {
                apply_theme(&ctx, dark);
                let fill = pill_fill();
                let fg = pill_text();
                let l1 = color_luminance(fill);
                let l2 = color_luminance(fg);
                let ratio = (l1.max(l2) + 0.05) / (l1.min(l2) + 0.05);
                assert!(
                    ratio >= 4.2,
                    "accent 0x{argb:08X} dark={dark} contrast too low: {ratio:.2}"
                );
            }
        }
        set_accent_color(0);
    }

    #[test]
    fn card_presets_preserve_contrast_and_distinct_levels() {
        let _guard = TEST_THEME_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        let ctx = egui::Context::default();
        setup_style(&ctx);
        for &(_, argb) in crate::settings::CARD_SWATCHES {
            set_card_color(argb);
            for dark in [true, false] {
                apply_theme(&ctx, dark);
                let c = card();
                let hi = card_hi();
                let max = card_max();
                assert_ne!(
                    c, hi,
                    "card and card_hi must differ for 0x{argb:08X} dark={dark}"
                );
                assert_ne!(
                    hi, max,
                    "card_hi and card_max must differ for 0x{argb:08X} dark={dark}"
                );
                let l_bg = color_luminance(c);
                let l_fg = color_luminance(text());
                let ratio = (l_bg.max(l_fg) + 0.05) / (l_bg.min(l_fg) + 0.05);
                assert!(
                    ratio >= 7.0,
                    "card 0x{argb:08X} dark={dark} text contrast too low: {ratio:.2}"
                );
            }
        }
        set_card_color(0);
    }
}
