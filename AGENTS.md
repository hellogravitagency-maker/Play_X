# Workspace Instructions

- After every update or change affecting the Windows desktop player (`app/src/**`, `app/crates/**`, `app/Cargo.toml`, or `app/build.rs`), always run `cargo test`, build the release binary with `cargo build --release --bin GX-Player` (inside `app/`), and copy `app/target/release/GX-Player.exe` to both `app/dist/GX-Player.exe` and `GX-Player.exe`.
- If `app/dist/GX-Player.exe` is locked by a running `GX-Player.exe` process, report that clearly to the user so they can close it (or ask to close and replace it).
