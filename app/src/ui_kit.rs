//! GRAVIT × Apple × MX Player pure monochrome dual-theme design system (White & Dark).

use eframe::egui::{
    self, pos2, vec2, Align2, Color32, FontFamily, FontId, Margin, Painter, Pos2, Rect, Response, RichText, Sense,
    Shape, Stroke, StrokeKind, TextStyle, Ui,
};
use std::f32::consts::PI;
use std::sync::atomic::{AtomicBool, Ordering};

static DARK_THEME: AtomicBool = AtomicBool::new(true);

pub const PITCH: Color32 = Color32::from_rgb(0, 0, 0);
pub const CINEMA_GLASS: Color32 = Color32::from_rgba_premultiplied(18, 18, 20, 214);
pub const CINEMA_CHIP: Color32 = Color32::from_rgb(36, 36, 38);
pub const CINEMA_BORDER_SUBTLE: Color32 = Color32::from_rgba_premultiplied(255, 255, 255, 22);
pub const CINEMA_INK: Color32 = Color32::from_rgb(245, 245, 247);
pub const CINEMA_INK2: Color32 = Color32::from_rgb(161, 161, 166);

pub fn is_dark() -> bool {
    DARK_THEME.load(Ordering::Relaxed)
}

pub fn bg() -> Color32 {
    if is_dark() { Color32::from_rgb(0, 0, 0) } else { Color32::from_rgb(255, 255, 255) }
}

pub fn sidebar() -> Color32 {
    if is_dark() { Color32::from_rgb(22, 22, 23) } else { Color32::from_rgb(245, 245, 247) }
}

pub fn card() -> Color32 {
    if is_dark() { Color32::from_rgb(22, 22, 23) } else { Color32::from_rgb(245, 245, 247) }
}

pub fn card_hi() -> Color32 {
    if is_dark() { Color32::from_rgb(29, 29, 31) } else { Color32::from_rgb(237, 237, 240) }
}

pub fn card_max() -> Color32 {
    if is_dark() { Color32::from_rgb(38, 38, 41) } else { Color32::from_rgb(255, 255, 255) }
}

pub fn border_subtle() -> Color32 {
    if is_dark() { Color32::from_rgba_premultiplied(255, 255, 255, 23) } else { Color32::from_rgb(232, 232, 237) }
}

pub fn border() -> Color32 {
    if is_dark() { Color32::from_rgba_premultiplied(255, 255, 255, 42) } else { Color32::from_rgb(210, 210, 215) }
}

pub fn text() -> Color32 {
    if is_dark() { Color32::from_rgb(245, 245, 247) } else { Color32::from_rgb(29, 29, 31) }
}

pub fn text2() -> Color32 {
    if is_dark() { Color32::from_rgb(161, 161, 166) } else { Color32::from_rgb(110, 110, 115) }
}

pub fn text3() -> Color32 {
    if is_dark() { Color32::from_rgb(142, 142, 147) } else { Color32::from_rgb(115, 115, 120) }
}

pub fn pill_fill() -> Color32 {
    if is_dark() { Color32::from_rgb(245, 245, 247) } else { Color32::from_rgb(29, 29, 31) }
}

pub fn pill_text() -> Color32 {
    if is_dark() { Color32::from_rgb(0, 0, 0) } else { Color32::from_rgb(255, 255, 255) }
}

pub fn track_neutral() -> Color32 {
    if is_dark() { Color32::from_rgb(44, 44, 46) } else { Color32::from_rgb(224, 224, 229) }
}

pub fn glass() -> Color32 {
    if is_dark() {
        Color32::from_rgba_premultiplied(22, 22, 23, 220)
    } else {
        Color32::from_rgba_premultiplied(255, 255, 255, 235)
    }
}

pub fn sheet() -> Color32 {
    if is_dark() {
        Color32::from_rgba_premultiplied(22, 22, 23, 246)
    } else {
        Color32::from_rgba_premultiplied(255, 255, 255, 248)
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
    ctx.data(|d| d.get_temp::<bool>(egui::Id::new("gravit-reduce-motion"))).unwrap_or(false)
}

pub fn install_fonts(ctx: &egui::Context) {
    let mut fonts = egui::FontDefinitions::default();
    let read = |paths: &[&str]| paths.iter().find_map(|p| std::fs::read(p).ok());
    let regular = read(&[
        r"C:\Windows\Fonts\segoeui.ttf",
        "/System/Library/Fonts/SFNS.ttf",
        "/usr/share/fonts/truetype/inter/Inter-Regular.ttf",
    ]);
    let semi = read(&[
        r"C:\Windows\Fonts\seguisb.ttf",
        r"C:\Windows\Fonts\segoeuib.ttf",
        "/System/Library/Fonts/SFNS.ttf",
        "/usr/share/fonts/truetype/inter/Inter-SemiBold.ttf",
    ]);
    let mut prop = fonts.families.get(&FontFamily::Proportional).cloned().unwrap_or_default();
    if let Some(bytes) = regular {
        fonts.font_data.insert("ui".into(), std::sync::Arc::new(egui::FontData::from_owned(bytes)));
        prop.insert(0, "ui".into());
        fonts.families.insert(FontFamily::Proportional, prop.clone());
    }
    let mut semi_family = prop;
    if let Some(bytes) = semi {
        fonts.font_data.insert("ui-semibold".into(), std::sync::Arc::new(egui::FontData::from_owned(bytes)));
        semi_family.insert(0, "ui-semibold".into());
    }
    fonts.families.insert(semibold(), semi_family);
    ctx.set_fonts(fonts);
}

pub fn soft_shadow() -> egui::Shadow {
    if is_dark() {
        egui::Shadow { offset: [0, 12], blur: 36, spread: 0, color: Color32::from_black_alpha(150) }
    } else {
        egui::Shadow { offset: [0, 10], blur: 28, spread: 0, color: Color32::from_black_alpha(28) }
    }
}

pub fn setup_style(ctx: &egui::Context) {
    install_fonts(ctx);
    apply_theme(ctx, true);
}

pub fn apply_theme(ctx: &egui::Context, dark: bool) {
    let prev = ctx.data(|d| d.get_temp::<bool>(egui::Id::new("gravit-applied-dark")));
    DARK_THEME.store(dark, Ordering::Relaxed);
    if prev == Some(dark) {
        return;
    }
    ctx.data_mut(|d| d.insert_temp(egui::Id::new("gravit-applied-dark"), dark));

    let mut style = (*ctx.style()).clone();
    style.visuals = if dark { egui::Visuals::dark() } else { egui::Visuals::light() };
    let v = &mut style.visuals;
    v.panel_fill = bg();
    v.window_fill = card();
    v.extreme_bg_color = sidebar();
    v.override_text_color = Some(text());
    v.selection.bg_fill = pill_fill();
    v.selection.stroke = Stroke::new(1.0_f32, text());
    v.slider_trailing_fill = true;

    v.widgets.noninteractive.bg_fill = card();
    v.widgets.noninteractive.weak_bg_fill = card();
    v.widgets.noninteractive.fg_stroke = Stroke::new(1.0_f32, text2());
    v.widgets.noninteractive.bg_stroke = Stroke::new(1.0_f32, border_subtle());

    v.widgets.inactive.bg_fill = track_neutral();
    v.widgets.inactive.weak_bg_fill = track_neutral();
    v.widgets.inactive.fg_stroke = Stroke::new(1.0_f32, text());
    v.widgets.inactive.bg_stroke = Stroke::new(1.0_f32, border_subtle());

    v.widgets.hovered.bg_fill = card_hi();
    v.widgets.hovered.weak_bg_fill = card_hi();
    v.widgets.hovered.fg_stroke = Stroke::new(1.2_f32, text());
    v.widgets.hovered.bg_stroke = Stroke::new(1.0_f32, border());

    v.widgets.active.bg_fill = pill_fill();
    v.widgets.active.weak_bg_fill = pill_fill();
    v.widgets.active.fg_stroke = Stroke::new(1.5_f32, pill_text());

    for w in [
        &mut v.widgets.noninteractive,
        &mut v.widgets.inactive,
        &mut v.widgets.hovered,
        &mut v.widgets.active,
        &mut v.widgets.open,
    ] {
        w.corner_radius = 12.into();
    }
    v.window_corner_radius = 20.into();
    v.window_shadow = soft_shadow();
    v.popup_shadow = soft_shadow();
    v.handle_shape = egui::style::HandleShape::Circle;
    style.animation_time = 0.2;
    style.spacing.item_spacing = vec2(8.0, 8.0);
    style.spacing.button_padding = vec2(12.0, 6.0);
    style.spacing.slider_width = 210.0;
    style.spacing.interact_size.y = 28.0;
    style.text_styles = [
        (TextStyle::Heading, FontId::new(22.0, FontFamily::Proportional)),
        (TextStyle::Body, FontId::new(14.0, FontFamily::Proportional)),
        (TextStyle::Button, FontId::new(13.5, FontFamily::Proportional)),
        (TextStyle::Small, FontId::new(12.0, FontFamily::Proportional)),
        (TextStyle::Monospace, FontId::new(12.5, FontFamily::Monospace)),
    ]
    .into();
    ctx.set_style(style);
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

pub fn spring_f32(ctx: &egui::Context, id: egui::Id, target: f32, response_secs: f32, damping_ratio: f32, reduce: bool) -> f32 {
    if reduce || reduce_motion(ctx) {
        ctx.data_mut(|d| d.insert_temp(id, (target, 0.0_f32)));
        return target;
    }
    let dt = ctx.input(|i| i.stable_dt).clamp(0.001, 0.04);
    let (mut pos, mut vel) = ctx.data(|d| d.get_temp::<(f32, f32)>(id)).unwrap_or((target, 0.0));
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

pub fn spring_bool(ctx: &egui::Context, id: egui::Id, on: bool, response_secs: f32, damping_ratio: f32, reduce: bool) -> f32 {
    spring_f32(ctx, id, if on { 1.0 } else { 0.0 }, response_secs, damping_ratio, reduce)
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
    ui.ctx().data_mut(|d| d.insert_temp(id.with("clicked-at"), now));
}

pub fn mix(a: Color32, b: Color32, t: f32) -> Color32 {
    let t = t.clamp(0.0, 1.0);
    let l = |x: u8, y: u8| (x as f32 + (y as f32 - x as f32) * t).round() as u8;
    Color32::from_rgba_unmultiplied(l(a.r(), b.r()), l(a.g(), b.g()), l(a.b(), b.b()), l(a.a(), b.a()))
}

pub fn cinema_glass_frame() -> egui::Frame {
    egui::Frame::new()
        .fill(CINEMA_GLASS)
        .stroke(Stroke::new(0.8_f32, CINEMA_BORDER_SUBTLE))
        .corner_radius(22.0)
        .inner_margin(Margin::symmetric(14, 8))
        .shadow(egui::Shadow { offset: [0, 12], blur: 36, spread: 0, color: Color32::from_black_alpha(150) })
}

pub fn sheet_frame() -> egui::Frame {
    egui::Frame::new()
        .fill(sheet())
        .stroke(Stroke::new(0.8_f32, border_subtle()))
        .corner_radius(16.0)
        .inner_margin(Margin::same(16))
        .shadow(soft_shadow())
}

pub fn bento_frame() -> egui::Frame {
    egui::Frame::new()
        .fill(card())
        .stroke(Stroke::new(0.8_f32, border_subtle()))
        .corner_radius(16.0)
        .inner_margin(Margin::same(16))
}

#[allow(dead_code)]
pub fn two_tone_heading(ui: &mut Ui, primary: &str, secondary: &str, size: f32) {
    ui.horizontal_wrapped(|ui| {
        ui.spacing_mut().item_spacing.x = 7.0;
        ui.label(RichText::new(primary).size(size).family(semibold()).color(text()));
        if !secondary.is_empty() {
            ui.label(RichText::new(secondary).size(size).family(semibold()).color(text2()));
        }
    });
}

pub fn paint_vertical_scrim(p: &Painter, rect: Rect, top_to_bottom: bool, max_alpha: u8) {
    let steps = 10;
    let h = rect.height() / steps as f32;
    for i in 0..steps {
        let t = (i as f32 + 0.5) / steps as f32;
        let k = if top_to_bottom { (1.0 - t).powf(1.6) } else { t.powf(1.6) };
        let a = (max_alpha as f32 * k).round() as u8;
        if a > 0 {
            let band = Rect::from_min_size(pos2(rect.left(), rect.top() + i as f32 * h), vec2(rect.width(), h + 1.0));
            p.rect_filled(band, 0.0, Color32::from_black_alpha(a));
        }
    }
}

pub fn paint_specular_rim(p: &Painter, rect: Rect, radius: f32) {
    let inset = radius.min(rect.width() * 0.45);
    p.line_segment(
        [pos2(rect.left() + inset, rect.top() + 0.8), pos2(rect.right() - inset, rect.top() + 0.8)],
        Stroke::new(1.0_f32, Color32::from_white_alpha(38)),
    );
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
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
}

fn tri(p: &Painter, pts: [Pos2; 3], c: Color32) {
    p.add(Shape::convex_polygon(pts.to_vec(), c, Stroke::NONE));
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
            arc(p, c, s * 0.62, a0, a0 + 1.7 * PI, st);
            let tip = pos2(c.x + s * 0.62 * a0.cos(), c.y + s * 0.62 * a0.sin());
            let (dx, dy) = (a0.cos(), a0.sin());
            let (nx, ny) = (-dy, dx);
            let w = s * 0.3;
            tri(p, [tip + vec2(dx, dy) * w, tip - vec2(dx, dy) * w, tip - vec2(nx, ny) * w * 1.2], color);
        }
        Icon::Volume | Icon::Mute => {
            let pts = vec![at(-0.85, -0.3), at(-0.42, -0.3), at(0.02, -0.72), at(0.02, 0.72), at(-0.42, 0.3), at(-0.85, 0.3)];
            p.add(Shape::convex_polygon(pts, color, Stroke::NONE));
            if icon == Icon::Mute || phase <= 0.001 {
                p.line_segment([at(0.3, -0.32), at(0.9, 0.32)], st);
                p.line_segment([at(0.9, -0.32), at(0.3, 0.32)], st);
            } else {
                let waves = if phase > 1.0 { 3 } else if phase > 0.5 { 2 } else { 1 };
                for w in 0..waves {
                    let r = s * (0.38 + 0.32 * w as f32);
                    arc(p, at(0.02, 0.0), r, -0.28 * PI, 0.28 * PI, st);
                }
            }
        }
        Icon::Speed => {
            arc(p, at(0.0, 0.25), s * 0.8, PI, 2.0 * PI, st);
            let f = ((phase - 0.25) / 3.75).clamp(0.0, 1.0);
            let a = PI + f * PI;
            p.line_segment([at(0.0, 0.25), at(0.0, 0.25) + vec2(a.cos(), a.sin()) * s * 0.62], st);
            p.circle_filled(at(0.0, 0.25), s * 0.14, color);
        }
        _ => paint_icon(p, icon, rect, color),
    }
}

pub fn paint_icon(p: &Painter, icon: Icon, rect: Rect, color: Color32) {
    let c = rect.center();
    let s = rect.width().min(rect.height()) * 0.5;
    let at = |x: f32, y: f32| pos2(c.x + x * s, c.y + y * s);
    let st = Stroke::new((s * 0.16).max(1.4), color);
    let fill_rect = |a: Pos2, b: Pos2, r: f32| p.rect_filled(Rect::from_two_pos(a, b), r, color);
    match icon {
        Icon::Play => tri(p, [at(-0.5, -0.78), at(0.82, 0.0), at(-0.5, 0.78)], color),
        Icon::Pause => {
            fill_rect(at(-0.62, -0.72), at(-0.16, 0.72), s * 0.12);
            fill_rect(at(0.16, -0.72), at(0.62, 0.72), s * 0.12);
        }
        Icon::Rewind => {
            tri(p, [at(0.0, -0.62), at(0.0, 0.62), at(-0.9, 0.0)], color);
            tri(p, [at(0.9, -0.62), at(0.9, 0.62), at(0.0, 0.0)], color);
        }
        Icon::Forward => {
            tri(p, [at(-0.9, -0.62), at(0.0, 0.0), at(-0.9, 0.62)], color);
            tri(p, [at(0.0, -0.62), at(0.9, 0.0), at(0.0, 0.62)], color);
        }
        Icon::Prev => {
            fill_rect(at(-0.78, -0.65), at(-0.56, 0.65), 1.0);
            tri(p, [at(0.72, -0.65), at(0.72, 0.65), at(-0.5, 0.0)], color);
        }
        Icon::Next => {
            fill_rect(at(0.56, -0.65), at(0.78, 0.65), 1.0);
            tri(p, [at(-0.72, -0.65), at(0.5, 0.0), at(-0.72, 0.65)], color);
        }
        Icon::Lock | Icon::Unlock => {
            fill_rect(at(-0.62, -0.08), at(0.62, 0.82), s * 0.16);
            let lift = if icon == Icon::Unlock { -0.22 } else { 0.0 };
            let top = -0.38 + lift;
            arc(p, at(0.0, top), s * 0.4, PI, 2.0 * PI, st);
            p.line_segment([at(0.4, top), at(0.4, if icon == Icon::Unlock { top } else { -0.08 })], st);
            p.line_segment([at(-0.4, top), at(-0.4, -0.08)], st);
        }
        Icon::Camera => {
            p.rect_stroke(Rect::from_two_pos(at(-0.84, -0.44), at(0.84, 0.7)), s * 0.18, st, StrokeKind::Middle);
            fill_rect(at(-0.3, -0.68), at(0.3, -0.44), s * 0.08);
            p.circle_stroke(at(0.0, 0.13), s * 0.28, st);
        }
        Icon::Sidebar => {
            p.rect_stroke(Rect::from_two_pos(at(-0.88, -0.72), at(0.88, 0.72)), s * 0.18, st, StrokeKind::Middle);
            p.line_segment([at(-0.28, -0.72), at(-0.28, 0.72)], st);
        }
        Icon::Eq => {
            for (x, h) in [(-0.6, 1.0), (0.0, 1.5), (0.6, 0.7)] {
                fill_rect(at(x - 0.17, 0.75 - h), at(x + 0.17, 0.75), s * 0.08);
            }
        }
        Icon::Subs => {
            p.rect_stroke(Rect::from_two_pos(at(-0.88, -0.58), at(0.88, 0.58)), s * 0.2, st, StrokeKind::Middle);
            p.text(c, Align2::CENTER_CENTER, "CC", FontId::proportional(s * 0.82), color);
        }
        Icon::Info => {
            p.circle_stroke(c, s * 0.82, st);
            p.circle_filled(at(0.0, -0.38), s * 0.11, color);
            p.line_segment([at(0.0, -0.12), at(0.0, 0.48)], st);
        }
        Icon::Mini => {
            p.rect_stroke(Rect::from_two_pos(at(-0.9, -0.66), at(0.9, 0.66)), s * 0.14, st, StrokeKind::Middle);
            fill_rect(at(0.02, 0.02), at(0.66, 0.46), s * 0.06);
        }
        Icon::Tune => {
            for (y, k) in [(-0.55, 0.35), (0.0, -0.35), (0.55, 0.15)] {
                p.line_segment([at(-0.85, y), at(0.85, y)], st);
                p.circle_filled(at(k, y), s * 0.2, color);
            }
        }
        Icon::Fullscreen => {
            for (sx, sy) in [(-1.0, -1.0), (1.0, -1.0), (-1.0, 1.0), (1.0, 1.0)] {
                p.line_segment([at(sx * 0.8, sy * 0.8), at(sx * 0.8, sy * 0.3)], st);
                p.line_segment([at(sx * 0.8, sy * 0.8), at(sx * 0.3, sy * 0.8)], st);
            }
        }
        Icon::Folder => {
            let pts = vec![at(-0.88, -0.6), at(-0.3, -0.6), at(-0.12, -0.42), at(0.88, -0.42), at(0.88, 0.66), at(-0.88, 0.66)];
            p.add(Shape::convex_polygon(pts, color, Stroke::NONE));
        }
        Icon::Link => {
            p.rect_stroke(Rect::from_two_pos(at(-0.95, -0.36), at(0.12, 0.36)), s * 0.36, st, StrokeKind::Middle);
            p.rect_stroke(Rect::from_two_pos(at(-0.12, -0.36), at(0.95, 0.36)), s * 0.36, st, StrokeKind::Middle);
        }
        Icon::Refresh => {
            arc(p, c, s * 0.62, -0.35 * PI, 1.35 * PI, st);
            let a = -0.35 * PI;
            let tip = pos2(c.x + s * 0.62 * a.cos(), c.y + s * 0.62 * a.sin());
            tri(p, [tip + vec2(-s * 0.42, -s * 0.12), tip + vec2(s * 0.12, -s * 0.12), tip + vec2(-s * 0.1, s * 0.4)], color);
        }
        Icon::Plus => {
            p.line_segment([at(-0.7, 0.0), at(0.7, 0.0)], st);
            p.line_segment([at(0.0, -0.7), at(0.0, 0.7)], st);
        }
        Icon::Close => {
            p.line_segment([at(-0.55, -0.55), at(0.55, 0.55)], st);
            p.line_segment([at(0.55, -0.55), at(-0.55, 0.55)], st);
        }
        Icon::Volume | Icon::Mute => {
            let pts = vec![at(-0.85, -0.3), at(-0.42, -0.3), at(0.02, -0.72), at(0.02, 0.72), at(-0.42, 0.3), at(-0.85, 0.3)];
            p.add(Shape::convex_polygon(pts, color, Stroke::NONE));
            if icon == Icon::Mute {
                p.line_segment([at(0.3, -0.32), at(0.9, 0.32)], st);
                p.line_segment([at(0.9, -0.32), at(0.3, 0.32)], st);
            } else {
                arc(p, at(0.02, 0.0), s * 0.42, -0.28 * PI, 0.28 * PI, st);
                arc(p, at(0.02, 0.0), s * 0.78, -0.28 * PI, 0.28 * PI, st);
            }
        }
        Icon::Sun => {
            p.circle_stroke(c, s * 0.36, st);
            for i in 0..8 {
                let a = i as f32 * PI / 4.0;
                p.line_segment([at(0.58 * a.cos(), 0.58 * a.sin()), at(0.86 * a.cos(), 0.86 * a.sin())], st);
            }
        }
        Icon::Moon => {
            // Upright crisp crescent opening toward top-right, with matched cusp endpoints
            arc(p, c, s * 0.74, 0.287, 4.426, st);
            arc(p, at(0.50, -0.50), s * 0.74, 1.283, 3.429, st);
        }
        Icon::Speed => {
            arc(p, at(0.0, 0.25), s * 0.8, PI, 2.0 * PI, st);
            p.line_segment([at(0.0, 0.25), at(0.45, -0.3)], st);
            p.circle_filled(at(0.0, 0.25), s * 0.14, color);
        }
        Icon::Chevron => {
            p.add(Shape::line(vec![at(-0.25, -0.6), at(0.3, 0.0), at(-0.25, 0.6)], st));
        }
        Icon::Zoom => {
            p.circle_stroke(at(-0.15, -0.15), s * 0.55, st);
            p.line_segment([at(0.25, 0.25), at(0.8, 0.8)], st);
        }
        Icon::Star | Icon::StarOutline => {
            let mut pts = Vec::with_capacity(10);
            for i in 0..10 {
                let r = if i % 2 == 0 { 0.88 } else { 0.38 };
                let a = -PI * 0.5 + (i as f32) * PI / 5.0;
                pts.push(at(r * a.cos(), r * a.sin()));
            }
            if icon == Icon::Star {
                for i in 0..10 {
                    let next = (i + 1) % 10;
                    tri(p, [c, pts[i], pts[next]], color);
                }
            } else {
                pts.push(pts[0]);
                p.add(Shape::line(pts, Stroke::new((s * 0.14).max(1.2), color)));
            }
        }
        Icon::Home => {
            let roof = vec![at(-0.85, 0.0), at(0.0, -0.78), at(0.85, 0.0)];
            p.add(Shape::line(roof, st));
            p.rect_stroke(Rect::from_two_pos(at(-0.56, -0.12), at(0.56, 0.76)), s * 0.08, st, StrokeKind::Middle);
        }
        Icon::Clock => {
            p.circle_stroke(c, s * 0.78, st);
            p.line_segment([c, at(0.0, -0.45)], st);
            p.line_segment([c, at(0.38, 0.15)], st);
        }
    }
}

pub fn icon_button(ui: &mut Ui, icon: Icon, size: f32, active: bool, tip: &str) -> Response {
    icon_button_live(ui, icon, size, active, tip, -1.0)
}

pub fn icon_button_live(ui: &mut Ui, icon: Icon, size: f32, active: bool, tip: &str, phase: f32) -> Response {
    let (rect, resp) = ui.allocate_exact_size(vec2(size, size), Sense::click());
    if resp.clicked() {
        mark_clicked(ui, resp.id);
    }
    let hover = spring_bool(ui.ctx(), resp.id.with("hover"), resp.hovered(), 0.14, 1.0, false);
    let on = spring_bool(ui.ctx(), resp.id.with("active"), active, 0.2, 1.0, false);
    let press = if resp.is_pointer_button_down_on() { 1.0 } else { 0.0 };
    let pulse = click_pulse(ui, resp.id, 0.32);
    let p = ui.painter();
    let idle_bg = mix(card().gamma_multiply(0.0), card_hi(), hover);
    let bg_col = mix(idle_bg, pill_fill(), on);
    p.circle_filled(rect.center(), size * 0.5 * (0.94 + 0.06 * hover.max(on)) * (1.0 - 0.06 * press), bg_col);
    let bounce = (pulse * PI).sin() * 0.1;
    let scale = (1.0 - 0.11 * press + bounce) * (1.0 + 0.04 * hover);
    let nudge = match icon {
        Icon::Rewind | Icon::Prev => -size * 0.11 * (pulse * PI).sin(),
        Icon::Forward | Icon::Next => size * 0.11 * (pulse * PI).sin(),
        _ => 0.0,
    };
    let r = Rect::from_center_size(rect.center() + vec2(nudge, 0.0), vec2(size * 0.46 * scale, size * 0.46 * scale));
    let color = mix(text(), pill_text(), on);
    if phase >= 0.0 || icon == Icon::Refresh {
        let spin = if icon == Icon::Refresh { phase.max(0.0) + pulse * 2.0 * PI } else { phase };
        paint_icon_live(p, icon, r, color, spin);
    } else {
        paint_icon(p, icon, r, color);
    }
    resp.on_hover_text(tip)
}

pub fn cinema_icon_button(ui: &mut Ui, icon: Icon, size: f32, active: bool, tip: &str) -> Response {
    let (rect, resp) = ui.allocate_exact_size(vec2(size, size), Sense::click());
    if resp.clicked() {
        mark_clicked(ui, resp.id);
    }
    let hover = spring_bool(ui.ctx(), resp.id.with("chov"), resp.hovered(), 0.14, 1.0, false);
    let on = spring_bool(ui.ctx(), resp.id.with("cact"), active, 0.2, 1.0, false);
    let press = if resp.is_pointer_button_down_on() { 1.0 } else { 0.0 };
    let pulse = click_pulse(ui, resp.id, 0.32);
    let p = ui.painter();
    let idle_bg = Color32::from_white_alpha((28.0 * hover) as u8);
    let bg_col = mix(idle_bg, CINEMA_INK, on);
    p.circle_filled(rect.center(), size * 0.5 * (0.94 + 0.06 * hover.max(on)) * (1.0 - 0.06 * press), bg_col);
    let scale = (1.0 - 0.11 * press + (pulse * PI).sin() * 0.08) * (1.0 + 0.04 * hover);
    let r = Rect::from_center_size(rect.center(), vec2(size * 0.46 * scale, size * 0.46 * scale));
    let color = mix(CINEMA_INK, Color32::BLACK, on);
    paint_icon(p, icon, r, color);
    resp.on_hover_text(tip)
}

pub fn cinema_play_button(ui: &mut Ui, playing: bool, size: f32, tip: &str) -> Response {
    let (rect, resp) = ui.allocate_exact_size(vec2(size, size), Sense::click());
    if resp.clicked() {
        mark_clicked(ui, resp.id);
    }
    let morph = spring_bool(ui.ctx(), resp.id.with("morph"), playing, 0.22, 1.0, false);
    let press = if resp.is_pointer_button_down_on() { 1.0 } else { 0.0 };
    let hover = spring_bool(ui.ctx(), resp.id.with("hover"), resp.hovered(), 0.15, 1.0, false);
    let scale = 1.0 - 0.08 * press + 0.04 * hover;
    let p = ui.painter();
    p.circle_filled(rect.center(), size * 0.5 * scale, CINEMA_INK);
    let r = Rect::from_center_size(rect.center(), vec2(size * 0.39 * scale, size * 0.39 * scale));
    paint_play_pause(p, r, Color32::BLACK, morph);
    resp.on_hover_text(tip)
}

pub fn cinema_chip(ui: &mut Ui, text_str: &str, active: bool) -> Response {
    let font = FontId::new(12.0, if active { semibold() } else { FontFamily::Proportional });
    let galley = ui.painter().layout_no_wrap(text_str.to_string(), font, CINEMA_INK);
    let size = galley.size() + vec2(20.0, 10.0);
    let (rect, resp) = ui.allocate_exact_size(size, Sense::click());
    let on = spring_bool(ui.ctx(), resp.id.with("on"), active, 0.2, 1.0, false);
    let hover = spring_bool(ui.ctx(), resp.id.with("hover"), resp.hovered(), 0.14, 1.0, false);
    let press = if resp.is_pointer_button_down_on() { 0.96 } else { 1.0 };
    let r = Rect::from_center_size(rect.center(), rect.size() * press);
    let idle_fill = Color32::from_white_alpha(18);
    let hover_fill = Color32::from_white_alpha(34);
    let bg_col = mix(mix(idle_fill, hover_fill, hover), CINEMA_INK, on);
    ui.painter().rect_filled(r, r.height() / 2.0, bg_col);
    let col = mix(mix(CINEMA_INK2, CINEMA_INK, hover), Color32::BLACK, on);
    ui.painter().galley_with_override_text_color(r.center() - galley.size() * 0.5, galley, col);
    resp
}

pub fn chip(ui: &mut Ui, text_str: &str, active: bool) -> Response {
    let font = FontId::new(12.5, if active { semibold() } else { FontFamily::Proportional });
    let galley = ui.painter().layout_no_wrap(text_str.to_string(), font, text());
    let size = galley.size() + vec2(22.0, 12.0);
    let (rect, resp) = ui.allocate_exact_size(size, Sense::click());
    if resp.clicked() {
        mark_clicked(ui, resp.id);
    }
    let on = spring_bool(ui.ctx(), resp.id.with("on"), active, 0.2, 1.0, false);
    let hover = spring_bool(ui.ctx(), resp.id.with("hover"), resp.hovered(), 0.14, 1.0, false);
    let press = if resp.is_pointer_button_down_on() { 0.96 } else { 1.0 };
    let r = Rect::from_center_size(rect.center(), rect.size() * press);
    let base = if is_dark() { card_hi() } else { card() };
    let hover_bg = if is_dark() { card_max() } else { card_hi() };
    let idle = mix(base, hover_bg, hover);
    let bg_col = mix(idle, pill_fill(), on);
    ui.painter().rect_filled(r, r.height() / 2.0, bg_col);
    if !active && hover > 0.05 {
        ui.painter().rect_stroke(r, r.height() / 2.0, Stroke::new(0.8_f32, border_subtle().gamma_multiply(hover)), StrokeKind::Inside);
    }
    let color = mix(mix(text2(), text(), hover), pill_text(), on);
    ui.painter().galley_with_override_text_color(r.center() - galley.size() / 2.0, galley, color);
    resp
}

/// Fixed-width pill chip for uniform segmented rows and grids.
pub fn chip_fixed(ui: &mut Ui, text_str: &str, width: f32, active: bool) -> Response {
    let font = FontId::new(12.5, if active { semibold() } else { FontFamily::Proportional });
    let galley = ui.painter().layout_no_wrap(text_str.to_string(), font, text());
    let size = vec2(width.max(44.0), 30.0);
    let (rect, resp) = ui.allocate_exact_size(size, Sense::click());
    if resp.clicked() {
        mark_clicked(ui, resp.id);
    }
    let on = spring_bool(ui.ctx(), resp.id.with("on"), active, 0.2, 1.0, false);
    let hover = spring_bool(ui.ctx(), resp.id.with("hover"), resp.hovered(), 0.14, 1.0, false);
    let press = if resp.is_pointer_button_down_on() { 0.96 } else { 1.0 };
    let r = Rect::from_center_size(rect.center(), rect.size() * press);
    let base = if is_dark() { card_hi() } else { card() };
    let hover_bg = if is_dark() { card_max() } else { card_hi() };
    let idle = mix(base, hover_bg, hover);
    let bg_col = mix(idle, pill_fill(), on);
    ui.painter().rect_filled(r, r.height() / 2.0, bg_col);
    if !active && hover > 0.05 {
        ui.painter().rect_stroke(r, r.height() / 2.0, Stroke::new(0.8_f32, border_subtle().gamma_multiply(hover)), StrokeKind::Inside);
    }
    let color = mix(mix(text2(), text(), hover), pill_text(), on);
    ui.painter().galley_with_override_text_color(r.center() - galley.size() / 2.0, galley, color);
    resp
}

/// Sleek segmented pill tray with spring-gliding indicator.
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
    let r_outer = (height * 0.34).min(12.0);
    let r_inner = (r_outer - 3.0).max(4.0);
    p.rect_filled(rect, r_outer, card());
    p.rect_stroke(rect, r_outer, Stroke::new(0.8_f32, border_subtle()), StrokeKind::Inside);
    let idx = items.iter().position(|(t, _)| *t == active).unwrap_or(0);
    let smooth_idx = spring_f32(ui.ctx(), id, idx as f32, 0.22, 1.0, false);
    let cell_w = w / items.len().max(1) as f32;
    let pill = Rect::from_min_size(pos2(rect.left() + smooth_idx * cell_w, rect.top()), vec2(cell_w, rect.height())).shrink(3.0);
    p.rect_filled(pill, r_inner, card_max());
    p.rect_stroke(pill, r_inner, Stroke::new(0.8_f32, border_subtle()), StrokeKind::Inside);
    let mut picked = None;
    for (i, (val, label)) in items.iter().enumerate() {
        let cell = Rect::from_min_size(pos2(rect.left() + i as f32 * cell_w, rect.top()), vec2(cell_w, rect.height()));
        let resp = ui.interact(cell, id.with(("seg", i)), Sense::click());
        if resp.clicked() {
            picked = Some(*val);
        }
        let col = if i == idx { text() } else if resp.hovered() { text() } else { text2() };
        let font = if i == idx { FontId::new(12.5, semibold()) } else { FontId::proportional(12.5) };
        p.text(cell.center(), Align2::CENTER_CENTER, *label, font, col);
    }
    picked
}

pub fn pill_button(ui: &mut Ui, icon: Option<Icon>, text_str: &str, primary: bool) -> Response {
    let font = FontId::new(13.0, semibold());
    let galley = ui.painter().layout_no_wrap(text_str.to_string(), font, text());
    let icon_w = if icon.is_some() { 18.0 } else { 0.0 };
    let size = vec2(galley.size().x + icon_w + 26.0, 34.0);
    let (rect, resp) = ui.allocate_exact_size(size, Sense::click());
    let hover = spring_bool(ui.ctx(), resp.id.with("hover"), resp.hovered(), 0.14, 1.0, false);
    let press = if resp.is_pointer_button_down_on() { 0.97 } else { 1.0 };
    let r = Rect::from_center_size(rect.center(), rect.size() * press);
    let p = ui.painter();
    let bg_col = if primary {
        mix(pill_fill(), if is_dark() { Color32::WHITE } else { Color32::BLACK }, hover)
    } else {
        mix(card(), card_hi(), hover)
    };
    p.rect_filled(r, r.height() / 2.0, bg_col);
    if !primary {
        p.rect_stroke(r, r.height() / 2.0, Stroke::new(0.8_f32, mix(border_subtle(), border(), hover)), StrokeKind::Inside);
    }
    let fg = if primary { pill_text() } else { text() };
    let start_x = r.center().x - (galley.size().x + icon_w) / 2.0;
    if let Some(ic) = icon {
        let ir = Rect::from_center_size(pos2(start_x + 7.0, r.center().y), vec2(14.0, 14.0));
        paint_icon(p, ic, ir, fg);
    }
    p.galley_with_override_text_color(pos2(start_x + icon_w, r.center().y - galley.size().y / 2.0), galley, fg);
    resp
}

pub fn switch(ui: &mut Ui, on: &mut bool, label: &str) -> Response {
    let w = ui.available_width();
    let (rect, mut resp) = ui.allocate_exact_size(vec2(w, 32.0), Sense::click());
    if resp.clicked() {
        *on = !*on;
        resp.mark_changed();
    }
    let t = spring_bool(ui.ctx(), resp.id, *on, 0.22, 0.9, false);
    let p = ui.painter();
    let label_w = (w - 52.0).max(40.0);
    let galley = p.layout(label.to_string(), FontId::proportional(13.5), text(), label_w);
    p.galley(pos2(rect.left(), rect.center().y - galley.size().y / 2.0), galley, text());
    let sw = Rect::from_min_size(pos2(rect.right() - 40.0, rect.center().y - 11.0), vec2(38.0, 22.0));
    p.rect_filled(sw, 11.0, mix(track_neutral(), pill_fill(), t));
    let x = egui::lerp(sw.left() + 11.0..=sw.right() - 11.0, t);
    let knob = if is_dark() { mix(Color32::from_rgb(245, 245, 247), Color32::BLACK, t) } else { Color32::WHITE };
    p.circle_filled(pos2(x, sw.center().y), 8.5, knob);
    resp
}

pub fn section(ui: &mut Ui, text_str: &str) {
    ui.add_space(12.0);
    ui.label(RichText::new(text_str).size(11.0).monospace().color(text3()));
    ui.add_space(2.0);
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
