# GX Jam — Security & Privacy Architecture

## 1. Threat Model & Security Goals
- **Adversary model:** Supabase (auth, database, Realtime, Edge Functions) and any intermediate network/TURN relay are treated as honest-but-curious or actively compromised. An active network attacker may observe, delay, reorder, drop, or attempt to inject/modify signaling or media-control traffic, or serve tampered manifest/update files over mirrors.
- **Guarantees:**
  1. Neither the server nor network attackers can read session commands, file fingerprints, display names, chat, or reactions.
  2. Tampering with handshake parameters (including WebRTC DTLS fingerprints), control frames, or sequence numbers is detected and rejected.
  3. Brute-forcing an 8-character Crockford Base32 secret (`40` bits of entropy via `OsRng`) is thwarted by online PAKE rate limiting and a strict **3-failure nameplate lockout**.
  4. Secrets, private keys, SDP, ICE candidates, bearer tokens, Jam codes, and plaintext frames are never sent to servers, analytics, or logs (`JamLogger` on Android; `sanitize_log` on Windows).

## 2. Cryptographic Primitives (`app/crates/gx_crypto`)
All cryptography runs in Rust crates (`app/crates/gx_crypto`) exposed to Kotlin via UniFFI + JNA (`com.playx.player.jam.crypto`):
- **PAKE:** `spake2` (`Ed25519Group`, symmetric mode) with password = 40-bit Crockford Base32 secret and identity = `"gx-jam-v1|<nameplate>"`.
- **Key Derivation & Confirmation:** HKDF-SHA256 over the SPAKE2/Noise shared secret and transcript hash derives four distinct 256-bit keys (`DerivedKeys`):
  - `k_confirm` (mutual HMAC-SHA256 key confirmation)
  - `k_host_to_guest`
  - `k_guest_to_host`
  - `k_sas` (3 human-readable safety words)
- **App-Layer AEAD & 8,192-Frame Replay Window:** `XChaCha20Poly1305` with fresh 24-byte `OsRng` nonces, per-direction keys, and 64-bit `seq` bound in AAD (`aad = direction || seq_be`). An `8,192`-frame sliding bitmask window (`128 × u64` words) accepts out-of-order packets arriving within `[highest_seq - 8191, highest_seq]`, while rejecting `seq == 0`, duplicate sequence numbers already marked in the bitmap, and stale frames older than `highest_seq - 8192`.
- **Wire Bounds Before Decoding:** Both Android (`JamCborCodec`) and Windows (`app/src/jam.rs`, `app/src/jam_stream.rs`) enforce frame size bounds derived from the largest valid message (`2 MiB` `SUBTITLE_SHARE` + `16 KiB` overhead + `48 B` AEAD overhead) and an iterative CBOR nesting-depth cap (`16`) before decryption or CBOR deserialization.
- **Friend Sessions & Invites:** `snow` (`Noise_KK_25519_ChaChaPoly_SHA256`), `ed25519-dalek`, `x25519-dalek`, `zeroize` (`ZeroizeOnDrop`), Android Keystore-wrapped identity seeds, and SQLCipher for local friend storage (`friends.db`).
  - Sealed friend invites (`SealedFriendInvitePayload`) carry a `tsMs` timestamp and a fresh 128-bit `nonceHex` inside the Ed25519-signed, X25519-sealed envelope. `FriendInviteValidator` rejects invites expired past **5 minutes**, reused nonces, sender public-key mismatches, or invalid signatures.
  - Mutual consent is mandatory for adding friends via `"+"` in-session or on the End-of-Jam summary; a one-sided tap writes nothing to `friends.db`.

## 3. Transport, Hide My IP, Mode B Streaming & WebRTC Hardening
- **Signaling:** SDP offers/answers and ICE candidates travel exclusively inside `JamSessionCrypto` XChaCha20-Poly1305 AEAD frames (`AEAD_SIGNAL`) over the private Supabase Realtime channel `jam:<nameplate>`.
- **DTLS Fingerprint Verification:** After ICE connects, `WebRtcPeerTransport` verifies the remote DTLS certificate SHA-256 fingerprint from `PeerConnection.getStats()` against the `a=fingerprint:sha-256` attribute inside the AEAD-authenticated SDP, aborting immediately on mismatch.
- **Hide My IP (`relayOnly`):** Enabling `"Hide My IP"` on Android:
  - Forces `PeerConnection.IceTransportsType.RELAY` and strips non-TURN (`stun:`) servers (including the default Google STUN fallback).
  - Filters trickle ICE candidates (`WebRtcPeerTransport.shouldEmitIceCandidate`) and local SDP offers/answers (`sanitizeSdpForRelayOnly`) so `host`, `srflx`, and `prflx` candidates are never sent.
  - Completely disables `DirectStreamTransport` (LAN TCP / STUN UDP hole-punching) on both Android and Windows (`isDirectTransportAllowed`).
- **No Mode B Video Over `AEAD_RELAY`:**
  - Encrypted video chunks (`STREAM_REQ` / `STREAM_DATA`) travel solely over direct LAN/UDP (`DirectStreamTransport` / `DesktopDirectTransport`) or WebRTC `"media"` DataChannels (including WebRTC TURN relays), never over Supabase Realtime `AEAD_RELAY`.
  - Both Android and Windows drop/refuse sending or accepting `STREAM_REQ` and `STREAM_DATA` on `AEAD_RELAY`. When the only path to the host is `AEAD_RELAY`, Mode B streaming is refused with `"Your connection to the host is relayed, so streaming isn't available. Play your own copy instead."` while chat, playback control, clock sync, and subtitles continue working over `AEAD_RELAY`.
- **Mode B Host-Stream (`gxstream://`) Isolation & Cache:**
  - Host chunk serving validates matching `streamId`, non-negative bounded byte offsets, and caps concurrent streaming guests at `4` with fair round-robin queuing and buffered-amount backpressure.
  - Guest cache (`JamEncryptedCacheManager`) stores temporary stream segments in an ephemeral 1 GB LRU Media3 `SimpleCache` encrypted via `AesCipherDataSink` / `AesCipherDataSource` with a per-session random 16-byte in-memory AES key. The cache directory is purged on session exit and on app/service startup after crashes.
- **File & Subtitle Privacy:** File matching uses `SHA-256(fileSize || first 4 MiB || middle 4 MiB || last 4 MiB)` and MediaStore exact-size / ±1 s duration lookup; external subtitles ($\le 2\text{ MiB}$) are shared only inside the AEAD channel. Local file paths are never sent to Supabase or peers.

## 4. Software Updates & Supply Chain Integrity
- **Signed Windows OTA Manifests (`tools/sign-manifest`, `app/src/update.rs`):** Release manifests (`version.json`) are signed with Ed25519 into `version.json.sig` (using secret `GX_MANIFEST_SIGNING_KEY` in `.github/workflows/android-release.yml`). Windows clients embed `MANIFEST_VERIFYING_KEY_HEX`, fetch both `version.json` and `version.json.sig` from allowlisted HTTPS mirrors (`cdn.jsdelivr.net`, `raw.githubusercontent.com`), verify the Ed25519 signature before parsing JSON, refuse updates if the signature is missing or invalid (with no unsigned API fallback), restrict `.exe` URLs to `github.com/hellogravitagency-maker/Play_X/releases/download/...`, and verify `windowsSha256` before staging.
- **Android OTA (`AppUpdateManager.kt`):** Rejects version downgrades, non-allowlisted download hosts, SHA-256 mismatches, and downloaded APKs whose signing certificate does not match the installed app certificate.
- **CI Guardrails (`.github/workflows/ci.yml`):** Every pull request runs `cargo fmt --check`, `cargo clippy --all-targets -- -D warnings`, `cargo test --workspace`, `cargo audit`, `cargo deny check`, Android `lintDebug`, Android JVM unit tests, and binary/config scans rejecting `service_role` or `sb_secret` in `local.properties` or built binaries.

## 5. Server State & Retention (`app/backend/supabase`)
- All tables (`jam_nameplates`, `jam_members`, `mailboxes`, `invites`, `jam_rate_limits`) enforce `ENABLE ROW LEVEL SECURITY` with deny-all policies for `anon` and `authenticated`; access is solely via Edge Functions using `service_role` (never bundled in client apps).
- `realtime.messages` enforces RLS membership against `jam_members` + non-closed/non-expired `jam_nameplates`.
- `pg_cron` purges expired nameplates (10 min TTL), invites (5 min TTL), and rate-limit buckets every minute.
