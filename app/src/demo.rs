//! The built-in showcase clip: pure monochrome GRAVIT × Apple Studio Reference Reel.

use crate::subtitles::Cue;
use crate::ui_kit::{mix, semibold};
use eframe::egui::{pos2, vec2, Align2, Color32, FontId, Mesh, Painter, Rect, Shape, Stroke};

pub const DURATION: f64 = 60.0;
pub const WIDTH: f32 = 1280.0;
pub const HEIGHT: f32 = 720.0;
pub const FPS: f64 = 30.0;
pub const TITLE: &str = "GX Player · Reference Reel";
pub const SOURCE: &str = "playx://demo";

const HINTS: [&str; 6] = [
    "Drag left or right for 10 s/cm precision seek",
    "Drag up or down: brightness on the left, volume on the right",
    "Double-click a side third to jump 10 seconds",
    "Hold the mouse button for 2.0x speed · slide to step",
    "Press A twice for an A-B repeat loop",
    "Drop a video, subtitle or folder anywhere onto the window",
];

pub fn paint(p: &Painter, r: Rect, t: f64) {
    let phase = ((t * 0.16).sin() * 0.5 + 0.5) as f32;
    let tl = mix(Color32::from_rgb(8, 8, 9), Color32::from_rgb(18, 18, 20), phase);
    let br = mix(Color32::from_rgb(16, 16, 18), Color32::from_rgb(6, 6, 7), phase);
    let mid = mix(tl, br, 0.5);
    let mut mesh = Mesh::default();
    mesh.colored_vertex(r.left_top(), tl);
    mesh.colored_vertex(r.right_top(), mid);
    mesh.colored_vertex(r.right_bottom(), br);
    mesh.colored_vertex(r.left_bottom(), mid);
    mesh.add_triangle(0, 1, 2);
    mesh.add_triangle(0, 2, 3);
    p.add(Shape::mesh(mesh));

    let s = r.height() / HEIGHT;
    // Cinema safe-area corner reticles
    let inset = r.shrink2(vec2(56.0 * s, 44.0 * s));
    let arm = 22.0 * s;
    let tick_stroke = Stroke::new(1.4 * s, Color32::from_white_alpha(40));
    for (cx, sx) in [(inset.left(), 1.0), (inset.right(), -1.0)] {
        for (cy, sy) in [(inset.top(), 1.0), (inset.bottom(), -1.0)] {
            p.line_segment([pos2(cx, cy), pos2(cx + arm * sx, cy)], tick_stroke);
            p.line_segment([pos2(cx, cy), pos2(cx, cy + arm * sy)], tick_stroke);
        }
    }

    let cy_line = r.top() + r.height() * 0.54;
    p.line_segment(
        [pos2(inset.left() + 30.0 * s, cy_line), pos2(inset.right() - 30.0 * s, cy_line)],
        Stroke::new(1.0 * s, Color32::from_white_alpha(20)),
    );

    let ink = Color32::from_rgb(245, 245, 247);
    let slate = Color32::from_rgb(161, 161, 166);
    let muted = Color32::from_rgb(122, 122, 128);

    p.text(
        pos2(r.center().x, r.top() + r.height() * 0.23),
        Align2::CENTER_CENTER,
        "GRAVIT × GX PLAYER",
        FontId::monospace(12.5 * s),
        slate,
    );
    p.text(
        pos2(r.center().x, r.top() + r.height() * 0.295),
        Align2::CENTER_CENTER,
        "Reference Studio Reel",
        FontId::new(38.0 * s, semibold()),
        ink,
    );
    let frame = (t * FPS) as u64;
    p.text(
        pos2(r.center().x, r.top() + r.height() * 0.37),
        Align2::CENTER_CENTER,
        format!("{:02}:{:06.3}   ·   FRAME {:03}   ·   1280×720   ·   30 FPS", (t / 60.0) as u64, t % 60.0, frame % 1000),
        FontId::monospace(14.5 * s),
        muted,
    );

    // Monochrome balanced reference studio waveform bars
    let n = 44;
    let (bw, gap) = (5.5 * s, 8.5 * s);
    let total = n as f32 * bw + (n - 1) as f32 * gap;
    for i in 0..n {
        let norm_dist = ((i as f32 + 0.5) / n as f32 - 0.5).abs() * 2.0;
        let envelope = (1.0 - norm_dist * norm_dist).max(0.15);
        let wave = (0.25 + 0.75 * ((t * 2.8 + i as f64 * 0.34).sin().abs())) as f32;
        let h = wave * envelope * 94.0 * s;
        let x = r.center().x - total / 2.0 + i as f32 * (bw + gap);
        let lum = (110.0 + 135.0 * (1.0 - norm_dist) * (0.4 + 0.6 * wave)).round().clamp(90.0, 248.0) as u8;
        let col = Color32::from_rgba_unmultiplied(lum, lum, lum, (120.0 + 125.0 * envelope) as u8);
        let bar = Rect::from_center_size(pos2(x + bw * 0.5, cy_line), vec2(bw, h.max(6.0 * s)));
        p.rect_filled(bar, 2.5 * s, col);
    }

    let hint = HINTS[((t / 10.0) as usize) % HINTS.len()];
    p.text(
        pos2(r.center().x, r.top() + r.height() * 0.69),
        Align2::CENTER_CENTER,
        hint,
        FontId::proportional(16.5 * s),
        slate,
    );

    let x = r.left() + r.width() * (t / DURATION).clamp(0.0, 1.0) as f32;
    p.line_segment([pos2(r.left(), r.bottom() - 2.0 * s), pos2(x, r.bottom() - 2.0 * s)], (2.0 * s, ink.gamma_multiply(0.8)));
}

pub fn cues() -> Vec<Cue> {
    let lines = [
        "Welcome to GX Player — GRAVIT × Apple × MX Player",
        "Drag sideways anywhere to scrub: 10 seconds per centimetre",
        "Drag up on the right for volume, up to 200% boost",
        "Double-click the left or right third to jump 10 seconds",
        "Hold the mouse button for 2.0x speed, release to restore",
        "Open the Inspector for 5-band EQ, bass boost and reverb",
        "Subtitles: SRT, VTT, ASS — live transcript, size, color and sync",
        "Press S for a snapshot, A twice for A-B repeat",
        "Lock controls with L, toggle sidebar with B",
        "Open your local library, drives, or drop any file onto the canvas",
        "Customize every MX gesture bit in System Settings",
        "Precision cinema playback.",
    ];
    lines
        .iter()
        .enumerate()
        .map(|(i, l)| Cue { start: i as f64 * 5.0 + 0.3, end: i as f64 * 5.0 + 4.7, text: l.to_string() })
        .collect()
}
