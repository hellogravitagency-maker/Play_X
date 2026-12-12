# PlayX Pro (GX Player) — Phase 8 Roadmap & Feature Organization

Following the completion of Phase 7 (Chapters, Smart Playlists, Glance Widget, E2EE Resume Sync, Network Shares, Private Vault, Transcript Index, HDR Passthrough, Offline Whisper Subtitles, Chromecast, and Android TV Leanback), Phase 8 expands **GX Player** into a complete media management, discovery, and link-acquisition suite across **Windows Desktop (Rust + egui)** and **Android (Kotlin + Jetpack Compose)** while preserving the **Antigravity Aurora × Liquid Glass** design system.

---

## Phase 8 Breakdown

### Phase 8-1: Recycle Bin (Soft Delete, Recovery & Auto-Purge)
- **Goal:** Protect user media from accidental permanent deletion with an in-app Recycle Bin on both Windows and Android.
- **Core Capabilities:**
  - Soft-delete videos (or whole folders) into a managed `RecycleBin` vault (`%LOCALAPPDATA%/PlayX/RecycleBin` on Windows; `<filesDir>/recycle_bin` with `.nomedia` on Android) with `index.json` metadata (original path, title, size, duration, deletion timestamp, item kind).
  - **Restore** back to the original folder (re-creating parent folder if needed and handling filename collisions safely).
  - **Delete Forever** (individual item) and **Empty Recycle Bin** (all items).
  - **Auto-Purge Retention** (configurable, default 30 days; can be disabled or toggled in Settings).
  - **UI:** Dedicated `Recycle Bin` tab in Windows Sidebar Rail (with item count badge) + Actions menu + video context menu `"Move to Recycle Bin"`, and `RecycleBinSheet` on Android with SnackBar undo & Settings toggle.

### Phase 8-2: Folder Selection & Contextual Options Bar
- **Goal:** Multi-select folders (and videos) and apply bulk actions cleanly with a floating Liquid Glass action bar.
- **Core Capabilities:**
  - Enter Selection Mode via **Select** button, **Right-Click → Select**, or **Long-Press** (Android) on any folder card/row or video item.
  - Checkmark selection badges, highlighted glass stroke, selection counter, **Select All**, and **Clear**.
  - **Contextual Action Options when Folder(s) are Selected:**
    - **Play All** — Queue every video across the selected folder(s) and start playback.
    - **Hide / Unhide (`.nomedia`)** — Toggle `.nomedia` marker (and Windows hidden attribute / folder exclusion) on selected folders.
    - **Move to Private Vault** — Encrypt & lock selected folder media behind Windows Hello / Android Biometrics.
    - **Move to Recycle Bin** — Soft-delete selected folder media into the Recycle Bin.
    - **Exclude from Library** — Hide selected folder(s) from the GX Player library index without deleting files on disk.
    - **Properties** — View aggregate folder count, total video count, combined disk size, and full path(s).

### Phase 8-3: Video Playlist Link Detection & Download Option
- **Goal:** Automatically detect playlist URLs and multi-quality manifests when pasting or opening links, letting users browse, queue, or download entries.
- **Core Capabilities:**
  - **Playlist & Manifest Detector:**
    - `.m3u` / `.m3u8` (IPTV channel playlists with `#EXTINF` titles, HLS master playlists with `#EXT-X-STREAM-INF` quality variants, and media segment lists).
    - `.mpd` (MPEG-DASH AdaptationSets & Representations).
    - `.pls` & `.xspf` playlist files.
    - Platform playlist URLs (`youtube.com/playlist?list=...`, `&list=`, Vimeo albums/showcases, etc.) parsed via `yt-dlp --flat-playlist -J` (desktop) or HTML/JSON metadata parser.
  - **Playlist Preview Dialog / Sheet:** Shows detected entry list with item titles, durations, quality tags, checkboxes, **Select All**, **Play Queue**, and **Download Selected**.
  - **In-Stream Download Option:** Direct **Download** action in the Network Stream dialog and inside the Player HUD / Inspector for active network URLs.

### Phase 8-4: Hidden Media Explorer & Status Savers
- **Goal:** Surface hidden media (`.nomedia` / dot-folders / OS-hidden files) cleanly and provide a 1-tap Status Saver for WhatsApp / WhatsApp Business / synced status folders.
- **Core Capabilities:**
  - **Hidden Media Scanner:**
    - Discovers `.nomedia` directories, `.dot` folders, and OS-hidden video folders across device storage without turning on global clutter.
    - Per-folder & per-item actions: **Play**, **Unhide** (removes `.nomedia` / hidden flag), **Move to Private Vault**, **Move to Recycle Bin**.
  - **Status Saver:**
    - **Android:** Auto-discovers `WhatsApp/Media/.Statuses`, `Android/media/com.whatsapp/WhatsApp/Media/.Statuses`, `WhatsApp Business/Media/.Statuses`, `Android/media/com.whatsapp.w4b/...`, plus a 1-tap **Grant Status Folder Access** SAF (`ACTION_OPEN_DOCUMENT_TREE`) picker with persisted URI permissions for Android 11+.
    - **Windows:** Auto-discovers WhatsApp Desktop / UWP LocalState status caches, `.Statuses` folders on drives/synced folders, and user-pinned Status directories.
    - Grid preview for both **Video & Image Statuses** with **1-tap Save**, **Batch Save Selected**, **Play**, and **Share**.

### Phase 8-5: Universal Link-Based Video Downloader (Instagram, Pinterest, Any Link)
- **Goal:** Download videos from any pasted or shared link — including **Instagram**, **Pinterest**, **YouTube**, **TikTok**, **X/Twitter**, **Facebook**, **Reddit**, **Vimeo**, **HLS/DASH**, and direct/generic web pages.
- **Core Capabilities:**
  - **Platform Classifier:** Identifies platform badge & extraction strategy from URL (`Instagram`, `Pinterest`, `YouTube`, `TikTok`, `X`, `Facebook`, `Reddit`, `Vimeo`, `HLS`, `DASH`, `Direct`, `Web`).
  - **Multi-Strategy Extractor & Downloader:**
    1. **Direct HTTP Stream Downloader:** Streaming download with `Content-Length` progress, speed, ETA, cancel/retry, and collision-safe filenames.
    2. **HLS / DASH Remuxer:** Desktop uses `ffmpeg` (`-c copy -bsf:a aac_adtstoasc -progress pipe:1`); Android uses native `.m3u8` variant + segment downloader.
    3. **Social & Web Video Extractors:**
       - **Windows:** `yt-dlp` integration (`-J` format/metadata inspection + `--newline --progress` live progress + FFmpeg merge) with native Rust `ureq` OpenGraph/JSON fallback for **Pinterest** (`v.pinimg.com` / `video_list` / `og:video`), **Instagram** (`og:video` / embed metadata), and generic `<video>` / JSON-LD `contentUrl` pages.
       - **Android:** Native Kotlin extractors for **Pinterest** (`pin.it` redirect + `v.pinimg.com` MP4/HLS), **Instagram** (Reels/Posts `og:video` / `video_url` JSON + embed fallback), **TikTok / X / Reddit / Generic Web** (`og:video`, `twitter:player:stream`, `<video>`, JSON-LD), plus Android **Share-to-GX-Player** (`ACTION_SEND` `text/plain`) intent receiver so sharing a link from any app opens the Downloader ready to fetch!
  - **Download Manager UI:** Dedicated `Downloader` tab on Windows Sidebar Rail and `LinkDownloaderSheet` / quick action on Android with Clipboard link auto-detect, Format/Quality selector, Live Progress Queue, and **Play / Reveal / Move to Private / Recycle Bin** on completion.
