# PlayX Pro (GX Player) — Design System ("Antigravity Aurora × Liquid Glass")

## 1. Visual Philosophy
1. **Achromatic Ink & Antigravity Aurora Chrome:** Interactive controls, icons, chips, switches, and navigation pills use calibrated **achromatic glass, obsidian, and alabaster inks**, paired with the **Antigravity Aurora** gradient (warm golden honey `#FDDFAC`, coral rose `#F6BACE`, soft lavender `#D4D6F4`, and pastel ice-cyan `#AEEEFF`) for progress bars, status accents, and atmospheric depth.
2. **Antigravity Aurora Mesh Gradient Backgrounds:** Zero heavy blue backgrounds — the application backdrop features an airy multi-stop diagonal aurora glow matching the reference canvas:
   - **Light Mode ("Antigravity White Aurora"):** Luminous pure white (`#FFFFFF` / `#FCFCFD`) bloomed diagonally with warm golden honey (`#FDDFAC`), soft apricot (`#FDCCB8`), coral rose (`#F6BACE`), periwinkle lavender (`#D4D6F4`), and pastel ice-cyan (`#AEEEFF`).
   - **Dark Mode ("Obsidian Aurora"):** Deep neutral obsidian (`#09090B` → `#0D0D10`) bloomed with muted warm amber, dusty rose, twilight lavender, and subtle ice-cyan orbs.
3. **Translucent Glass & Specular Depth:** Cards, sidebars, bottom docks, and modals float as **translucent frosted glass** panels (`rgba(22, 22, 26, 0.69)` Dark / `rgba(255, 255, 255, 0.82)` Light) over the living aurora backdrop, separated by crisp vertical specular rim highlights and concentric rounded corners.
4. **Cinema Video Stage:** Full-screen playback keeps a pitch `#000000` frame with smoked frosted HUD glass (`rgba(14, 14, 17, 0.82)`), pure white/silver controls, and fluid spring motion (`respects reduceMotion`).

---

## 2. Shared Color & Glass Tokens

| Token | Light Mode (White) | Dark Mode (Dark) | Role |
| :--- | :--- | :--- | :--- |
| `Background` | `#FCFCFD` + White Aurora | `#09090B` + Obsidian Aurora | App canvas under scrolling glass sheets |
| `Surface` | `rgba(255,255,255,0.82)` | `rgba(22,22,26,0.69)` | Translucent Bento glass cards & panels |
| `SurfaceHover` | `rgba(255,255,255,0.93)` | `rgba(34,34,40,0.83)` | Hover / pressed card elevation |
| `SurfaceRaised` | `#FFFFFF` | `rgba(46,46,54,0.93)` | Active floating segment pill |
| `Glass` | `rgba(255,255,255,0.89)` | `rgba(18,18,22,0.84)` | Navigation bars, floating docks & sheets |
| `GlassClear` | `rgba(14,14,17,0.82)` | `rgba(14,14,17,0.82)` | Video OSD HUD pills over playback |
| `SpecularTop` | `#FFFFFF` | `rgba(255,255,255,0.22)` | Top-edge glass light catch |
| `Border` | `rgba(18,19,24,0.13)` | `rgba(255,255,255,0.19)` | Interactive glass outlines |
| `BorderSubtle` | `rgba(18,19,24,0.07)` | `rgba(255,255,255,0.09)` | Bento hairlines & dividers |
| `TextPrimary` | `#121316` | `#F5F5F7` | Primary titles & active icons |
| `TextSecondary` | `#52555E` | `#A1A1AA` | Subtitles & inactive tab labels |
| `TextMuted` | `#7C808A` | `#71717A` | Timestamps & metadata |
| `PillFill` | `#121316` | `#F5F5F7` | Primary monochrome pill CTA / active badge |
| `PillText` | `#FFFFFF` | `#0B0B0E` | Ink inside primary pill CTA |
| `TrackNeutral` | `rgba(18,19,24,0.09)` | `rgba(255,255,255,0.13)` | Slider & progress bar track |

---

## 3. Glass Surface, Mesh Backdrop & Motion Specs
- **Background Mesh Layer:** Rendered once behind the root window (`paint_apple_mesh_backdrop` on Windows; `GravitMeshBackground` Canvas on Android) using smooth overlapping radial gradients (`Brush.radialGradient` / multi-ring soft painter) so panels above it naturally pick up ambient atmospheric color.
- **Concentric Glass Cards (Double-Bezel Restraint):** Every container uses translucent surface fill + vertical specular stroke + consistent squircle radii (`18.dp–24.dp` cards, `10.dp–12.dp` nested icon tiles & thumbnails, full capsules `999px` for pills/chips/tabs).
- **Springs & Reduced Motion:** Critically damped transitions by default, light spring overshoot only on momentum releases/nav drags, instant snap when `reduceMotion` is enabled.
