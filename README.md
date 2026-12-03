# GX Player

GX Player (formerly PlayX) — cross-platform Android (Jetpack Compose + Media3) and Windows Desktop (Rust + egui) cinema media player.

## Quick Build

### Android (`playx.apk`)
```powershell
cd app
.\gradlew.bat testDebugUnitTest assembleRelease
```

### Mobile Update Bridge (USB ADB + Wi-Fi QR)
```powershell
powershell -ExecutionPolicy Bypass -File .\send-update.ps1 -Build
```

### Windows Desktop
```powershell
cd app
cargo test
cargo build --release --bin gx-player
```

### Auto-Sync Contributions to GitHub
Every local commit on `main` pushes automatically via `.git/hooks/post-commit`, or run:
```powershell
# Commit and push current changes (add -PerFile to commit each changed file individually)
powershell -ExecutionPolicy Bypass -File .\sync-github.ps1 -Once

# Or watch continuously and auto-push every edit
powershell -ExecutionPolicy Bypass -File .\sync-github.ps1 -Watch -PerFile
```
