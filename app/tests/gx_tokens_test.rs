use playx::gx_tokens;

#[test]
fn generated_tokens_match_phase0_spec() {
    assert_eq!(gx_tokens::colors::light::BACKGROUND_ARGB, 0xFFF2_F2F7);
    assert_eq!(gx_tokens::colors::light::SURFACE_ARGB, 0xFFFF_FFFF);
    assert_eq!(gx_tokens::colors::light::LABEL_ARGB, 0xFF00_0000);
    assert_eq!(gx_tokens::colors::light::SECONDARY_LABEL_ARGB, 0x993C_3C43);
    assert_eq!(gx_tokens::colors::light::BLUE_ARGB, 0xFF00_7AFF);
    assert_eq!(gx_tokens::colors::dark::BACKGROUND_ARGB, 0xFF00_0000);
    assert_eq!(gx_tokens::colors::dark::SURFACE_ARGB, 0xFF1C_1C1E);
    assert_eq!(gx_tokens::colors::dark::ELEVATED_SURFACE_ARGB, 0xFF2C_2C2E);
    assert_eq!(gx_tokens::colors::dark::BLUE_ARGB, 0xFF0A_84FF);
    assert_eq!(gx_tokens::colors::video_hud::GLASS_ARGB, 0xCC12_1216);
    assert_eq!(
        gx_tokens::colors::video_hud::SOLID_FALLBACK_ARGB,
        0xFF1C_1C1E
    );

    assert_eq!(gx_tokens::typography::LARGE_TITLE.size, 34.0);
    assert_eq!(gx_tokens::typography::LARGE_TITLE.line_height, 40.0);
    assert_eq!(gx_tokens::radius::CHIP, 8.0);
    assert_eq!(gx_tokens::radius::CARD, 12.0);
    assert_eq!(gx_tokens::radius::SHEET, 20.0);
    assert_eq!(gx_tokens::radius::DOCK, 28.0);
    assert_eq!(gx_tokens::motion::FADE_DURATION_MS, 200);
    assert_eq!(gx_tokens::motion::HUD_AUTO_HIDE_MS, 3000);
}
