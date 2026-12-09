// @generated from design/design-tokens.json by app/build.rs. DO NOT EDIT.
#![allow(dead_code)]

pub mod colors {
    pub mod light {
        pub const BACKGROUND: [u8; 4] = [242, 242, 247, 255];
        pub const BACKGROUND_ARGB: u32 = 0xFFF2F2F7;
        pub const SURFACE: [u8; 4] = [255, 255, 255, 255];
        pub const SURFACE_ARGB: u32 = 0xFFFFFFFF;
        pub const ELEVATED_SURFACE: [u8; 4] = [255, 255, 255, 255];
        pub const ELEVATED_SURFACE_ARGB: u32 = 0xFFFFFFFF;
        pub const LABEL: [u8; 4] = [0, 0, 0, 255];
        pub const LABEL_ARGB: u32 = 0xFF000000;
        pub const SECONDARY_LABEL: [u8; 4] = [60, 60, 67, 153];
        pub const SECONDARY_LABEL_ARGB: u32 = 0x993C3C43;
        pub const ACCESSIBLE_SECONDARY_LABEL: [u8; 4] = [60, 60, 67, 199];
        pub const ACCESSIBLE_SECONDARY_LABEL_ARGB: u32 = 0xC73C3C43;
        pub const TERTIARY_LABEL: [u8; 4] = [60, 60, 67, 77];
        pub const TERTIARY_LABEL_ARGB: u32 = 0x4D3C3C43;
        pub const SEPARATOR: [u8; 4] = [60, 60, 67, 74];
        pub const SEPARATOR_ARGB: u32 = 0x4A3C3C43;
        pub const BLUE: [u8; 4] = [0, 122, 255, 255];
        pub const BLUE_ARGB: u32 = 0xFF007AFF;
        pub const GREEN: [u8; 4] = [52, 199, 89, 255];
        pub const GREEN_ARGB: u32 = 0xFF34C759;
        pub const ORANGE: [u8; 4] = [255, 149, 0, 255];
        pub const ORANGE_ARGB: u32 = 0xFFFF9500;
        pub const RED: [u8; 4] = [255, 59, 48, 255];
        pub const RED_ARGB: u32 = 0xFFFF3B30;
        pub const FILL_SUBTLE: [u8; 4] = [60, 60, 67, 31];
        pub const FILL_SUBTLE_ARGB: u32 = 0x1F3C3C43;
        pub const FILL_TRACK: [u8; 4] = [60, 60, 67, 51];
        pub const FILL_TRACK_ARGB: u32 = 0x333C3C43;
        pub const DOCK_GLASS: [u8; 4] = [255, 255, 255, 224];
        pub const DOCK_GLASS_ARGB: u32 = 0xE0FFFFFF;
        pub const DOCK_SOLID_FALLBACK: [u8; 4] = [255, 255, 255, 255];
        pub const DOCK_SOLID_FALLBACK_ARGB: u32 = 0xFFFFFFFF;
        pub const SCRIM: [u8; 4] = [0, 0, 0, 89];
        pub const SCRIM_ARGB: u32 = 0x59000000;
    }
    pub mod dark {
        pub const BACKGROUND: [u8; 4] = [0, 0, 0, 255];
        pub const BACKGROUND_ARGB: u32 = 0xFF000000;
        pub const SURFACE: [u8; 4] = [28, 28, 30, 255];
        pub const SURFACE_ARGB: u32 = 0xFF1C1C1E;
        pub const ELEVATED_SURFACE: [u8; 4] = [44, 44, 46, 255];
        pub const ELEVATED_SURFACE_ARGB: u32 = 0xFF2C2C2E;
        pub const LABEL: [u8; 4] = [255, 255, 255, 255];
        pub const LABEL_ARGB: u32 = 0xFFFFFFFF;
        pub const SECONDARY_LABEL: [u8; 4] = [235, 235, 245, 153];
        pub const SECONDARY_LABEL_ARGB: u32 = 0x99EBEBF5;
        pub const ACCESSIBLE_SECONDARY_LABEL: [u8; 4] = [235, 235, 245, 153];
        pub const ACCESSIBLE_SECONDARY_LABEL_ARGB: u32 = 0x99EBEBF5;
        pub const TERTIARY_LABEL: [u8; 4] = [235, 235, 245, 77];
        pub const TERTIARY_LABEL_ARGB: u32 = 0x4DEBEBF5;
        pub const SEPARATOR: [u8; 4] = [84, 84, 88, 166];
        pub const SEPARATOR_ARGB: u32 = 0xA6545458;
        pub const BLUE: [u8; 4] = [10, 132, 255, 255];
        pub const BLUE_ARGB: u32 = 0xFF0A84FF;
        pub const GREEN: [u8; 4] = [48, 209, 88, 255];
        pub const GREEN_ARGB: u32 = 0xFF30D158;
        pub const ORANGE: [u8; 4] = [255, 159, 10, 255];
        pub const ORANGE_ARGB: u32 = 0xFFFF9F0A;
        pub const RED: [u8; 4] = [255, 69, 58, 255];
        pub const RED_ARGB: u32 = 0xFFFF453A;
        pub const FILL_SUBTLE: [u8; 4] = [44, 44, 46, 255];
        pub const FILL_SUBTLE_ARGB: u32 = 0xFF2C2C2E;
        pub const FILL_TRACK: [u8; 4] = [84, 84, 88, 166];
        pub const FILL_TRACK_ARGB: u32 = 0xA6545458;
        pub const DOCK_GLASS: [u8; 4] = [28, 28, 30, 204];
        pub const DOCK_GLASS_ARGB: u32 = 0xCC1C1C1E;
        pub const DOCK_SOLID_FALLBACK: [u8; 4] = [28, 28, 30, 255];
        pub const DOCK_SOLID_FALLBACK_ARGB: u32 = 0xFF1C1C1E;
        pub const SCRIM: [u8; 4] = [0, 0, 0, 153];
        pub const SCRIM_ARGB: u32 = 0x99000000;
    }
    pub mod video_hud {
        pub const GLASS: [u8; 4] = [18, 18, 22, 204];
        pub const GLASS_ARGB: u32 = 0xCC121216;
        pub const SOLID_FALLBACK: [u8; 4] = [28, 28, 30, 255];
        pub const SOLID_FALLBACK_ARGB: u32 = 0xFF1C1C1E;
        pub const BORDER: [u8; 4] = [255, 255, 255, 31];
        pub const BORDER_ARGB: u32 = 0x1FFFFFFF;
        pub const TEXT: [u8; 4] = [255, 255, 255, 255];
        pub const TEXT_ARGB: u32 = 0xFFFFFFFF;
        pub const SECONDARY_TEXT: [u8; 4] = [235, 235, 245, 153];
        pub const SECONDARY_TEXT_ARGB: u32 = 0x99EBEBF5;
        pub const SCRIM_TOP: [u8; 4] = [0, 0, 0, 0];
        pub const SCRIM_TOP_ARGB: u32 = 0x00000000;
        pub const SCRIM_BOTTOM: [u8; 4] = [0, 0, 0, 153];
        pub const SCRIM_BOTTOM_ARGB: u32 = 0x99000000;
        pub const TRACK_NEUTRAL: [u8; 4] = [255, 255, 255, 77];
        pub const TRACK_NEUTRAL_ARGB: u32 = 0x4DFFFFFF;
    }
}

pub mod typography {
    #[derive(Clone, Copy, Debug)]
    pub struct TypeToken {
        pub size: f32,
        pub line_height: f32,
        pub weight: u16,
        pub letter_spacing: f32,
    }
    pub const LARGE_TITLE: TypeToken = TypeToken {
        size: 34.0,
        line_height: 40.0,
        weight: 700,
        letter_spacing: -0.40,
    };
    pub const TITLE: TypeToken = TypeToken {
        size: 22.0,
        line_height: 28.0,
        weight: 600,
        letter_spacing: -0.25,
    };
    pub const HEADLINE: TypeToken = TypeToken {
        size: 17.0,
        line_height: 22.0,
        weight: 600,
        letter_spacing: -0.15,
    };
    pub const BODY: TypeToken = TypeToken {
        size: 17.0,
        line_height: 22.0,
        weight: 400,
        letter_spacing: 0.00,
    };
    pub const SUBHEAD: TypeToken = TypeToken {
        size: 15.0,
        line_height: 20.0,
        weight: 400,
        letter_spacing: 0.00,
    };
    pub const FOOTNOTE: TypeToken = TypeToken {
        size: 13.0,
        line_height: 18.0,
        weight: 400,
        letter_spacing: 0.00,
    };
    pub const CAPTION: TypeToken = TypeToken {
        size: 11.0,
        line_height: 13.0,
        weight: 500,
        letter_spacing: 0.10,
    };
}

pub mod spacing {
    pub const NONE: f32 = 0.0;
    pub const HAIRLINE: f32 = 1.0;
    pub const S1_5: f32 = 1.5;
    pub const S2: f32 = 2.0;
    pub const S2_5: f32 = 2.5;
    pub const S3: f32 = 3.0;
    pub const S4: f32 = 4.0;
    pub const S5: f32 = 5.0;
    pub const S6: f32 = 6.0;
    pub const S8: f32 = 8.0;
    pub const S10: f32 = 10.0;
    pub const S12: f32 = 12.0;
    pub const S14: f32 = 14.0;
    pub const S16: f32 = 16.0;
    pub const S18: f32 = 18.0;
    pub const S20: f32 = 20.0;
    pub const S22: f32 = 22.0;
    pub const S24: f32 = 24.0;
    pub const S26: f32 = 26.0;
    pub const S28: f32 = 28.0;
    pub const S32: f32 = 32.0;
    pub const S36: f32 = 36.0;
    pub const S40: f32 = 40.0;
    pub const S44: f32 = 44.0;
    pub const S48: f32 = 48.0;
    pub const S54: f32 = 54.0;
    pub const S64: f32 = 64.0;
    pub const S72: f32 = 72.0;
    pub const S92: f32 = 92.0;
    pub const MARGIN_PHONE: f32 = 16.0;
    pub const MARGIN_TABLET_DESKTOP: f32 = 24.0;
    pub const SEPARATOR_INSET: f32 = 16.0;
}

pub mod radius {
    pub const NONE: f32 = 0.0;
    pub const CHIP: f32 = 8.0;
    pub const CARD: f32 = 12.0;
    pub const THUMBNAIL: f32 = 12.0;
    pub const SHEET: f32 = 20.0;
    pub const DOCK: f32 = 28.0;
    pub const PILL: f32 = 999.0;
}

pub mod size {
    pub const AVATAR_OVERLAP: f32 = 8.0;
    pub const AVATAR_PROFILE: f32 = 44.0;
    pub const AVATAR_TOP_BAR: f32 = 36.0;
    pub const BORDER_PX: f32 = 1.0;
    pub const CAROUSEL_CARD_WIDTH: f32 = 240.0;
    pub const CAROUSEL_THUMB_HEIGHT: f32 = 135.0;
    pub const DESKTOP_BREAKPOINT: f32 = 840.0;
    pub const DIALOG_MAX_WIDTH: f32 = 440.0;
    pub const FIRST_PLAY_GUIDE_BOX: f32 = 280.0;
    pub const FLOATING_DOCK_HEIGHT: f32 = 64.0;
    pub const HUD_SECONDARY_BUTTON: f32 = 48.0;
    pub const ICON_MEDIUM: f32 = 20.0;
    pub const ICON_SMALL: f32 = 16.0;
    pub const ICON_STANDARD: f32 = 24.0;
    pub const ICON_STROKE: f32 = 1.5;
    pub const ICON_TINY: f32 = 12.0;
    pub const JAM_AVATAR: f32 = 28.0;
    pub const JOIN_CODE_BOX_HEIGHT: f32 = 48.0;
    pub const JOIN_CODE_BOX_WIDTH: f32 = 42.0;
    pub const MAX_CONTENT_WIDTH: f32 = 880.0;
    pub const PLAYER_PLAY_PAUSE_BUTTON: f32 = 64.0;
    pub const PREVIEW_THUMB_HEIGHT: f32 = 90.0;
    pub const PREVIEW_THUMB_WIDTH: f32 = 160.0;
    pub const PRIMARY_BUTTON_DESKTOP: f32 = 44.0;
    pub const PROFILE_PREVIEW_AVATAR: f32 = 72.0;
    pub const PROGRESS_BAR: f32 = 3.0;
    pub const QR_CODE_SIZE: f32 = 192.0;
    pub const SCRUBBER_HIT_HEIGHT: f32 = 48.0;
    pub const SCRUBBER_THUMB_ACTIVE: f32 = 9.0;
    pub const SCRUBBER_THUMB_REST: f32 = 6.0;
    pub const SCRUBBER_TRACK_ACTIVE: f32 = 8.0;
    pub const SCRUBBER_TRACK_REST: f32 = 4.0;
    pub const SEGMENTED_HEIGHT: f32 = 40.0;
    pub const SHEET_HANDLE_HEIGHT: f32 = 4.0;
    pub const SHEET_HANDLE_WIDTH: f32 = 40.0;
    pub const SHEET_MAX_HEIGHT: f32 = 640.0;
    pub const SIDE_PANEL_WIDTH: f32 = 360.0;
    pub const SIDEBAR_COLLAPSE_WIDTH: f32 = 900.0;
    pub const SLIDER_HIT_HEIGHT: f32 = 48.0;
    pub const SLIDER_THUMB_ACTIVE: f32 = 20.0;
    pub const SLIDER_THUMB_REST: f32 = 16.0;
    pub const SLIDER_TRACK_ACTIVE: f32 = 6.0;
    pub const SLIDER_TRACK_REST: f32 = 4.0;
    pub const SWATCH_SIZE: f32 = 40.0;
    pub const SWITCH_THUMB_SIZE: f32 = 22.0;
    pub const SWITCH_TRACK_HEIGHT: f32 = 26.0;
    pub const SWITCH_TRACK_WIDTH: f32 = 46.0;
    pub const SYNC_DOT: f32 = 6.0;
    pub const TABLET_BREAKPOINT: f32 = 600.0;
    pub const THUMB_LIST_HEIGHT: f32 = 63.0;
    pub const THUMB_LIST_WIDTH: f32 = 112.0;
    pub const TOUCH_TARGET_ANDROID: f32 = 48.0;
    pub const TOUCH_TARGET_DESKTOP: f32 = 32.0;
}

pub mod motion {
    pub const MICRO_SPRING_DAMPING: f32 = 1.000;
    pub const MICRO_SPRING_STIFFNESS: f32 = 780.0;
    pub const UI_SPRING_DAMPING: f32 = 1.000;
    pub const UI_SPRING_STIFFNESS: f32 = 1500.0;
    pub const SHEET_SPRING_DAMPING: f32 = 0.880;
    pub const SHEET_SPRING_STIFFNESS: f32 = 400.0;
    pub const MAJOR_SPRING_DAMPING: f32 = 0.920;
    pub const MAJOR_SPRING_STIFFNESS: f32 = 320.0;
    pub const FADE_DURATION_MS: u32 = 200;
    pub const HUD_AUTO_HIDE_MS: u32 = 3000;
    pub const FIRST_PLAY_OVERLAY_MS: u32 = 5000;
}

pub mod elevation {
    pub const FLOATING_OFFSET_Y: f32 = 8.0;
    pub const FLOATING_BLUR: f32 = 24.0;
    pub const FLOATING_SHADOW_ALPHA: f32 = 0.18;
}
