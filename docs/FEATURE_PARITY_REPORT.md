# PlayX Pro — Cross-Platform Feature Parity Report

**Architecture:** Independent native UIs backed by shared **Apple Liquid Glass & Atmospheric Mesh Gradient** tokens (`DESIGN_SYSTEM.md`) and shared MX Player gesture physics (`MECHANICS.md`, `mechanics.json`).

---

## 1. Design System & Motion Parity

| Capability | Android (`Theme.kt`, `AppleDesign.kt`) | Windows (`ui_kit.rs`, `app.rs`) | Status |
| :--- | :--- | :--- | :--- |
| **Apple Mesh & Glass Dual Themes** | `GravitLightPalette` (`#F5F7FC` Air Mesh + Frosted White Glass) & `GravitDarkPalette` (`#05060A` Studio Mesh + Smoked Glass) with `AppThemeMode` | `paint_apple_mesh_backdrop` + translucent `k::card()`, `k::glass()`, specular rim strokes driven by `ThemeMode` | Parity |
| **Achromatic Foreground Discipline** | Zero chromatic UI clutter; pure monochrome silver/obsidian controls, `GravitMonochromeSwitch`, frosted sliders, subtle glass icon wells | Pure monochrome silver/obsidian controls, glass icon tiles, silver/white progress bars, `Reference Studio Reel` (`demo.rs`), and `cinema_*` player HUD | Parity |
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
| **Continue Watching Carousel** | Horizontal resume strip & Hero Spotlight with monochrome progress bar over frosted glass | Continue Watching strip & Featured Spotlight with monochrome progress bar over translucent glass | Parity |
| **Favorites & Pinning** | Star toggle on cards (`favoriteUris` persisted in `SettingsRepository`) | Star toggle on grid/list cards + context menu (`favorites` persisted in `settings.json`) | Parity |
| **Grid / List View & Sorting** | Grid & list layouts, sort by Name/Date/Size/Duration + direction toggle | Grid & list layouts, sort by Name/Date/Size/Duration + direction toggle | Parity |
| **Storage / Folder Explorer** | Multi-volume browser + breadcrumb hierarchy | Drive capacity overview + Explorer breadcrumbs + context menus + drag-and-drop overlay | Parity |

---

## 3. Video Player & Desktop/Mobile Ergonomics

| Feature | Android (`PlayerScreen.kt`, `PlayerActivity.kt`) | Windows (`app.rs`, `inspector_ui.rs`) | Status |
| :--- | :--- | :--- | :--- |
| **Playback Engine** | Media3 ExoPlayer (HW/SW decoder cycling) | FFmpeg decoder + `rodio` audio output (HW/SW toggle) | Parity |
| **Timeline & Markers** | `GravitCapsuleScrubber` with crisp white fill, translucent A-B segment & silver bookmark pins | Timeline scrubber with crisp white fill, silver A-B range & bookmark pins | Parity |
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
| **5-Band Equalizer + Graph** | Hardware `Equalizer` DSP, 12 presets, monochrome harmonic frequency curve over glass | FFmpeg `equalizer` filtergraph, 12 presets, monochrome 5-band curve + vertical sliders | Parity |
| **Audio Enhancement** | Bass Boost, Virtualizer, 7 Reverbs, `LoudnessEnhancer` (to 200%), Night Mode, Stereo mode | Bass Boost, Night Mode compression, Dialogue Presence Boost, Spatial Soundstage, Boost (to 200%) | Parity |
| **Subtitle Workspace** | Tabbed sheet (`Transcript`, `Sync & Tracks`, `Typography`), 13 formats, achromatic ink swatches | Subtitles Inspector tab with track switcher, cue jumper, delay/scale, achromatic ink swatches & Transcript list | Parity |

---

## 6. Phase 8 — Media Management, Discovery & Link Downloader

| Feature | Android (`LibraryScreen.kt`, `download/`, `data/`) | Windows (`home_ui.rs`, `recycle_bin.rs`, `link_downloader.rs`, `hidden_status.rs`) | Status |
| :--- | :--- | :--- | :--- |
| **Recycle Bin** | `RecycleBinRepository` (`gx_recycle_bin` + `.nomedia`) + `RecycleBinSheet` (Restore, Delete Forever, Empty Bin, 30-day auto-purge) | `recycle_bin.rs` + `HomeViewTab::RecycleBin` (Restore with collision safety, Delete Forever, Empty Bin, 30-day auto-purge) | Parity |
| **Folder Selection & Contextual Options** | Long-press / `Select` mode on folders + `FolderSelectionActionDock` (Play, Hide/`.nomedia`, Private, Recycle, Exclude, Properties) | `Select` toggle + folder right-click context menu + `selection_action_bar` (Play, Hide/`.nomedia`, Private, Recycle, Exclude, Properties) | Parity |
| **Playlist Link Detect & Download** | `PlaylistLinkDetector` (M3U/M3U8/MPD/PLS/XSPF + platform playlists) + `LinkDownloaderSheet` + in-player Stream Download | `link_downloader.rs` (`parse_m3u_or_hls`, `parse_mpd_variants`, `parse_pls`, `parse_xspf`, `yt-dlp --flat-playlist`) + `inspector_ui.rs` Download | Parity |
| **Hidden Media & Status Saver** | `StatusSaverRepository` (`.nomedia`/dot-folder scanner + WhatsApp `.Statuses` + Android 11+ SAF tree grant) + `StatusSaverSheet` | `hidden_status.rs` (`.nomedia`/dot/OS-hidden scanner + WhatsApp Desktop & `.Statuses` discovery + 1-click Save & Unhide) | Parity |
| **Universal Link Video Downloader** | `LinkDownloadManager` + `ACTION_SEND` Share-to-GX-Player (Instagram, Pinterest, YouTube, TikTok, X, HLS, Direct, Web) | `link_downloader.rs` (`yt-dlp` + `ffmpeg` HLS/DASH + native Rust Pinterest/Instagram/OG extractor) + `HomeViewTab::Downloader` | Parity |
