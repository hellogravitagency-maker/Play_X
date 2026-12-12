//! Player rules recovered from MX Player 3.6.1 (see docs/MECHANICS.md for the method addresses).
//! Desktop conversion: one egui point is treated as one Android dp, and a centimetre is
//! 96 / 2.54 points (Windows' logical 96 dpi).

use std::f64::consts::PI;

/// Preference "gestures" default (lhh.p).
pub const DEFAULT_GESTURES: u32 = 13305;

pub mod bits {
    pub const PINCH_ZOOM: u32 = 1;
    pub const PAN: u32 = 2;
    pub const ZOOM_AND_PAN: u32 = 4;
    pub const SEEK: u32 = 8;
    pub const VOLUME: u32 = 16;
    pub const BRIGHTNESS: u32 = 32;
    pub const DOUBLE_TAP_PLAY: u32 = 64;
    pub const SUBTITLE_SCROLL: u32 = 128;
    pub const SUBTITLE_ZOOM: u32 = 256;
    pub const SUBTITLE_MOVE: u32 = 512;
    pub const DOUBLE_TAP_ZOOM: u32 = 1024;
    pub const SPEED_DRAG: u32 = 2048;
    pub const DOUBLE_TAP_SEEK: u32 = 4096;
    pub const LONG_PRESS_FAST: u32 = 8192;
}

/// Every gesture bit with the name and how it is done with a mouse.
pub const GESTURES: [(u32, &str, &str); 14] = [
    (bits::PINCH_ZOOM, "Zoom", "Ctrl + scroll wheel"),
    (bits::PAN, "Pan", "Shift + drag or middle-drag"),
    (
        bits::ZOOM_AND_PAN,
        "Zoom and pan together",
        "Ctrl + scroll, then drag",
    ),
    (bits::SEEK, "Seek", "Drag left or right"),
    (
        bits::VOLUME,
        "Volume",
        "Drag up or down on the right half, or scroll",
    ),
    (
        bits::BRIGHTNESS,
        "Brightness",
        "Drag up or down on the left half",
    ),
    (
        bits::DOUBLE_TAP_PLAY,
        "Double-click play/pause",
        "Double-click the middle third",
    ),
    (
        bits::SUBTITLE_SCROLL,
        "Subtitle scroll",
        "Swipe sideways on the subtitles (0.6 cm): right = previous line",
    ),
    (
        bits::SUBTITLE_ZOOM,
        "Subtitle zoom",
        "Alt + scroll wheel (16-60 sp)",
    ),
    (
        bits::SUBTITLE_MOVE,
        "Subtitle up/down",
        "Press the subtitle text and drag up or down",
    ),
    (
        bits::DOUBLE_TAP_ZOOM,
        "Double-click zoom",
        "Double-click zooms 2x around the pointer (overrides the zones)",
    ),
    (bits::SPEED_DRAG, "Speed", "Right-drag up or down"),
    (
        bits::DOUBLE_TAP_SEEK,
        "Double-click seek",
        "Double-click the left or right third",
    ),
    (
        bits::LONG_PRESS_FAST,
        "Hold for fast speed",
        "Hold the left button",
    ),
];

/// "drag_seek_speed" default 10.0 -> 10 seconds per centimetre (ActivityScreen.onCreate, P5).
pub const DRAG_SEEK_SECONDS_PER_CM: f64 = 10.0;
/// Vertical drags move 0.004 of the full range per dp (ActivityScreen.P5): full range in 250 dp.
pub const VERTICAL_PER_DP: f32 = 0.004;
/// Points per centimetre at Windows' logical 96 dpi.
pub const POINTS_PER_CM: f64 = 96.0 / 2.54;
/// r26.i: touch slop r26.d = densityDpi * 0.11811 (0x3fbe3c7a03d21c98) = 0.3 cm.
pub const TOUCH_SLOP: f64 = 0.3 * POINTS_PER_CM;
/// SubView.<clinit>: subtitle-scroll threshold SubView.x = densityDpi * 0.23622 (0x3fce3c7a03d21c98) = 0.6 cm.
pub const SUBTITLE_SCROLL_MIN: f64 = 0.6 * POINTS_PER_CM;
/// P5+0x0abf: subtitle text background while it is pressed (ARGB 0x60dddddd).
pub const SUBTITLE_PRESS_ARGB: u32 = 0x60dd_dddd;
/// P5+0x0206..0x0210: pinch on subtitles clamps the text size to 16..60 sp.
pub const SUB_PINCH_MIN_SP: f32 = 16.0;
pub const SUB_PINCH_MAX_SP: f32 = 60.0;

/// BrightnessBar.i: table[i] = i^1.8 * (1 - min) / max^1.8 + min (gamma const 0x3ffccccccccccccd).
pub const BRIGHTNESS_GAMMA: f64 = 1.8;
/// BrightnessBar.onFinishInflate: setMax(0x64).
pub const BRIGHTNESS_STEPS: u32 = 100;
/// Apps.f: the device's minimum brightness; 0.05 (0x3fa999999999999a) when it can't be read.
pub const BRIGHTNESS_MIN: f64 = 0.05;

/// lhh.a: zoom clamps to 0.5..4.0 and snaps to 1.0 inside 0.995..1.005.
pub const ZOOM_MIN: f32 = 0.5;
pub const ZOOM_MAX: f32 = 4.0;
/// P5+0x095c: double-tap zoom doubles the fitted size around the tapped point.
pub const DOUBLE_TAP_ZOOM: f32 = 2.0;

/// SoundBar.onFinishInflate: max = L.n * 2 (upper half is software boost), 100 / L.n percent per step.
/// L.n is the device's music-stream step count, read at run time.
pub const VOLUME_SYSTEM_STEPS: u32 = 15; // estimated (Android's default music-stream max)
pub const VOLUME_STEPS: u32 = VOLUME_SYSTEM_STEPS * 2;
pub const VOLUME_MAX_PERCENT: f32 = 200.0;
pub const VOLUME_STEP_PERCENT: f32 = VOLUME_MAX_PERCENT / VOLUME_STEPS as f32;

/// Gesture bits that make a single tap wait for a possible second tap (P5+0x0902: 0x1440).
pub const DOUBLE_TAP_BITS: u32 = 0x1440;

/// yhi.b clamp (0x3fd0000000000000 .. 0x4010000000000000) / P5+0x0409 speed drag.
pub const SPEED_MIN: f64 = 0.25;
pub const SPEED_MAX: f64 = 4.0;
pub const SPEED_STEP: f64 = 0.05;
pub const SPEED_DRAG_FACTOR: f32 = 30.0;
/// "player_fast_speed" default (lhh$a.y6) and `l3f.<init>` horizontal long-press speed steps.
pub const FAST_SPEED: f64 = 2.0;
pub const LONG_PRESS_SPEED_STEPS: [f64; 8] = [0.25, 0.5, 1.0, 1.5, 2.0, 2.5, 3.0, 4.0];
/// "navi_move_interval" default (lhh$a.y6).
pub const SEEK_STEP_SECONDS: f64 = 10.0;
/// ActivityScreen.P5 postDelayed(…, 300).
pub const DOUBLE_TAP_MS: u64 = 300;
/// TapSeekLayout.e badge reset.
pub const TAP_SEEK_RESET_MS: u64 = 1000;
/// P5+0x0afb: ViewConfiguration.getLongPressTimeout(), read from the device at run time
/// (snappy 350 ms hold for responsive MX-style speed boost).
pub const LONG_PRESS_MS: u64 = 350;
/// "interface_auto_hide_delay" default (uao.<init>) is index 2 of the uao.c table = 2000 ms.
pub const AUTO_HIDE_DEFAULT_INDEX: u32 = 2;
pub const AUTO_HIDE_MAX_INDEX: u32 = 23;

/// Subtitle style rules (xbo.a, pbo.a).
pub const SUB_BASE_SP: f32 = 16.0;
pub const SUB_SCALE_MIN: f32 = 0.5;
pub const SUB_SCALE_MAX: f32 = 5.5;

/// Equalizer: band centres and presets (estimated: Android's stock 5-band equalizer).
pub const EQ_BANDS_HZ: [f32; 5] = [60.0, 230.0, 910.0, 3600.0, 14000.0];
pub const EQ_RANGE_DB: f32 = 15.0;
pub const EQ_PRESETS: [(&str, [f32; 5]); 10] = [
    ("Normal", [3.0, 0.0, 0.0, 0.0, 3.0]),
    ("Classical", [5.0, 3.0, -2.0, 4.0, 4.0]),
    ("Dance", [6.0, 0.0, 2.0, 4.0, 1.0]),
    ("Flat", [0.0, 0.0, 0.0, 0.0, 0.0]),
    ("Folk", [3.0, 0.0, 0.0, 2.0, -1.0]),
    ("Heavy Metal", [4.0, 1.0, 9.0, 3.0, 0.0]),
    ("Hip Hop", [5.0, 3.0, 0.0, 1.0, 3.0]),
    ("Jazz", [4.0, 2.0, -2.0, 2.0, 5.0]),
    ("Pop", [-1.0, 2.0, 5.0, 1.0, -2.0]),
    ("Rock", [5.0, 3.0, -1.0, 3.0, 5.0]),
];

/// Android `PresetReverb` environment presets verified from MX `nao` audio-effects controller.
pub const REVERB_PRESETS: [&str; 7] = [
    "None",
    "Small Room",
    "Medium Room",
    "Large Room",
    "Medium Hall",
    "Large Hall",
    "Plate",
];

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Direction {
    None,
    Up,
    Down,
    Left,
    Right,
}

/// ActivityScreen.r5: picks the swipe direction from atan2(dy, dx); diagonals are ignored.
pub fn direction(x0: f32, y0: f32, x1: f32, y1: f32, slop: f64) -> Direction {
    let dx = (x1 - x0) as f64;
    let dy = (y1 - y0) as f64;
    if dx == 0.0 && dy == 0.0 {
        return Direction::None;
    }
    if (dx * dx + dy * dy).sqrt() < slop {
        return Direction::None;
    }
    let a = dy.atan2(dx);
    if a > 5.0 * PI / 6.0 || a < -5.0 * PI / 6.0 {
        Direction::Left
    } else if a > -PI / 6.0 && a < PI / 6.0 {
        Direction::Right
    } else if a > PI / 3.0 && a < 2.0 * PI / 3.0 {
        Direction::Down
    } else if a > -2.0 * PI / 3.0 && a < -PI / 3.0 {
        Direction::Up
    } else {
        Direction::None
    }
}

/// Seconds moved by a horizontal drag of `dx` points (10 s per cm).
pub fn drag_seek_seconds(dx: f32) -> f64 {
    dx as f64 / POINTS_PER_CM * DRAG_SEEK_SECONDS_PER_CM
}

/// Steps moved by an upward drag of `dy_up` points over a range of `max_steps`.
pub fn vertical_steps(dy_up: f32, max_steps: u32) -> f32 {
    dy_up * max_steps as f32 * VERTICAL_PER_DP
}

pub fn clamp_speed(s: f64) -> f64 {
    ((s / SPEED_STEP).round() * SPEED_STEP).clamp(SPEED_MIN, SPEED_MAX)
}

/// Two-finger (here: right-button) speed drag: 0.05x per whole step of dy * 0.004 * 30.
pub fn speed_drag(start: f64, dy_up: f32) -> f64 {
    let steps = (dy_up * VERTICAL_PER_DP * SPEED_DRAG_FACTOR) as i32;
    clamp_speed(start + steps as f64 * SPEED_STEP)
}

/// Horizontal long-press drag speed stepping (`l3f.b` / `l3f.e`): steps by one preset in
/// `LONG_PRESS_SPEED_STEPS` (`0.25..4.0`).
pub fn step_long_press_speed(current: f64, delta: i32) -> f64 {
    if delta == 0 {
        return current;
    }
    let mut best_idx = 0usize;
    let mut best_dist = f64::MAX;
    for (idx, &v) in LONG_PRESS_SPEED_STEPS.iter().enumerate() {
        let d = (v - current).abs();
        if d < best_dist {
            best_dist = d;
            best_idx = idx;
        }
    }
    let next = (best_idx as i32 + delta.clamp(-1, 1))
        .clamp(0, (LONG_PRESS_SPEED_STEPS.len() - 1) as i32) as usize;
    LONG_PRESS_SPEED_STEPS[next]
}

/// Target speed when MX press-and-hold activates: jumps to `configured_fast` (default 2.0x),
/// or steps up to the next higher preset if already playing at or above `configured_fast`.
pub fn long_press_target_speed(current_speed: f64, configured_fast: f64) -> f64 {
    let base = clamp_speed(configured_fast.max(1.25));
    if current_speed < base - 0.05 {
        base
    } else {
        step_long_press_speed(current_speed, 1)
    }
}

/// lhh.a: clamp a zoom factor and snap it to 100% when it is within half a percent.
pub fn clamp_zoom(z: f32) -> f32 {
    if z < ZOOM_MIN {
        ZOOM_MIN
    } else if z > ZOOM_MAX {
        ZOOM_MAX
    } else if (0.995..1.005).contains(&z) {
        1.0
    } else {
        z
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum VerticalTarget {
    Brightness,
    Volume,
}

/// P5+0x057e: both on -> left half brightness, right half volume; one on -> it takes the whole screen.
pub fn vertical_target(x: f32, width: f32, gestures: u32) -> Option<VerticalTarget> {
    let bri = gestures & bits::BRIGHTNESS != 0;
    let vol = gestures & bits::VOLUME != 0;
    match (bri, vol) {
        (true, true) => Some(if x < width / 2.0 {
            VerticalTarget::Brightness
        } else {
            VerticalTarget::Volume
        }),
        (true, false) => Some(VerticalTarget::Brightness),
        (false, true) => Some(VerticalTarget::Volume),
        (false, false) => None,
    }
}

/// P5+0x0881: on release, a sideways subtitle swipe of at least 0.6 cm moves one line:
/// to the right = previous line (-1), to the left = next line (+1).
pub fn subtitle_scroll_step(dx: f32) -> i32 {
    let dx = dx as f64;
    if dx >= SUBTITLE_SCROLL_MIN {
        -1
    } else if dx <= -SUBTITLE_SCROLL_MIN {
        1
    } else {
        0
    }
}

/// BrightnessBar.i power curve.
pub fn brightness_curve(level: f32, max: u32, min_b: f64) -> f64 {
    let d = (1.0 - min_b) / (max as f64).powf(BRIGHTNESS_GAMMA);
    (level.max(0.0) as f64).powf(BRIGHTNESS_GAMMA) * d + min_b
}

/// uao.c: the auto-hide delay for slider position `i` (0..=23).
pub fn auto_hide_ms(i: u32) -> u64 {
    let i = i.min(AUTO_HIDE_MAX_INDEX) as u64;
    if i <= 8 {
        i * 500 + 1000
    } else if i <= 13 {
        (i - 8) * 1000 + 5000
    } else {
        (i - 13) * 5000 + 10000
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum TapZone {
    Rewind,
    PlayPause,
    Forward,
}

/// hd6.a / TapSeekLayout: thirds when play/pause and seek are both on.
pub fn tap_zone(x: f32, width: f32, gestures: u32) -> Option<TapZone> {
    let play = gestures & bits::DOUBLE_TAP_PLAY != 0;
    let seek = gestures & bits::DOUBLE_TAP_SEEK != 0;
    let f = if width > 0.0 { x / width } else { 0.5 };
    match (play, seek) {
        (true, true) => Some(if f < 1.0 / 3.0 {
            TapZone::Rewind
        } else if f > 2.0 / 3.0 {
            TapZone::Forward
        } else {
            TapZone::PlayPause
        }),
        // hd6.a: halves when only seeking is on.
        (false, true) => Some(if f < 0.5 {
            TapZone::Rewind
        } else {
            TapZone::Forward
        }),
        (true, false) => Some(TapZone::PlayPause),
        (false, false) => None,
    }
}

/// subtitle_border_thickness: progress * 0.01 + 0.05.
pub fn subtitle_border(progress: f32) -> f32 {
    progress * 0.01 + 0.05
}

/// subtitle_scale: (progress / 100) * 5 + 0.5.
pub fn subtitle_scale(progress: f32) -> f32 {
    progress / 100.0 * 5.0 + 0.5
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn directions_follow_sectors() {
        assert_eq!(direction(0.0, 0.0, 50.0, 5.0, 8.0), Direction::Right);
        assert_eq!(direction(0.0, 0.0, -50.0, 5.0, 8.0), Direction::Left);
        assert_eq!(direction(0.0, 0.0, 3.0, 50.0, 8.0), Direction::Down);
        assert_eq!(direction(0.0, 0.0, 3.0, -50.0, 8.0), Direction::Up);
        assert_eq!(direction(0.0, 0.0, 40.0, 40.0, 8.0), Direction::None);
        assert_eq!(direction(0.0, 0.0, 3.0, 0.0, 8.0), Direction::None);
    }

    #[test]
    fn seek_is_ten_seconds_per_cm() {
        assert!((drag_seek_seconds(POINTS_PER_CM as f32) - 10.0).abs() < 1e-3);
    }

    #[test]
    fn full_vertical_range_in_250_points() {
        assert!((vertical_steps(250.0, 30) - 30.0).abs() < 1e-3);
    }

    #[test]
    fn speed_drag_steps_and_clamps() {
        assert!((speed_drag(1.0, 0.0) - 1.0).abs() < 1e-9);
        assert!((speed_drag(1.0, 8.4) - 1.05).abs() < 1e-9);
        assert_eq!(speed_drag(1.0, 10000.0), SPEED_MAX);
        assert_eq!(speed_drag(1.0, -10000.0), SPEED_MIN);
    }

    #[test]
    fn auto_hide_table() {
        assert_eq!(auto_hide_ms(AUTO_HIDE_DEFAULT_INDEX), 2000);
        assert_eq!(auto_hide_ms(8), 5000);
        assert_eq!(auto_hide_ms(13), 10000);
        assert_eq!(auto_hide_ms(23), 60000);
    }

    #[test]
    fn brightness_ends() {
        assert!((brightness_curve(100.0, BRIGHTNESS_STEPS, BRIGHTNESS_MIN) - 1.0).abs() < 1e-9);
        assert!((brightness_curve(0.0, BRIGHTNESS_STEPS, BRIGHTNESS_MIN) - 0.05).abs() < 1e-9);
    }

    #[test]
    fn zoom_clamp_and_snap() {
        assert_eq!(clamp_zoom(0.2), 0.5);
        assert_eq!(clamp_zoom(9.0), 4.0);
        assert_eq!(clamp_zoom(1.003), 1.0);
        assert_eq!(clamp_zoom(1.5), 1.5);
    }

    #[test]
    fn vertical_sides() {
        let both = bits::BRIGHTNESS | bits::VOLUME;
        assert_eq!(
            vertical_target(10.0, 100.0, both),
            Some(VerticalTarget::Brightness)
        );
        assert_eq!(
            vertical_target(90.0, 100.0, both),
            Some(VerticalTarget::Volume)
        );
        assert_eq!(
            vertical_target(10.0, 100.0, bits::VOLUME),
            Some(VerticalTarget::Volume)
        );
        assert_eq!(vertical_target(10.0, 100.0, 0), None);
    }

    #[test]
    fn subtitle_swipe() {
        let cm = POINTS_PER_CM as f32;
        assert_eq!(subtitle_scroll_step(0.7 * cm), -1);
        assert_eq!(subtitle_scroll_step(-0.7 * cm), 1);
        assert_eq!(subtitle_scroll_step(0.3 * cm), 0);
    }

    #[test]
    fn tap_zones_thirds() {
        let g = DEFAULT_GESTURES;
        assert_eq!(tap_zone(10.0, 300.0, g), Some(TapZone::Rewind));
        assert_eq!(tap_zone(150.0, 300.0, g), Some(TapZone::PlayPause));
        assert_eq!(tap_zone(290.0, 300.0, g), Some(TapZone::Forward));
    }

    #[test]
    fn long_press_speed_steps_presets() {
        assert_eq!(step_long_press_speed(2.0, 1), 2.5);
        assert_eq!(step_long_press_speed(2.0, -1), 1.5);
        assert_eq!(step_long_press_speed(0.25, -1), 0.25);
        assert_eq!(step_long_press_speed(4.0, 1), 4.0);
        assert_eq!(long_press_target_speed(1.0, 2.0), 2.0);
        assert_eq!(long_press_target_speed(2.0, 2.0), 2.5);
    }
}
