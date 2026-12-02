# Play_X

Cross-platform Android (Jetpack Compose + Media3) and Windows Desktop (Rust + egui) cinema media player.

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
cargo build --release
```
