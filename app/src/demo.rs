//! The built-in showcase clip: Apple Studio Monochrome Reference Reel.

use crate::subtitles::Cue;
use crate::ui_kit::semibold;
use eframe::egui::{pos2, vec2, Align2, Color32, FontId, Painter, Rect, Stroke};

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
    paint_tinted(p, r, t, Color32::WHITE);
}

pub fn paint_tinted(p: &Painter, r: Rect, t: f64, tint: Color32) {
    let mc = |c: Color32| crate::app::multiply_color(c, tint);
    p.rect_filled(r, 0.0, mc(Color32::from_rgb(10, 10, 12)));

    let s = r.height() / HEIGHT;

    // Cinema safe-area corner reticles
    let inset = r.shrink2(vec2(56.0 * s, 44.0 * s));
    let arm = 22.0 * s;
    let tick_stroke = Stroke::new(1.4 * s, mc(Color32::from_white_alpha(52)));
    for (cx, sx) in [(inset.left(), 1.0), (inset.right(), -1.0)] {
        for (cy, sy) in [(inset.top(), 1.0), (inset.bottom(), -1.0)] {
            p.line_segment([pos2(cx, cy), pos2(cx + arm * sx, cy)], tick_stroke);
            p.line_segment([pos2(cx, cy), pos2(cx, cy + arm * sy)], tick_stroke);
        }
    }

    let cy_line = r.top() + r.height() * 0.54;
    p.line_segment(
        [
            pos2(inset.left() + 30.0 * s, cy_line),
            pos2(inset.right() - 30.0 * s, cy_line),
        ],
        Stroke::new(1.0 * s, mc(Color32::from_white_alpha(22))),
    );

    let ink = mc(Color32::from_rgb(245, 245, 247));
    let slate = mc(Color32::from_rgb(161, 161, 166));
    let muted = mc(Color32::from_rgb(110, 110, 115));

    p.text(
        pos2(r.center().x, r.top() + r.height() * 0.22),
        Align2::CENTER_CENTER,
        "GX PLAYER  ·  STUDIO REFERENCE",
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
        format!(
            "{:02}:{:06.3}   ·   FRAME {:03}   ·   1280×720   ·   30 FPS",
            (t / 60.0) as u64,
            t % 60.0,
            frame % 1000
        ),
        FontId::monospace(14.5 * s),
        muted,
    );

    // Monochrome harmonic waveform bars
    let n = 44;
    let (bw, gap) = (5.5 * s, 8.5 * s);
    let total = n as f32 * bw + (n - 1) as f32 * gap;
    for i in 0..n {
        let norm_dist = ((i as f32 + 0.5) / n as f32 - 0.5).abs() * 2.0;
        let envelope = (1.0 - norm_dist * norm_dist).max(0.15);
        let wave = (0.25 + 0.75 * ((t * 2.8 + i as f64 * 0.34).sin().abs())) as f32;
        let h = wave * envelope * 96.0 * s;
        let x = r.center().x - total / 2.0 + i as f32 * (bw + gap);
        let alpha = (90.0 + 150.0 * envelope).round().clamp(75.0, 240.0) as u8;
        let col = mc(Color32::from_rgba_unmultiplied(245, 245, 247, alpha));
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
    p.rect_filled(
        Rect::from_min_max(pos2(r.left(), r.bottom() - 3.0 * s), pos2(x, r.bottom())),
        0.0,
        ink,
    );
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
        .map(|(i, l)| Cue {
            start: i as f64 * 5.0 + 0.3,
            end: i as f64 * 5.0 + 4.7,
            text: l.to_string(),
        })
        .collect()
}
