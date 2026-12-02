# PlayX Pro — Quality Assurance Report

**Design Identity:** GRAVIT Monochrome Architecture (`White` + `Dark`) × Apple HIG × MX Player  
**Verified Platforms:** Android (`com.playx.player`) & Windows Desktop (`playx.exe`)

---

## 1. Build Verification

| Platform | Command | Output Artifact | Result |
| :--- | :--- | :--- | :--- |
| **Android APK** | `.\gradlew.bat testDebugUnitTest assembleDebug` (JDK 21) | `app/build/outputs/apk/debug/app-debug.apk` (20,546,655 bytes) | **PASSED** (`BUILD SUCCESSFUL`) |
| **Windows EXE** | `cargo build --release` | `target/release/playx.exe` (17,378,488 bytes) | **PASSED** (`Finished release [optimized]`) |

---

## 2. Automated Unit Test Results

### Windows Desktop (`cargo test`)
**20 passed · 0 failed · 0 ignored**
- **Gesture & Mechanics (`mechanics::tests` — 11 tests):**
  - `seek_is_ten_seconds_per_cm`, `directions_follow_sectors`, `vertical_sides`, `full_vertical_range_in_250_points`, `brightness_ends`, `long_press_speed_steps_presets`, `speed_drag_steps_and_clamps`, `zoom_clamp_and_snap`, `tap_zones_thirds`, `subtitle_swipe`, `auto_hide_table`.
- **Media Scanner & Explorer (`media::tests` — 4 tests):**
  - `natural_order_sorts_numbers_numerically`, `ignored_dirs_skip_system_and_build_folders`, `explorer_breadcrumbs_and_drive_root_parse_cleanly`, `scanner_skips_nomedia_and_hidden_unless_enabled`.
- **Subtitles (`subtitles::tests` — 5 tests):**
  - `srt_and_vtt`, `ass_dialogue`, `extra_mx_formats`, `active_cues`, `scaled_subtitle_speed`.

### Android (`.\gradlew.bat testDebugUnitTest`)
**BUILD SUCCESSFUL (0 failures)** — includes JVM unit verification of `GestureEngine` alongside Kotlin compilation across both `AppThemeMode` palettes (`White`, `Dark`, `System`) and all Compose screens.

---

## 3. Visual Inspection & Monochrome Dual-Theme QA

Screenshots inspected directly on `emulator-5554` (Android `1080×2400`) and Windows desktop (`target/release/playx.exe` in both `--theme white` and `--theme dark`):

### Windows Desktop (`shots/win_white_*.png`, `shots/win_dark_*.png`)
1. **`shots/win_white_home.png` & `shots/win_dark_home.png` (White & Dark Home Workspace):**
   - Verified GRAVIT White (`#FFFFFF` canvas, `#F5F5F7` sidebar & bento cards, `#1D1D1F` primary pills with `#FFFFFF` ink) and GRAVIT Dark (`#000000` canvas, `#161617` sidebar & bento cards, `#F5F5F7` primary pills with `#000000` ink).
   - Verified zero chromatic accents across sidebar rails, drive capacity meters, Continue Watching progress bars, badges, and buttons, plus one-click Sun/Moon theme switcher in the header.
2. **`shots/win_white_inspector.png`, `shots/win_dark_player.png`, `shots/win_dark_inspector.png`:**
   - Verified pure monochrome `Reference Studio Reel` procedural demo (`demo.rs`) with silver waveform bars and neutral graphite ambient framing.
   - Verified cinema frosted-glass top/bottom HUD docks remain crisp dark glass with pure white/silver ink over video even when the app shell is in White theme (`win_white_inspector.png`), while the floating right Inspector adapts seamlessly between `#FFFFFF` (White theme) and `#161617` (Dark theme).
   - Verified `Theme` segmented selector (`System`, `White`, `Dark`) and pure monochrome EQ response curve, vertical sliders, switches, and scrims.

### Android (`emulator-5554`, `shots/android_*.png`)
1. **`shots/android_home_init.png` & `shots/android_white_home.png` (Dark & White Library):**
   - Verified floating pill header with live Sun/Moon toggle switching dynamically between Dark (`#000000` canvas, `#161617` surfaces, white `Open File` pill) and White (`#FFFFFF` canvas, `#F5F5F7` surfaces, obsidian `#1D1D1F` `Open File` pill), along with dynamic `SystemBarStyle` status/nav bar adaptation.
   - Verified zero chromatic icons, folders, badges, or progress indicators.
2. **`shots/android_white_settings.png` & `shots/android_dark_settings.png`:**
   - Verified header `← Library` + `Dark`/`White` toggle pill, pure monochrome custom switches (`GravitMonochromeSwitch`), and achromatic sliders across light and dark modes.
3. **`shots/android_player_hud_full.png` & `shots/android_player_eq.png`:**
   - Verified frosted cinema-glass top HUD, scrollable shortcut pills, high-contrast circular Play/Pause center capsule, `-1f / FRAME STEP / +1f` pill when paused, monochrome scrubber, and dark obsidian 5-band Equalizer sheet with silver frequency response curve.

---

## 4. Before-and-After Screenshot Index

- **Baseline (Before):** `shots/apple_library.png`, `shots/apple_player_v3.png`, `shots/apple_tuner.png`, `shots/now.png`, `shots/player_hud.png`
- **Redesigned Monochrome Dual-Theme (After):**
  - Windows White & Dark: `shots/win_white_home.png`, `shots/win_dark_home.png`, `shots/win_white_inspector.png`, `shots/win_dark_player.png`, `shots/win_dark_inspector.png`
  - Android White & Dark: `shots/android_white_home.png`, `shots/android_home_init.png`, `shots/android_white_settings.png`, `shots/android_dark_settings.png`, `shots/android_player_hud_full.png`, `shots/android_player_eq.png`
