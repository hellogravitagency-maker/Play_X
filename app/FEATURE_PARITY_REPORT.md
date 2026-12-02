# PlayX Pro — Cross-Platform Feature Parity Report

**Architecture:** Independent native UIs backed by shared GRAVIT Monochrome White & Dark tokens (`DESIGN_SYSTEM.md`) and shared MX Player gesture physics (`MECHANICS.md`, `mechanics.json`).

---

## 1. Design System & Motion Parity

| Capability | Android (`Theme.kt`, `AppleDesign.kt`) | Windows (`ui_kit.rs`, `app.rs`) | Status |
| :--- | :--- | :--- | :--- |
| **GRAVIT White & Dark Themes** | `GravitLightPalette` (`#FFFFFF` / `#F5F5F7` / `#1D1D1F`) & `GravitDarkPalette` (`#000000` / `#161617` / `#F5F5F7`) with `AppThemeMode` (`System`, `White`, `Dark`) | Dynamic accessors (`k::bg()`, `k::sidebar()`, `k::card()`, `k::pill_fill()`, `k::text()`) driven by `ThemeMode` (`System`, `White`, `Dark`) + `--theme` CLI flag | Parity |
| **Strict Monochrome Discipline** | Zero chromatic UI accents; custom `GravitMonochromeSwitch`, monochrome sliders, silver/white cinema HUD (`CinemaGlass` / `CinemaInk`) | Zero chromatic UI accents; monochrome switches, sliders, drive meters, `Reference Studio Reel` (`demo.rs`), and `cinema_*` player HUD | Parity |
| **Two-Tone Editorial Headers** | `GravitTwoToneTitle` (`Primary` + `Secondary`) | `k::two_tone_heading` | Parity |
| **Glass & Specular Materials** | `GravitGlassSurface` + hairline border | `bento_frame` / `cinema_glass_frame` + `paint_specular_rim` | Parity |
| **Spring Motion System** | `GravitMotion` (`microSpring`, `uiSpring`, `sheetSpring`, `majorSpring`) | `k::spring_bool` / `k::spring_f32` damped harmonic solver | Parity |
| **Reduced-Motion Support** | Honors in-app `reduceMotion` toggle + Android `ANIMATOR_DURATION_SCALE` | Honors in-app `s.reduce_motion` via `k::set_reduce_motion` + instant snap | Parity |

---

## 2. Home Workspace & Library Navigation

| Feature | Android (`LibraryScreen.kt`, `SettingsScreen.kt`) | Windows (`home_ui.rs`) | Status |
| :--- | :--- | :--- | :--- |
| **Theme Switcher** | Instant header Sun/Moon icon button + `System / White / Dark` chips in Settings `06 · Appearance` | Instant header Sun/Moon icon button + `System / White / Dark` chips in Settings & Inspector | Parity |
| **Navigation Modes** | `Explorer`, `Folders`, `Videos`, Category filter chips (`All`, `Recent`, `Favorites`, `HD/UHD`, `Subtitled`, `10m+`) | Sidebar Rail (`Explorer`, `Folders`, `All Videos`, `Recent`, `Favorites`, `Settings`) + `Drive Locations` + `Pinned Folders` | Platform-adapted parity |
| **Continue Watching Carousel** | Horizontal resume strip with monochrome progress bar | Continue Watching strip with monochrome progress bar + resume timestamp | Parity |
| **Favorites & Pinning** | Star toggle on cards (`favoriteUris` persisted in `SettingsRepository`) | Star toggle on grid/list cards + context menu (`favorites` persisted in `settings.json`) | Parity |
| **Grid / List View & Sorting** | Grid & list layouts, sort by Name/Date/Size/Duration + direction toggle | Grid & list layouts, sort by Name/Date/Size/Duration + direction toggle | Parity |
| **Storage / Folder Explorer** | Multi-volume browser + breadcrumb hierarchy | Drive capacity overview + Explorer breadcrumbs + context menus + drag-and-drop overlay | Parity |

---

## 3. Video Player & Desktop/Mobile Ergonomics

| Feature | Android (`PlayerScreen.kt`, `PlayerActivity.kt`) | Windows (`app.rs`, `inspector_ui.rs`) | Status |
| :--- | :--- | :--- | :--- |
| **Playback Engine** | Media3 ExoPlayer (HW/SW decoder cycling) | FFmpeg decoder + `rodio` audio output (HW/SW toggle) | Parity |
| **Timeline & Markers** | `GravitCapsuleScrubber` with monochrome A-B segment & bookmark pins | Timeline scrubber with monochrome A-B range, chapter dots, bookmark pins | Parity |
| **Hover Frame Previews** | Gesture drag preview HUD with seek delta | Live timeline hover thumbnail preview + timestamp pill | Desktop-native |
| **Ambient Lighting** | Canvas ambient halo (`ambientGlowEnabled`) | Edge-sampled video ambient glow (`s.ambient_glow`) | Parity |
| **Frame Stepping** | `-1f` / `+1f` capsule controls when paused | `-1f` / `+1f` pills in bottom dock when paused + `,` / `.` hotkeys | Parity |
| **Picture-in-Picture / Mini** | Android system Picture-in-Picture (`onEnterPip`) | Always-on-top borderless Mini Player (`Ctrl`/toggle icon) | Platform-native |
| **Up Next Card** | Next/Prev track navigation & Queue sheet | Animated Up Next card in last 10 seconds (`up_next_card`) | Parity |
| **Drag-and-Drop / Shortcuts** | Touch/TV remote keys + external file picker | Full keyboard shortcut table + visual Drop overlay | Parity |

---

## 4. MX Player Gesture Engine (`GestureEngine.kt` / `mechanics.rs`)

| Gesture | Formula / Constant | Android | Windows | Status |
| :--- | :--- | :--- | :--- | :--- |
| **Horizontal Seek** | `10.0 s / cm` (`DRAG_SEEK_SEC_PER_CM`), ±30° sector classification | Touch swipe anywhere | Left-mouse horizontal drag on video | Parity |
| **Brightness (Left)** | 250 dp/pt full range, gamma `1.8` (`bright^1.8`) | Left-half vertical drag | Left-half vertical drag | Parity |
| **Volume + Boost (Right)** | 250 dp/pt full range, 0–100% + gated Software Boost to 200% | Right-half vertical drag | Right-half vertical drag + wheel | Parity |
| **Double-Tap Seek** | Left 1/3 `-step`, Center play/pause, Right 1/3 `+step` | Touch zones | Canvas click zones | Parity |
| **Long-Press Fast Play** | Press & hold -> `2.0x`, slide left/right to step presets | Hold + horizontal drag | Hold + horizontal drag | Parity |
| **Two-Finger / Speed Drag** | `0.25x` – `4.0x` in `0.05x` increments | Two-finger vertical drag | Right-mouse vertical speed drag | Parity |
| **Pinch Zoom & Pan** | `1.0x` – `4.0x` with 5% magnet snap at `1.0x` | Multi-touch pinch + drag | Ctrl+Wheel zoom + zoomed drag pan | Parity |
| **Subtitle Gestures** | Horizontal swipe between cues | Swipe directly on subtitle text | `Q` / `W` shortcuts & Inspector cue buttons | Parity |
| **HUD Auto-Hide** | Default `2000 ms` inactivity timer | `hudAutoHideMs` | `s.hud_auto_hide_secs` | Parity |

---

## 5. Audio DSP & Subtitles Parity

| Feature | Android (`AudioDspController.kt`, `PlayerSheets.kt`) | Windows (`media.rs`, `inspector_ui.rs`) | Status |
| :--- | :--- | :--- | :--- |
| **5-Band Equalizer + Graph** | Hardware `Equalizer` DSP, 12 presets, animated monochrome frequency curve | FFmpeg `equalizer` filtergraph, 12 presets, animated monochrome 5-band curve + vertical sliders | Parity |
| **Audio Enhancement** | Bass Boost, Virtualizer, 7 Reverbs, `LoudnessEnhancer` (to 200%), Night Mode, Stereo mode | Bass Boost, Night Mode compression, Dialogue Presence Boost, Spatial Soundstage, Boost (to 200%) | Parity |
| **Subtitle Workspace** | Tabbed sheet (`Transcript`, `Sync & Tracks`, `Typography`), 13 formats, monochrome ink swatches | Subtitles Inspector tab with track switcher, cue jumper, delay/scale, monochrome ink swatches & Transcript list | Parity |
