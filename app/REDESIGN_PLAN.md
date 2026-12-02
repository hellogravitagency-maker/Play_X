# PlayX Pro — Complete Product Redesign Plan
**Identity:** GRAVIT × Apple × MX Player  
**Platforms:** Android (Kotlin · Jetpack Compose · Media3) & Windows Desktop (Rust · eframe · egui · FFmpeg · rodio)

---

## 1. Repository Audit Summary

### Existing Architecture & Strengths
- **Shared Mechanics Core:** Both Android (`GestureEngine.kt`) and Windows (`mechanics.rs`) implement verified constants and formulas reverse-engineered from MX Player 3.6.1 (`MECHANICS.md`, `mechanics.json`):
  - Default gesture bitmask `0x33F9` (`13305`)
  - Sector-gated swipe classifier (`atan2`, ±30° / 60–120° / ±150°, 0.3 cm touch slop)
  - Precision horizontal seek (`10 s/cm`, live preview)
  - Vertical brightness (left half, gamma `1.8`, floor `0.05`) & volume (right half, `0..200%` software boost barrier at `100%`)
  - Two-finger / secondary-drag speed (`0.25x..4.0x` in `0.05x` steps)
  - Long-press `2.0x` speed + horizontal step presets (`0.25..4.0`)
  - Double-tap zones (thirds/halves/zoom override, `300 ms` window, `1000 ms` badge reset)
  - Pinch zoom (`0.5x..4.0x`, `0.995..1.005` snap) + rubber-band pan
  - Subtitle scroll (`0.6 cm`), vertical drag (`padding` + `0x60dddddd` highlight), pinch resize (`16..60 sp`), sync (`±100 ms`), speed (`±0.1%`)
  - Auto-hide piecewise table (`uao.c`: index `2` = `2000 ms`)
- **Android Stack:** `MainActivity`, `LibraryScreen`, `PlayerActivity`, `PlayerScreen`, `PlayerSheets`, `AppleDesign`, `PlaybackService` (Media3 + `StereoModeAudioProcessor`), `AudioDspController` (5-band `Equalizer`, 12 presets, `BassBoost`, `Virtualizer`, `PresetReverb`, `LoudnessEnhancer`), `MediaRepository`, `SettingsRepository`, `SubtitleParser` (8 formats).
- **Windows Stack:** `main.rs`, `app.rs`, `ui_kit.rs`, `mechanics.rs`, `media.rs` (FFmpeg video/audio/probe/thumb/preview + rodio sink), `settings.rs`, `subtitles.rs`, `demo.rs`.

### Gaps Identified in Current UI/UX
1. **Visual Identity & Hierarchy:** Both apps look like generic dark iOS-style utility screens with bordered lists (`Open File`/`Stream URL` cards, stacked rounded rows) rather than a cohesive **GRAVIT × Apple** flagship product with two-tone editorial typography, disciplined titanium/void surfaces, and surgical **Ember (`#FF6A39`)** + **Ice Blue (`#38BDF8`)** accents.
2. **Android Navigation & Settings:**
   - No dedicated Home sections for **Recently Added**, **Favorites**, or **Media Categories** (4K/HD, Subtitled, Short/Long).
   - No dedicated **Settings** workspace (currently buried inside `AdvancedToolsSheet` bottom sheet alongside playback tools); `ModalBottomSheet` header overlaps the system status bar (`apple_tuner.png`).
   - Player lacks **centered playback controls**, a **bottom playback dock** separated cleanly from a **custom timeline** with bookmark/AB markers, and refined **gesture discoverability**.
   - Audio equalizer needs a richer animated **frequency response + live harmonic bars**, cleaner grouping of 12 presets, 5 bands, Bass Boost, Virtualizer, Reverb, Loudness, and Stereo config.
   - Subtitles sheet needs a structured **Transcript workspace**, file browser/loader, sync, typography, color/outline/background/position/size controls.
3. **Windows Desktop Workspace:**
   - Docked player sidebar (`library_ui`) looks like a squeezed mobile drawer; needs a clean collapsible studio playlist/explorer drawer.
   - Home workspace needs dedicated navigation for **Home**, **Continue Watching**, **Recent Media**, **Favorites**, **Drive Locations**, **Folder Explorer**, **Settings**, plus drag-and-drop visual dropzone feedback and file context menus.
   - Desktop Player needs **centered floating playback controls** (Play/Pause, Prev/Next, Rewind/Forward) alongside the glass top toolbar, hover thumbnail previews on the timeline, refined ambient edge lighting, collapsible right **Inspector** (Speed, Equalizer, Subtitles, Media Info, Chapters, Bookmarks, Advanced Settings), and crisp keyboard shortcut overlays.
4. **Feature Parity Additions (Backward-Compatible Settings):**
   - Persistent **Favorites** (video & folder starring) on both Android (`SettingsRepository`) and Windows (`settings.rs`).
   - Android dedicated **Settings Screen** covering all 9 required groups: Playback, Audio, Subtitles, Gestures, Decoder, Appearance, Storage, Advanced Tools, About.
   - Windows **Favorites**, **Recent**, **Categories/Filters**, **Context Menus** on Explorer/Library cards, and tabbed **Inspector** drawer.

---

## 2. GRAVIT Design Language Translation

From inspecting live `https://gravit.agency/` (Desktop `1440×900` & Mobile `390×844`, Light & Dark themes):
- **Palette:** Pure OLED/Void canvas (`#0A0A0F` / `#000000`) + Titanium bento cards (`#17171D`) + Elevated (`#202127`) + Elevated High (`#292B33`), hairline borders (`9%` subtle / `16%` focus), primary alabaster `#F8F8F0`, two-tone secondary `#A3A5AD`, muted `#777B86`.
- **Signature Accents:** **Ember (`#FF6A39`)** reserved for active status dots, live playback/playhead indicators, boost warnings, and focus rings; **Ice Blue (`#38BDF8`)** for progress bars, technical telemetry, and utility links; **Monochrome Primary Pill (`#F8F8F0` bg / `#0A0A0F` fg)** for primary CTAs.
- **Typography:** Two-tone display headers (Line 1 `#F8F8F0`, Line 2 `#A3A5AD`) with tight negative tracking (`-0.03em`), clean readable sans-serif body, and tabular monospace (`tnum`) for timecodes, resolution, bitrate, and frame telemetry.
- **Glass & Motion:** `72%` opacity translucent floating pills (`#17171DB8`) with top specular rim, `--ease-apple` (`cubic-bezier(0.28, 0.11, 0.32, 1)`) and critically damped springs (`100–160 ms` micro press `0.97`, `180–260 ms` transitions, `280–380 ms` sheets, `300–450 ms` major layout shifts), and full `reduce-motion` support.

---

## 3. Phased Execution Plan

| Phase | Scope | Deliverables |
|---|---|---|
| **Phase 1: Audit** | Inspect full Android & Windows repos, capture baseline screenshots, verify baseline builds/tests | `REDESIGN_PLAN.md`, baseline test runs |
| **Phase 2: Design System** | Synthesize GRAVIT × Apple × MX tokens, materials, typography, components, motion | `DESIGN_SYSTEM.md` |
| **Phase 3: Android** | `Theme.kt`, `GravitDesign.kt` (replacing/upgrading `AppleDesign.kt`), `SettingsRepository.kt` (Favorites + Appearance/Storage settings), `LibraryScreen.kt` (Home + Categories + Favorites + Explorer + Settings view), `PlayerScreen.kt` (Floating top bar, centered controls, custom timeline, bottom dock, HUDs, gestures), `PlayerSheets.kt` (Animated 5-band/12-preset Audio, Transcript Subtitles, Queue/Bookmarks, Tools, Properties), `DemoVideoGenerator.kt` / visual polish | Redesigned Android app |
| **Phase 4: Windows** | `ui_kit.rs` (GRAVIT tokens, motion curves, vector icons, pills, cards, switches, tabs), `settings.rs` (Favorites, categories, inspector state), `demo.rs` (GRAVIT Reference Reel), `app.rs` (Home Workspace, Explorer with context menus & drive bar, Desktop Player with centered controls, glass top bar, hover timeline, ambient light, Up Next, collapsible Inspector, clean side drawer) | Redesigned Windows app |
| **Phase 5: Motion** | Audit & tune spring curves, micro-press (`0.97`), staggered reveals, HUD auto-hide, reduced-motion parity | Unified motion system |
| **Phase 6: QA & Build** | `cargo test`, `cargo build --release`, `./gradlew testDebugUnitTest assembleDebug`, capture before/after screenshots on Windows & Android emulator, visual inspection & fixes | `QA_REPORT.md`, `FEATURE_PARITY_REPORT.md`, APK + EXE, screenshots |
