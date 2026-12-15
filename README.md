# GX Player

GX Player (formerly PlayX) — cross-platform Android (Jetpack Compose + Media3) and Windows Desktop (Rust + egui) cinema media player.

## Project Structure

```text
Play-x/
├── app/
│   ├── app/                  # Android app module (Kotlin + Jetpack Compose + Media3)
│   ├── src/                  # Windows desktop player (Rust + eframe/egui + FFmpeg/rodio)
│   ├── crates/gx_crypto/     # Shared Rust E2EE crypto crate (SPAKE2, Noise KK, XChaCha20-Poly1305)
│   ├── backend/supabase/     # Supabase migrations & 7 Edge Functions for GX Jam
│   ├── bridge/               # Local APK Wi-Fi/USB push server (bridge_server.py, playx-bridge.ps1)
│   ├── assets/               # Shared logos & icons
│   └── dist/                 # Latest staged distribution artifacts (GX-Player.apk, GX-Player.exe, version.json)
├── docs/                     # Architecture, design system, mechanics, feature parity & security specs
├── .github/workflows/        # CI/CD release pipeline (android-release.yml)
├── AGENTS.md                 # Workspace build & verification rules
├── version.json              # OTA release manifest
├── send-update.ps1           # Shortcut to push Android APK via app/bridge/playx-bridge.ps1
└── sync-github.ps1           # Git auto-commit/push contribution helper
```

## Quick Build

### Android (`GX-Player.apk`)
```powershell
cd app
.\gradlew.bat testDebugUnitTest assembleRelease
```

### Over-The-Air (OTA) Updates
OTA updates are checked from `version.json` and GitHub Releases (`hellogravitagency-maker/Play_X`), automated by `.github/workflows/android-release.yml`.

### Windows Desktop (`GX-Player.exe`)
```powershell
cd app
cargo test
cargo build --release --bin GX-Player
```

## GX Jam Setup (Optional E2EE Watch-Together)
GX Player works 100% offline without any server keys. To enable GX Jam peer discovery, TURN relay, and encrypted friend push invites:

### 1. Rust & Android NDK Toolchain (`app/crates/gx_crypto`)
1. Install Rust (`rustup`), Android NDK (via Android Studio SDK Manager), and `cargo-ndk`:
   ```powershell
   rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
   cargo install cargo-ndk
   ```
2. Verify native crypto tests locally:
   ```powershell
   cd app
   cargo test -p gx_crypto
   ```
3. Gradle's `buildGxCryptoNative` and `generateGxCryptoBindings` tasks build `.so` libraries and UniFFI Kotlin bindings automatically before `:app:compileDebugKotlin` / `:app:compileReleaseKotlin`.

### 2. Supabase Project & Edge Functions (`app/backend/supabase`)
1. Link your Supabase project (`app/backend/supabase`) and enable Anonymous Auth in Supabase Authentication settings.
2. Apply database migrations (`0001_gx_jam.sql`, `0002_fix_realtime_rls.sql`):
   ```powershell
   cd app\backend\supabase
   npx supabase db push
   ```
3. Deploy all 7 Edge Functions (`allocate-nameplate`, `join-nameplate`, `report-failure`, `register-mailbox`, `send-invite`, `fetch-invite`, `turn-credentials`):
   ```powershell
   npx supabase functions deploy
   ```
4. Add your project credentials in `app/local.properties` (git-ignored):
   ```properties
   SUPABASE_URL=https://<your-project>.supabase.co
   SUPABASE_ANON_KEY=<your-anon-key>
   ```

### 3. TURN Relay Credentials
Set Supabase Edge Function secrets for `turn-credentials`:
- **Cloudflare Calls TURN** (recommended): `TURN_KEY_ID` and `TURN_API_TOKEN`
- Or **Metered TURN**: `METERED_APP_NAME` and `METERED_SECRET_KEY`

### 4. Firebase Cloud Messaging (Friend Invites)
1. Download `google-services.json` from Firebase Console (package name `com.playx.player`) and place it at `app/app/google-services.json`.
2. Set the `FCM_SERVICE_ACCOUNT_JSON` Supabase Edge Function secret so `send-invite` dispatches data-only pushes (only `type = gx_jam_invite` and opaque `inviteId`; invite details stay inside the sealed X25519 + Ed25519 envelope).

### Auto-Sync Contributions to GitHub
Every local commit on `main` pushes automatically via `.git/hooks/post-commit`, or run:
```powershell
# Commit and push current changes (add -PerFile to commit each changed file individually)
powershell -ExecutionPolicy Bypass -File .\sync-github.ps1 -Once

# Or watch continuously and auto-push every edit
powershell -ExecutionPolicy Bypass -File .\sync-github.ps1 -Watch -PerFile
```

## Copyright, Terms & Policies

Copyright © 2026 **Gravit**. All rights reserved.

- [License & Copyright Notice](LICENSE)
- [Terms and Conditions](TERMS_AND_CONDITIONS.md)
- [Privacy Policy](PRIVACY_POLICY.md)
- [Third-Party Open-Source Notices](NOTICE)
