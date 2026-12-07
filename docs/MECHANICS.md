# Mechanics sheet — MX Player 3.6.1 (`com.mxtech.videoplayer.ad`) → PlayX

Target: `P:\Craft\Play-x\orginal\MX Player.apk` / `MX Player.apk` (SHA-256 `83ef6ef6ce77a758d53ee3e0c62a95bb7496875683c7529b692e440f683e86e0`).

**How this was decompiled.** The APK contains **no native libraries** (0 `.so` files; checked by listing the ZIP). All player logic is Dalvik bytecode in `classes*.dex`, so native Ghidra/native tools (`search_strings` / `native_function_pseudocode`) refuse the APK archive ("target_unsupported: Ghidra v1 imports executable targets, not archive targets"). Both DEX bytecode inspection (`android_method_show`) and JADX Java decompilation via `rea` (`inspect_android_package`, `search_android_classes`, `inspect_android_class`, `inspect_android_method`, `jadx-headless-mcp 0.7.1`) were used to verify every formula and constant below. "Address" = `Class.method` (Java) + DEX bytecode offset.

Values marked **run time** are read from the phone while MX runs; the desktop build uses the stated stand-in.

## 1. Gesture switches
| Rule | Value | Address |
|---|---|---|
| Default `gestures` bitmask | `0x33f9` = 13305 (bits 1,8,16,32,64,128,256,512,4096,8192) | `lhh.p(Z)I +0x0006` |
| Bits | 1 zoom, 2 pan, 4 zoom+pan, 8 seek, 16 volume, 32 brightness, 64 double-tap play, 128 subtitle scroll, 256 subtitle zoom, 512 subtitle move, 1024 double-tap zoom, 2048 speed, 4096 double-tap seek, 8192 long-press fast | tested in `ActivityScreen.P5` |
| Bits that make a tap wait for a second tap | `0x1440` (64 \| 1024 \| 4096); none on → a tap toggles the controls at once | `P5 +0x0902` |

## 2. Direction and distances
| Rule | Value | Address |
|---|---|---|
| Direction sectors (atan2(dy,dx)) | right ±30° (0x3fe0c152382d7365), down 60–120° (0x3ff0…/0x4000c152382d7365), up −120…−60°, left beyond ±150° (0x4004f1a6c638d03f); diagonals ignored | `ActivityScreen.r5(FFFFD)I` |
| Touch slop | `densityDpi × 0.11811` (0x3fbe3c7a03d21c98) = **0.3 cm** | `r26.i +0x0046` |
| Desktop conversion | 1 cm = 96/2.54 points; 1 point ≈ 1 dp | — |

## 3. Seek drag (mode 1)
| Rule | Value | Address |
|---|---|---|
| `drag_seek_speed` default | 10.0 (0x41200000) × 100000 (0x47c35000) → Q | `ActivityScreen.onCreate +0x0130..0x013e` |
| Formula | `pos = start + dx / (densityDpi × 39.3701) × Q` (0x4043af5f6fd21ff3) = **10 s per cm**, clamped to `[0, duration − 1]` | `P5 +0x047a..0x04ab` |
| Applied | **live while dragging** (`d8`) | `P5 +0x04ae` |
| Desktop | live seek every frame for the demo; real files restart FFmpeg at most every 150 ms (estimated throttle), exact seek on release | `app.rs handle_canvas_input` |

## 4. Volume / brightness drag (mode 2)
| Rule | Value | Address |
|---|---|---|
| Formula | `value = start + (dy_up / density) × max × 0.004` (0x3b83126f) → full range in 250 dp | `P5 +0x043a..0x045b` |
| Which control | both bits on: x < width/2 brightness, else volume; **only one on: it takes the whole screen** | `P5 +0x057e..0x05be` |
| Volume bar max | `L.n × 2` (upper half = software boost to 200 %), `100 / L.n` % per step (0x42c80000); crossing `L.n` from below clamps at 100 % and shows the boost hint once | `SoundBar.onFinishInflate`, `SoundBar.setValue(II)V` |
| `L.n` (system music steps) | **run time**; stand-in 15 (Android default) | — |
| Brightness bar max | `0x64` = **100 steps** | `BrightnessBar.onFinishInflate +0x0005` |
| Brightness curve | `table[i] = i^1.8 × (1 − min) / max^1.8 + min` (0x3ffccccccccccccd) | `BrightnessBar.i(I)V` |
| Minimum brightness | device value (`config_screenBrightnessSettingMinimumFloat` / `Minimum` / `Dim`); **0.05** (`0.05d` fallback) when unreadable | `com.mxtech.app.Apps.f()D` |
| Desktop | brightness = dark overlay over the picture | — |

## 5. Speed drag (mode 3, two fingers → right mouse button)
| Rule | Value | Address |
|---|---|---|
| Formula | `speed = clamp(start + (int)((dy_up / density) × 0.004 × 30) × 0.05)` (0x41f00000, 0x3fa999999999999a) | `P5 +0x03f5..0x0415` |
| Clamp | 0.25 (0x3fd0…) … 4.0 (0x4010…) | `yhi.b(D)D` |
| Default | off (bit 2048 not in 13305) | `lhh.p` |

## 6. Zoom
| Rule | Value | Address |
|---|---|---|
| Zoom clamp | 0.5 (0x3f000000) … 4.0 (0x40800000), snaps to 1.0 inside 0.995–1.005 (0x3f7eb852 / 0x3f80a3d7) | `lhh.a(F)F` |
| Double-tap zoom | bit 1024 **wins over the zones**: if zoomed → reset; else picture × 2 with offset `−2 × (tap − centre)`, clamped so edges stay on screen | `P5 +0x0915..0x09b1` |
| Desktop | Ctrl + scroll (pinch), Shift/middle drag (pan) | — |

## 7. Taps
| Rule | Value | Address |
|---|---|---|
| Double-tap window | `H3 + 0x12c` = **300 ms** after the first tap; H3 only moves on a fresh single tap, so every extra tap within 300 ms repeats the action | `P5 +0x090c..0x0913` |
| Zones | play+seek on: x < w/3 rewind, x > 2w/3 forward, else play/pause; seek only: halves; play only: whole screen | `hd6.a(III)I` |
| Seek per tap | `min(pos + E0, duration)`; `E0 = navi_move_interval × 1000`, default **10** (0xa) | `TapSeekLayout.c`, `lhh$a.y6 +0x0895..0x08a3` |
| Badge | adds `E0/1000` s per tap, shown as "Ns", hides after 0x3e8 = **1000 ms** | `TapSeekLayout.e` |

## 8. Long press
| Rule | Value | Address |
|---|---|---|
| Needs | bit 8192, one finger, playback running | `P5 +0x0acb..0x0af0` |
| Delay | `ViewConfiguration.getLongPressTimeout()` — **run time**; stand-in 400 ms | `P5 +0x0afb` |
| Speed & horizontal stepping | `player_fast_speed` default **2.0**, restored on release; sliding horizontally steps `[0.25, 0.5, 1.0, 1.5, 2.0, 2.5, 3.0, 4.0]` with 50 ms vibration | `lhh$a.y6 +0x0814..0x081c`, `l3f.<init>` / `l3f.b` / `l3f.e` |

## 9. Subtitles
| Rule | Value | Address |
|---|---|---|
| Subtitle scroll | sideways drag that **starts at/below the subtitle view** (bit 128); on release dx ≥ `SubView.x` → previous line, dx ≤ −`SubView.x` → next line | `P5 +0x051d..0x053c`, `+0x0872..0x089d` |
| `SubView.x` | `densityDpi × 0.23622` (0x3fce3c7a03d21c98) = **0.6 cm** | `SubView.<clinit>` |
| Subtitle move | press **on subtitle text** (bit 512) highlights it `0x60dddddd`, vertical drag moves it: `padding = start + dy/density`, clamped `[0, lhh.A]` | `P5 +0x0a7c..0x0ac7`, `+0x0381..0x03b7` |
| `lhh.A` (max padding) | **run time**; stand-in 80 % of the picture height | — |
| Pinch on subtitles | text size clamped **16 sp (0x41800000) … 60 sp (0x42700000)**; saved as `subtitle_text_size.2` | `P5 +0x0203..0x0217`, `+0x0835` |
| `subtitle_scale` default | 1.0 (0x3f800000) | `lhh$a.y6 +0x092f..0x0937` |
| Style formulas | text size `progress + 16`; border `progress × 0.01 + 0.05`; scale `progress/100 × 5 + 0.5`; alignment 1/3/5 | `xbo.a`, `pbo.a` |
| Desktop | Alt + scroll = subtitle pinch; Q/W and sheet buttons = line scroll | — |

## 10. Interface
| Rule | Value | Address |
|---|---|---|
| Auto-hide table | `i ≤ 8: i×500+1000`; `9–13: (i−8)×1000+5000`; else `(i−13)×5000+10000` (0x1f4, 0x3e8, 0x1388, 0x2710) | `uao.c(I)I` |
| Default | index 2 → 2000 ms | `uao.<init>` |

## 11. Audio effects, lock, sleep timer, and subtitles
| Rule | Value | Address |
|---|---|---|
| Audio effects panel | 10 stock EQ presets + `Custom`, `BassBoost` (0–1000), `Virtualizer` (0–1000), `PresetReverb` (`0..6`: None / Small / Medium / Large Room / Medium / Large Hall / Plate) | `nao.onViewCreated`, `nao.m7`, `sbf`, `kao` |
| Stereo mode | `0` Stereo, `1` Mono, `2` Reverse stereo (swap L/R), `99` Auto-reverse | `ActivityScreen.j3`, `lhh$a` (`stereo_mode`) |
| Lock targets | bit `1` touch lock, bit `2` rotation lock | `hn.a`, `pcf.onViewCreated` (`lock_target`) |
| Sleep timer | Includes `finish_last_media`: waits until current media ends before pausing | `cyl.<init>` |
| Subtitle parsers | 13 extensions (`srt`, `ssa`, `ass`, `sub`, `smi`, `txt`, `idx`, `mpl`, `vtt`, `psb`, `sami`, `pjs`, `sup`); SRT, VTT, ASS/SSA, MicroDVD, SAMI, MPL2, SubViewer 2.0, TMPlayer | `SubtitleFactory.<clinit>` |
| Quick shortcuts | 19 items (`nightmode`, `shuffle`, `loop`, `mute`, `timer`, `abRepeat`, `equalizer`, `speed`, `pip`, `background`, `rotate`, `expand`, `placeholder`, `num`, `editScreen`, `screenshot`, `mirror`, `flip`, `audioEffect`), gated by `shortcuts_enabled` | `dol.<clinit>`, `ActivityScreen.j3` |
| Floating sync & speed bars | Subtitle speed step `±0.001` (`±0.1%`); Subtitle sync step `±100 ms`; Audio sync step `±10 ms`; A-B repeat `B1(A, B)` | `oqm.onClick`, `d7k.onCheckedChanged` |
| Zoom & aspect presets | Fit Inside, Stretch, Crop, `100%`, plus 50% steps (`150%`, `200%`, ...) and Custom Ratio (`aspect_ratios_landscape`/`portrait`) | `jrq.m()`, `h71.<init>` |
| Properties, bookmarks & stream history | Container/stream metadata dialog, cue transcript jump panel, video toggle (audio-only mode), recent stream URLs + custom `http_user_agent` | `yte`, `ActivityScreen.j3`, `lhh$a.y6` |

## 12. Split APK & runtime notes
| Item | Status |
|---|---|
| Native audio engine (`FFEqualizer`) | all 13 band methods are `native`; native `.so` ships in a separate split APK → PlayX desktop uses 5-band FFmpeg equalizer (`60/230/910/3600/14000 Hz`, ±15 dB) and Android uses `Equalizer` / `BassBoost` / `Virtualizer` / `PresetReverb` APIs |
| Decoder default (desktop) | software: measured 1.39 s vs 2.79 s (D3D11VA) for 60 frames of an 8K HEVC file on this PC |
