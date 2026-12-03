# GX Jam — Security & Privacy Architecture

## 1. Threat Model & Security Goals
- **Adversary model:** Supabase (auth, database, Realtime, Edge Functions) and any intermediate network/TURN relay are treated as honest-but-curious or actively compromised. An active network attacker may observe, delay, reorder, drop, or attempt to inject/modify signaling or media-control traffic.
- **Guarantees:**
  1. Neither the server nor network attackers can read session commands, file fingerprints, display names, chat, or reactions.
  2. Tampering with handshake parameters (including WebRTC DTLS fingerprints), control frames, or sequence numbers is detected and rejected.
  3. Brute-forcing an 8-character Crockford Base32 secret (`40` bits of entropy via `OsRng`) is thwarted by online PAKE rate limiting and a strict **3-failure nameplate lockout**.
  4. Secrets, private keys, SDP, ICE candidates, and plaintext frames are never sent to servers, analytics, or logs (`JamLogger`).

## 2. Cryptographic Primitives (`app/crates/gx_crypto`)
All cryptography runs in audited Rust crates exposed to Kotlin via UniFFI (`com.playx.player.jam.crypto`):
- **PAKE:** `spake2` (`Ed25519Group`, symmetric mode) with password = 40-bit Crockford Base32 secret and identity = `"gx-jam-v1|<nameplate>"`.
- **Key Derivation & Confirmation:** HKDF-SHA256 over the SPAKE2 shared secret and transcript hash (`SHA-256("gx-jam-v1|" || nameplate || host_msg || guest_msg)`) derives four independent 256-bit keys:
  - `k_confirm` (mutual HMAC-SHA256 key confirmation)
  - `k_host_to_guest`
  - `k_guest_to_host`
  - `k_sas` (3 human-readable safety words)
- **App-Layer AEAD:** `XChaCha20Poly1305` with fresh 24-byte `OsRng` nonces, per-direction keys, and a strictly monotonic 64-bit `seq` bound in AAD. Frames with `seq <= last_accepted_seq` are rejected as replays.
- **Friend Sessions & Invites (Phase 5):** `snow` (`Noise_KK_25519_ChaChaPoly_SHA256`), `ed25519-dalek`, `x25519-dalek`, `zeroize` (`ZeroizeOnDrop`), Keystore-wrapped seeds, and SQLCipher for local friend storage.

## 3. Transport & WebRTC Hardening
- **Signaling:** SDP offers/answers and ICE candidates travel exclusively inside `JamSessionCrypto` XChaCha20-Poly1305 AEAD frames over the private Supabase Realtime channel `jam:<nameplate>`.
- **DTLS Fingerprint Verification:** After ICE connects, `WebRtcPeerTransport` verifies the remote DTLS certificate SHA-256 fingerprint from `PeerConnection.getStats()` against the `a=fingerprint:sha-256` attribute inside the AEAD-authenticated SDP, aborting immediately on mismatch.
- **File Fingerprint Privacy:** Only `SHA-256(fileSize || first 4 MiB || middle 4 MiB || last 4 MiB)` and duration in ms are shared inside the AEAD channel. Local file names and paths are never transmitted.

## 4. Server State & Retention (`app/backend/supabase`)
- All tables (`jam_nameplates`, `jam_members`, `mailboxes`, `invites`, `jam_rate_limits`) enforce `ENABLE ROW LEVEL SECURITY` with deny-all policies for `anon` and `authenticated`; access is solely via Edge Functions using `service_role`.
- `realtime.messages` enforces RLS membership against `jam_members` + non-closed/non-expired `jam_nameplates`.
- `pg_cron` purges expired nameplates (10 min TTL), invites (5 min TTL), and rate-limit buckets every minute.
