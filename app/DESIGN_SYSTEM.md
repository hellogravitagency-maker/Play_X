# PlayX Pro — Design System Specification (`GRAVIT × Apple × MX Player`)

## 1. Visual Philosophy: Strict Monochrome Dual-Theme

Derived from a complete multi-page audit of `https://gravit.agency/` (`/`, `/work`, `/work/*`, `/services`, `/products`, `/about`, `/contact`, `/concepts/*`) fused with Apple Human Interface Guidelines:

1. **Pure Achromatic Palette Only (White & Dark):** Zero chromatic accent colors (no orange, blue, cyan, purple, green, yellow, or red) across interface chrome, icons, folders, sliders, switches, progress bars, or graphs. Visual hierarchy relies exclusively on **luminance contrast, weight, negative space, and hairline separation**.
2. **Apple Minimalism & Spatial Quiet:** Generous breathing room, crisp `1px` structural hairlines, monochrome solid CTA pills, floating pill navigation with instant **Light (White) ↔ Dark** toggle, and uncluttered cards without redundant borders or badges.
3. **MX Player Functional Power Underneath:** Full hardware/software playback, precision `10 s/cm` scrub, perceptual gamma `1.8` brightness, software volume boost to `200%`, 5-band Equalizer, A-B repeat, frame stepping, and multi-format subtitle workspace — presented in calm monochrome surfaces.

---

## 2. Exact Verified Token System (Extracted from `gravit.agency` CSS)

### Light (White) Theme Tokens
| Token | Hex / Value | Usage |
| :--- | :--- | :--- |
| `Background` | `#FFFFFF` | Primary window/screen canvas, active pill inside trays, sheets |
| `Surface` | `#F5F5F7` | Bento containers, segmented trays, search fields, icon tiles |
| `SurfaceHover` | `#EDEDF0` | Hover / pressed neutral state on cards & secondary chips |
| `BorderStrong` | `#D2D2D7` | Primary pill outline, slider track outline, prominent cards |
| `BorderSubtle` | `#E8E8ED` | Hairline dividers (`0.5dp` / `1px`), list separators, quiet cards |
| `TextPrimary` | `#1D1D1F` | Headings, active labels, solid primary CTA pill fill (`#FFFFFF` text) |
| `TextPrimaryHover` | `#000000` | Pressed primary CTA pill & deep display contrast |
| `TextSecondary` | `#6E6E73` | Two-tone headline second half, subtitles, inactive nav items |
| `TextMuted` | `#737378` | Technical monospace readouts, captions, track counts |
| `GlassMaterial` | `#FFFFFFD6` (84%) | Floating pill navbar, bottom dock, floating sheets |
| `Scrim` | `#00000052` (32%) | Modal backdrop & media HUD legibility scrim |

### Dark Theme Tokens
| Token | Hex / Value | Usage |
| :--- | :--- | :--- |
| `Background` | `#000000` | Pure OLED dark canvas, player cinema frame |
| `Surface` | `#161617` | Bento containers, sidebar rail, segmented trays, cards |
| `SurfaceHover` | `#1D1D1F` | Elevated cards, hover rows, inspector surface, sheets |
| `SurfaceElevated` | `#262629` | Active floating pill inside dark tray, switch track OFF |
| `BorderStrong` | `#FFFFFF29` (16%) | Floating chrome rim, active outlines |
| `BorderSubtle` | `#FFFFFF17` (9%) | Hairline dividers, card boundaries, sidebar separator |
| `TextPrimary` | `#F5F5F7` | Headings, solid primary CTA pill fill (`#000000` text) |
| `TextPrimaryHover` | `#FFFFFF` | Hover primary fill, active scrubber & active handles |
| `TextSecondary` | `#A1A1A6` | Two-tone headline second half, metadata, inactive icons |
| `TextMuted` | `#8E8E93` | Monospace telemetry, timestamps, section headers |
| `GlassMaterial` | `#161617D6` (84%) | Floating pill navbar, bottom dock, floating inspector |
| `Scrim` | `#0000008F` (56%) | Modal overlay & video HUD edge scrims |

*(Note: Full-screen Video Player canvas remains pure `#000000` across both themes for true cinema contrast while chrome cleanly adapts.)*

---

## 3. Typography & Proportions

- **Display / Editorial Headers (`GravitTwoToneTitle`):** Large tight-tracked sans (`-0.04em` display, `-0.02em` section), pairing `TextPrimary` bold lead phrase with `TextSecondary` second phrase (`"Cinema Library. Curated & indexed."`).
- **Interface Text:** Clean geometric sans (`SF Pro Text` / `Inter` / `Segoe UI Variable` / Android `SansSerif`), regular & medium weights with generous `1.38–1.5` line-height.
- **Technical Metadata:** Monospace (`SF Mono` / monospace) at `11–12.5pt` tabular numerals for timestamps (`00:00`), resolution (`1280×720`), frame step, dB gains, and sync offsets.

---

## 4. Component Grammar

- **Floating Pill Header:** Full-capsule outer pill (`999px` radius) with `GlassMaterial` fill, `1px` `BorderSubtle` outline, wordmark on left, segmented pill-in-pill workspace tabs centered (on wide viewports), and Sun/Moon **Theme Switcher (`White` ↔ `Dark`)** + compact actions on right.
- **Monochrome Pill Buttons:**
  - *Primary:* Solid `TextPrimary` fill (`#1D1D1F` Light / `#F5F5F7` Dark), inverse ink text (`#FFFFFF` Light / `#000000` Dark), `0.97` press scale.
  - *Secondary:* `Surface` or transparent fill with `1px` `BorderStrong` hairline.
- **Monochrome Controls (Switches, Sliders, Equalizer, Progress):**
  - *Switches:* Pill track using `TextPrimary` (ON) / neutral gray (OFF) with high-contrast circular thumb.
  - *Sliders:* Rounded capsule track (`BorderSubtle` / muted track) with solid `TextPrimary` fill and clean circular/capsule thumb.
  - *Progress & Capacity Bars:* Minimal `3–4px` track with solid `TextPrimary` fill — zero colored bars.
- **Motion Physics:** Critically damped / low-bounce springs (`100–160ms` micro press, `180–260ms` UI transitions, `280–380ms` sheets), instant `snap()` / zero interpolation when **Reduce Motion** is enabled.
