# Privacy Policy — GX Player

**Effective Date:** December 15, 2026  
**Publisher & Data Controller:** Gravit  

Gravit built **GX Player** with an offline-first, zero-telemetry architecture. This Privacy Policy explains what information GX Player accesses on your device, when network requests occur, and how your data is protected.

---

## 1. Zero Analytics & Offline-First Principle
- GX Player **does not** include third-party advertising SDKs, behavioral analytics, crash-tracking beacons, or cross-app identifiers.
- Local video playback, library indexing, playlists, subtitles, bookmarks, audio DSP/EQ, Private Vault, and Recycle Bin work **100% offline** without transmitting usage history or media filenames to Gravit.

## 2. Information Stored Locally on Your Device
GX Player stores application settings and convenience caches locally on your device only:
- Playback preferences, recent resume timestamps, bookmarks, A-B loop state, EQ presets, and recent stream URLs (`settings.json` on Windows; app private storage / DataStore on Android).
- Indexed video thumbnails and optional offline subtitle transcripts (`transcript_index.json`).
- Private Vault entries and thumbnails, encrypted locally using **Windows DPAPI** on Windows and **Android Keystore / BiometricPrompt** on Android.
- Local cryptographic identity keys for GX Jam (stored locally in `%APPDATA%/PlayX/` on Windows or Android Keystore + SQLCipher `friends.db` on Android).
- You may clear recent streams, caches, or uninstall GX Player at any time to remove local app-managed files.

## 3. GX Jam (Watch Together) & E2EE Data Handling
When you choose to start or join a GX Jam room or add mutual friends:
- **End-to-End Encryption:** Session commands, playback state, file hashes, display names, shared subtitle payloads, reactions, and chat messages are encrypted end-to-end (`SPAKE2`, `Noise KK`, `XChaCha20-Poly1305` AEAD via `gx_crypto`). Neither Supabase nor any relay server can decrypt session payloads.
- **Minimal Ephemeral Signaling:** Optional room allocation (`jam_nameplates`), participant joins, sealed friend invite envelopes (`invites`), and WebRTC ICE signaling travel via configured Supabase Edge Functions and Realtime channels. Nameplates expire automatically after **10 minutes** and sealed invites expire after **5 minutes** (`pg_cron` purge).
- **IP Address & Relay Options ("Hide My IP"):** Standard WebRTC peer-to-peer or LAN connections expose IP addresses between peers at the transport layer as required for direct routing. Enabling **Hide My IP** (`Relay Only`) forces WebRTC `RELAY` mode via TURN servers and strips local/host/reflexive ICE candidates so peers do not see your direct IP address.
- **File Privacy:** Media matching sends bounded SHA-256 content fingerprints, not raw file paths or unrelated device directories.
- **Ephemeral Guest Stream Cache:** On Android, guest-streamed segments (`gxstream://`) are cached in an in-session AES-encrypted cache purged on session exit and service startup.

## 4. Network Streams, Network Shares, Link Downloader & Whisper AI
- **Direct User-Initiated Connections:** When you open a network stream URL, inspect or download a link via Universal Link Downloader, or connect to an SMB/WebDAV/DLNA server on your network, GX Player connects directly to that target server or URL using your configured User-Agent (`GXPlayer/<version>` by default). Your IP address and request headers are visible to the target server you contact.
- **Offline Whisper Subtitles:** Downloading an optional Whisper model fetches model weights only upon your request. Audio transcription and subtitle generation run locally on your device without uploading audio or video to external servers.

## 5. Software Updates & Push Notifications
- **OTA Update Checks:** When checking for updates, GX Player requests signed release metadata (`version.json` and `version.json.sig`) from allowlisted mirrors (`raw.githubusercontent.com`, `cdn.jsdelivr.net`) and release binaries from GitHub Releases (`github.com/hellogravitagency-maker/Play_X`).
- **Push Invites (Android Optional):** If Firebase Cloud Messaging (`google-services.json`) is configured in a release build, data-only push notifications carry opaque invite identifiers (`type = gx_jam_invite`, `inviteId`); invite details remain inside the end-to-end sealed cryptographic envelope.

## 6. Device Permissions Rationale
GX Player requests permissions strictly for explicit user features:
- **Storage / Media Read & Write:** Browse folders, index videos, open subtitle files, save downloaded clips/statuses, and manage Private Vault / Recycle Bin items.
- **Biometric / Device Credential:** Gate access to the Private Vault on supported devices.
- **Network / Wi-Fi / Local Network:** Stream URLs, connect to SMB/WebDAV/DLNA shares, cast via Chromecast/DLNA, and run GX Jam sessions.
- **Notifications & Foreground Playback (Android):** Display media playback controls, download progress, and optional Jam invites.

## 7. Children's Privacy & Policy Updates
- GX Player is not directed to children under 13 (or the minimum digital consent age in your jurisdiction) and does not knowingly collect personal information from children.
- Updates to this Privacy Policy will be published alongside new GX Player releases in the project repository and in-app **About & Legal** settings.

## 8. Contact
For privacy questions, data concerns, or copyright inquiries, contact **Gravit** via the official GX Player repository (`https://github.com/hellogravitagency-maker/Play_X`).
