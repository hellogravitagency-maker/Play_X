# GX Jam Protocol Specification (v1.0.8 As-Implemented Baseline)

This document records every wire message, state transition, timer, transport rule, and platform divergence currently implemented in:
- **Android (Kotlin)**: `JamProtocol.kt`, `SessionEngine.kt`, `ClockSync.kt`, `DriftController.kt`, `DirectStreamTransport.kt`, `RelayTransport.kt`, `WebRtcTransport.kt`, `JamSessionCoordinator.kt`, `HostStreamTransport.kt`.
- **Windows (Rust)**: `app/src/jam.rs`, `app/src/jam_stream.rs`.

---

## 1. Wire Framing, Cryptography & Validation Limits

### 1.1 Cryptography (`gx_crypto`)
1. **Code pairing (`SPAKE2`)**: 12-character Crockford room code split as `<4-char nameplate><8-char secret>` (rendered `XXXX-XXXX-XXXX` / `XXXX · XXXX · XXXX`). Establishes 4 HKDF-SHA256 subkeys: `k_confirm`, `k_host_to_guest`, `k_guest_to_host`, `k_sas`.
2. **Friend mutual auth (`Noise_KK`)**: 2-message Curve25519 handshake between saved Ed25519/X25519 identities for one-tap encrypted invites (`SealedFriendInvitePayload`).
3. **Transport cipher**: Directional `XChaCha20-Poly1305` AEAD frames (`[24B XNonce][8B u64 LE seq][ciphertext + 16B tag]`) with `seq` bound in AAD and a `128 × 64 = 8,192`-frame sliding replay bitmap.
4. **Safety Number**: Derived from `k_sas` / Ed25519 keys into short human-verifiable words (Windows `refresh_safety_words`) / digits.

### 1.2 CBOR Frame & Bounds (`JamProtocol.kt` / `jam.rs`)
All control, chat, sync, subtitle, and chunk messages serialize as RFC 8949 CBOR maps with `camelCase` string keys via `kotlinx.serialization.cbor` (Android) and `ciborium` + `serde(rename_all = "camelCase")` (Rust).

| Constant | Value | Derivation |
|---|---:|---|
| `MAX_SUBTITLE_SHARE_BYTES` | `2,097,152` (2 MiB) | Largest real payload (`SUBTITLE_SHARE`) |
| `MAX_CBOR_FRAME_BYTES` | `2,113,536` (2 MiB + 16 KiB) | Plaintext CBOR envelope cap |
| `MAX_AEAD_FRAME_BYTES` | `2,113,584` (`+ 48` B) | Plaintext cap + XNonce/seq/tag overhead |
| `MAX_CBOR_DEPTH` | `16` | Iterative pre-decode nesting limit |

Root envelope (`JamFrame`):
- `v`: `Int = 1` (defaulted on decode if omitted)
- `seq`: `Long / i64` (per-session monotonic frame counter)
- `type`: `JamFrameType` string variant
- `sentAt`: `Long / i64` (sender monotonic ms)
- `payload`: `ByteArray / Vec<u8>` (CBOR byte string of payload struct, empty allowed for parameterless frames)

---

## 2. Complete Message Registry

### 2.1 Unencrypted / Pre-Session Signaling (`SignalingPacket` over Supabase Realtime `realtime:jam:<nameplate>`)
Broadcast event `"sig"` JSON `{ kind, fromUid, toUid, dataB64 }`:

| `kind` | Direction | Payload (`dataB64`) | Notes |
|---|---|---|---|
| `PAKE_HELLO` | Both | Raw SPAKE2 message | Opens room handshake |
| `PAKE_CONFIRM` | Both | HMAC confirmation MAC | Failure calls `report-failure` Edge Function (3-strike lockout) |
| `PAKE_FAIL` | Android Guest -> Host | Empty | Android explicit failure notification (Rust notifies host via `report-failure` / confirm verify fail) |
| `NOISE_KK_1` | Guest -> Host | Noise msg 1 | Used for sealed friend invites |
| `NOISE_KK_2` | Host -> Guest | Noise msg 2 | Completes mutual auth |
| `ROOM_FULL` | Host -> Guest | Empty | Sent when `peers >= 7` (`MAX_PARTICIPANTS = 8`) |
| `AEAD_SIGNAL` | Android WebRTC peers | AEAD-encrypted `EncryptedSignalMessage` JSON (`OFFER` / `ANSWER` / `CANDIDATE`) | Android-only (Windows has no WebRTC in Phase 4) |
| `AEAD_RELAY` | Both | Base64 AEAD-encrypted `JamFrame` CBOR | Active after `4,500 ms` grace or `relayOnly = true` |
| `HOST_BYE` | Host -> Room | Empty | Sent unencrypted on leave if room closing |

### 2.2 Encrypted Wire Frames (`JamFrameType`)

| # | Variant | Payload Type | Relay Allowed (`AEAD_RELAY`)? | Purpose & Fields |
|---:|---|---|---:|---|
| 1 | `HELLO` | `HelloPayload` | Yes | `{ participantId, displayName, avatarColor, edPubHex, xPubHex }` |
| 2 | `FILE_FP` | `FileFingerprintPayload` | Yes | `{ sha256Hex, sizeBytes, durationMs }` (4 MiB head+mid+tail sampled SHA-256) |
| 3 | `CLOCK_PING` | `ClockPingPayload` | Yes | `{ pingId, t0Ms }` (follower -> host) |
| 4 | `CLOCK_PONG` | `ClockPongPayload` | Yes | `{ pingId, t0Ms, hostRecvMs, hostSendMs }` (host -> follower) |
| 5 | `STATE` | `RoomStatePayload` | Yes | `{ playing, positionMs, rate, hostTimeMs, scheduledStartHostMs?, controlMode, waitingForName?, stateSeq, participants[], activeSourcePeerId, allowViewerVideoChange }` |
| 6 | `REQ_PLAY` | Empty | Yes | Guest requests host to schedule synchronized play (`+180 ms`) |
| 7 | `REQ_PAUSE` | Empty | Yes | Guest requests immediate pause |
| 8 | `REQ_SEEK` | `ReqSeekPayload` | Yes | `{ positionMs }` |
| 9 | `REQ_RATE` | `ReqRatePayload` | Yes | `{ rate }` clamped `0.25..4.0` |
| 10 | `BUFFERING` | `BufferingPayload` (Android) / Empty (Rust) | Yes | Peer stalled; triggers host buffering gate after 500 ms |
| 11 | `READY` | `BufferingPayload` (Android) / Empty (Rust) | Yes | Peer recovered from buffering |
| 12 | `CHAT` | `ChatPayload` | Yes | `{ messageId, senderId, senderName, text }` (<= 500 chars; host relays to other peers) |
| 13 | `REACT` | `ReactPayload` | Yes | `{ reactionId, senderId, senderName, symbol }` (<= 8 Kotlin / 4 chars Rust; host relays) |
| 14 | `FRIEND_SAVE` | `FriendSavePayload` | Yes | `{ edPubHex, xPubHex, displayName }` mutual friend key exchange |
| 15 | `STREAM_META` | `StreamMetaPayload` | Control Only | `{ streamId, fileSizeBytes, chunkSizeBytes, mimeType, durationMs, titleHint, resolutionLabel, bitrateBps, posterWebpB64, streamLimitReached, sourcePeerId }` |
| 16 | `STREAM_REQ` | `StreamChunkReqPayload` | **NO** | `{ streamId, offsetBytes, lengthBytes }` (refused on `AEAD_RELAY`) |
| 17 | `STREAM_DATA` | `StreamChunkDataPayload` | **NO** | `{ streamId, offsetBytes, data: bytes, eof }` (refused on `AEAD_RELAY`) |
| 18 | `STREAM_READY` | `StreamReadyPayload` | **NO** | `{ streamId, bufferedBytes, bufferedMs, ready }` (refused on `AEAD_RELAY`) |
| 19 | `SUBTITLE_SHARE` | `SubtitleSharePayload` | Yes | `{ fileName, content }` (`<= 2 MiB`; host relays) |
| 20 | `DIRECT_OFFER` | `DirectOfferPayload` | Yes | `{ endpoints[], authTokenHex, streamSecretB64 }` (suppressed when `relayOnly = true`) |
| 21 | `UDP_OFFER` | `UdpOfferPayload` | Yes | `{ endpoints[], authTokenHex, streamSecretB64 }` (suppressed when `relayOnly = true`) |
| 22 | `REQ_CHANGE_VIDEO` | `StreamMetaPayload` | Yes (check policy) | Authorized guest requests switching active video (`allowViewerVideoChange && canControl`) |
| 23 | `BYE` | Empty | Yes | Clean disconnect from host or guest |

> **Sealed Invite (`SealedFriendInvitePayload`)**: Sealed with Noise/Ed25519 signature into Supabase `invitations` mailbox table: `{ nameplate, hostUid, hostEdPubHex, hostXPubHex, hostName, videoTitle, tsMs, nonceHex }`. Validated within `MAX_INVITE_AGE_MS = 5 min`, nonce retention `10 min`.

---

## 3. Session State Machine & Buffering Gate

### 3.1 Room Phase States (`JamPhaseView` / `JamUiPhase`)
1. `Idle` -> User starts host (`HostRoom`) or joins via 12-char code (`JoinCode`) / sealed invite (`AcceptInvite`).
2. Signaling room allocation (`allocate` / `join` Supabase Edge Functions, TTL default `600 s`) + WebSocket `realtime:jam:<nameplate>` join (`phx_reply` confirmation).
3. `Connecting` -> `SPAKE2` or `Noise_KK` key exchange completes; sends `HELLO`, `FILE_FP`, and (if `!relayOnly`) `DIRECT_OFFER` / `UDP_OFFER`. Direct grace timer (`4,500 ms`) starts.
4. `NeedsVideo` / `FileCheckReady(result, diffMs)`:
   - Comparing local `FILE_FP` against host `FILE_FP`:
     - Exact SHA-256 + size match -> `MatchExact`
     - Different SHA-256, `|dur_local - dur_host| <= 2,000 ms` -> `MismatchSimilarDuration`
     - Duration differs by `> 2,000 ms` or unreadable -> `MismatchBlocked`
   - Mode B option if `!relayBlocked && !streamLimitReached`: starts `HostStreamChunkStore` / `DesktopStreamStore` HTTP loopback proxy and issues `STREAM_REQ`.
5. `HostingLobby` (Host) / `InSession` (Player active):
   - Auto-control policy: `EVERYONE` by default; auto-switches to `HOST_ONLY` on Host when `participants.size >= 3` unless manually overridden (`controlManuallySet`).
   - Host `REQ_CHANGE_VIDEO` switches `activeSourcePeerId`, resets `pausedByBuffering`, broadcasts paused `STATE` at `0 ms`, and proxies `STREAM_REQ`/`STREAM_DATA` via `proxied_stream_waiters` if source is another peer.
6. `Error(msg)` -> Wrong code, `ROOM_FULL`, `HOST_BYE`, or signaling disconnect.

### 3.2 Coordinated Play & Buffering Gate
- **Scheduled Play**: Host sets `scheduledStartHostMs = hostNowMs + 180` whenever `participants.size > 1`, pauses local player if needed, broadcasts `STATE(playing=true, scheduledStartHostMs)`, waits `180 ms`, seeks if `|pos - scheduledPos| > 250 ms` (Windows also guards with `host_override_until = +350..600 ms`), and plays. Followers seek if position error exceeds `250 ms` (Android) / `350 ms` (Windows), pause until `localStart`, then resume at `localStart`.
- **Buffering Gate (`pauseOnBuffer`)**:
  - When a peer stays in `bufferingPeers` for `>= 500 ms`, if `!pausedByBuffering && roomPlaying && bufferToggleHistoryInLast10s.isEmpty()`, Host pauses the room with `waitingForName`, recording a toggle timestamp.
  - Once `bufferingPeers` drains cleanly, Host records the second toggle timestamp, clears `waitingForName`, and calls `scheduleHostPlay`. Requiring `0` toggles in the preceding `10 s` bounds pause+resume transitions to `<= 2` per `10 s`.

---

## 4. Timers & Sync Algorithms

### 4.1 `ClockSync`
- **Burst**: `8` `CLOCK_PING` frames spaced `100 ms` apart (`PING_INTERVAL_MS`).
- **Retry / Resync**: Every `8,000 ms` (`RESYNC_INTERVAL_MS`); Android retries an incomplete initial burst every `2,500 ms`.
- **Sample math**:
  - `rtt = max(0, (localRecvMs - t0Ms) - (hostSendMs - hostRecvMs))`
  - `offset = ((hostRecvMs - t0Ms) + (hostSendMs - localRecvMs)) / 2` (`hostTime - localTime`)
- **Offset update**: Picks minimum-RTT sample in the burst. First complete (or partial `>= 3` on next burst) applies directly; subsequent bursts smooth with EWMA `alpha = 0.2`.

### 4.2 `DriftController` & Follower Cooldown
- **Expected host position**: `positionMs + elapsedHostMs * rate` (or `positionMs` when paused).
- **Modes**:
  - **Normal**: enter nudge `>= 90 ms`, exit nudge `< 35 ms`, hard seek `> 1,400 ms`, rate divisor `2,500`.
  - **Tight Sync**: enter nudge `>= 55 ms`, exit nudge `< 25 ms`, hard seek `> 1,000 ms`, rate divisor `1,700`.
  - **Paused**: hard seek if `|drift| >= 180 ms` (Android `>= 180`, Rust `> 180`), no lead compensation.
- **Rate nudge**: `clamp(nominal * (1 - clamp(drift / divisor, -0.05, +0.05)), 0.25, 4.0)`.
- **Hard seek target & cooldown**: `expected + 150 ms` lead when playing. Cooldown suppresses non-forced hard seeks within **`2,400 ms`** unconditionally, and within **`2,600 ms`** if `|newTarget - lastSeekTarget| < 1,400 ms`.

### 4.3 Session Engine & Transport Timers
| Timer | Android | Rust Desktop | Purpose |
|---|---:|---:|---|
| Host `STATE` heartbeat | `500 ms` | `500 ms` | Authoritative state broadcast |
| UI Snapshot throttle | `250 ms` | `250 ms` | Emits `JamUiSnapshot` |
| Direct grace before `AEAD_RELAY` fallback | `4,500 ms` | `4,500 ms` | Parallel direct TCP/UDP/ICE grace |
| Ping poll tick | App tick | `50 ms` | Drives `ClockSync.nextPingIfDue` |
| Worker / Realtime heartbeat | Coroutine loop | `25 s` Phoenix HB, `8 ms` tick, `15 s` invite poll | Keeps Phoenix WS & invites fresh |
| Direct TCP connect timeout | `1,800 ms` | `1,800 ms` | LAN / UPnP connect timeout |
| Direct TCP accept / IO sleep | Coroutine | `20 ms` / `250 ms` | Accept & writer wake |
| Direct UDP punch schedule | 10 bursts @ `180 ms` (`350 ms` host stagger) | ~`180 ms` interval (`350 ms` host stagger) | Bidirectional hole punch |
| Direct UDP fragment buffer expiry | LRU / session close | `4 s` stale purge (`len > 512`) | Partial fragment GC |
| Mode B Chunk retry / timeout | `650 ms` retry / `15,000 ms` read timeout | `900 ms` retry / `15,000 ms` read timeout | Missing range recovery |
| Mode B Prefetch ahead | `12` chunks | `32` chunks | Sequential read-ahead window |
| Mode B Store capacity | `512` chunks (`16` edge pinned) | `512` chunks (`16` edge pinned) | Sliding LRU + moov pinning |

---

## 5. Transport Layers & Direct Framing

1. **Direct TCP (`DIRECT_OFFER`)**: `[4B u32 BE length][AEAD encrypted JamFrame]` (`length <= MAX_AEAD_FRAME_BYTES`). Host/guest enumerate non-VPN LAN IPv4s + UPnP IGD `AddPortMapping` (`WANIPConnection:1` / `WANPPPConnection:1`, `3600 s` lease). Channel authenticated with 128-bit `authTokenHex` and dedicated `JamSessionCrypto` from 256-bit `streamSecretB64`.
2. **Direct UDP (`UDP_OFFER`)**: Uses STUN mapped endpoint (public STUN query) + LAN IPv4s, encrypted with per-offer `JamSessionCrypto`. Plaintext inside AEAD carries a 1-byte magic header:
   - `0x01` (`UDP_MAGIC_AUTH`): `<authTokenHex ASCII>` bidirectional punch/auth.
   - `0x02` (`UDP_MAGIC_DATA`): Small `<JamFrame CBOR>`.
   - `0x03` (`UDP_MAGIC_FRAG`): Oversized `STREAM_DATA` chunk split into `<= 1,100`-byte `UdpChunkFragmentPayload` pieces (max `2,048` frags).
3. **WebRTC DataChannel (`AEAD_SIGNAL`, Android only)**: Single reliable ordered `ctrl` DataChannel negotiated via `AEAD`-wrapped SDP/ICE (`WebRtcTransport.kt`). When `Hide My IP` (`relayOnly = true`) is on, `iceTransportsType = RELAY` and STUN-only servers + direct TCP/UDP are completely disabled.
4. **Supabase Realtime Relay (`AEAD_RELAY`)**: Always-available fallback over WebSocket broadcast. Refuses Mode B bulk streaming (`STREAM_REQ`, `STREAM_DATA`, `STREAM_READY`) on both sender and receiver, keeping sync, chat, reactions, and `SUBTITLE_SHARE` functional.

---

## 6. Differences Between Kotlin and Rust Implementations

Every measurable discrepancy found between Android (Kotlin) and Windows (Rust):

1. **CBOR Enum Ordinal Order (`JamProtocol.kt` vs `jam.rs`)**:
   - Variants 15–18 differ in declaration order: Kotlin declares `STREAM_META, STREAM_REQ, STREAM_DATA, STREAM_READY, SUBTITLE_SHARE`, whereas Rust declares `STREAM_META, STREAM_READY, SUBTITLE_SHARE, STREAM_REQ, STREAM_DATA`. Wire compatibility holds today only because both serialize variant names as strings, not ordinals.
2. **Protocol & Codec Coupling**:
   - `JamSessionCoordinator.kt` / `SessionEngine.kt` still implement full state, handshake coordination, chunk store, and transport routing natively in Kotlin alongside the independent Rust implementation in `jam.rs` / `jam_stream.rs`.
3. **WebRTC Support**:
   - Android supports WebRTC DataChannels (`WebRtcTransport.kt` with TURN `RELAY` support under Hide My IP). Windows (`jam.rs` / `jam_stream.rs`) has no WebRTC/TURN stack today and falls directly from Direct TCP/UDP to `AEAD_RELAY` (meaning Hide My IP forces `AEAD_RELAY` only on Windows).
4. **Prefetch & Chunk Retry Tuning (`HostStreamTransport.kt` vs `jam_stream.rs`)**:
   - `PREFETCH_AHEAD_CHUNKS`: `12` (Android) vs `32` (Windows).
   - `CHUNK_RETRY_MS`: `650 ms` (Android) vs `900 ms` (Windows).
5. **Direct TCP Auth Wire Order (`DirectStreamTransport.kt` vs `jam_stream.rs`)**:
   - Both prefix packets with 4-byte BE length, using `streamSecretB64` XChaCha20 keys + `authTokenHex` greeting, but Windows additionally enforces `UPnP` IGD gateway XML parsing + `1,800 ms` connect / `10 s` / `30 s` HTTP range server timeouts via `ureq`.
6. **`BUFFERING` / `READY` Payload Construction**:
   - `SessionEngine.kt` sends `BufferingPayload(isBuffering: Boolean)` on `BUFFERING` and `READY` frames.
   - `jam.rs` sends an **empty** `payload` (`Vec::new()`) on `BUFFERING`/`READY` (`make_frame(JamFrameType::BUFFERING, Vec::new())`) and ignores `BufferingPayload` when decoding. (Compatible over CBOR today because both ignore unknown/empty bytes depending on handler, though fixtures normalize `BufferingPayload` / empty consistently.)
7. **Follower `STATE` Position Tolerance on `scheduledStartHostMs`**:
   - `SessionEngine.kt` hard-seeks if `|localPos - state.positionMs| > 250 ms` during scheduled play start.
   - `jam.rs` uses `> 350 ms` on scheduled play start (`> 250 ms` when paused).
8. **`ClockSync` Edge-Case Handling (`ClockSync.kt` vs `jam.rs`)**:
   - Android retries an incomplete initial burst after `2,500 ms`; Rust waits full `8,000 ms` (`RESYNC_INTERVAL_MS`) before resetting an incomplete burst.
   - Android treats `rawRtt < 0` by clamping to `0` (`coerceAtLeast(0L)`); Rust drops pongs where `raw_rtt < 0`.
   - Android initializes `bestRttMs = 0L` and leaves `currentBurst` populated after reaching 8 samples (until next burst starts); Rust initializes `best_rtt_ms = i64::MAX` and clears `burst_samples` immediately upon hitting 8 post-initial samples.
9. **`DriftController` Paused Comparison Sign**:
   - Android (`DriftController.kt`): `absDrift >= 180L` triggers paused seek.
   - Rust (`jam.rs`): `abs_drift > 180` strictly (`180 ms` exact does not seek in Rust).
10. **Host Local `HOST_OVERRIDE` Guard & Rate Smoothing**:
    - Rust maintains `host_override_until` (`350–600 ms` window after remote commands) so local MediaPlayer/mpv polling on the Host does not overwrite just-requested seeks/plays/pauses from peers. `SessionEngine.kt` relies on synchronous host `JamPlaybackPort` execution without an override window.
    - Rust sends `hostTimeMs` during scheduled play as `scheduledStartHostMs` while also storing `host_pos_updated_at` capped to `min(elapsed, 3000 ms)`. Android's `SessionEngine` includes `avatarColor` on `ParticipantSummary` (`0` hardcoded in Rust `broadcast_host_state`), and `REACT` truncates symbols to `8` chars on Android vs `4` chars on Rust.
11. **Missing Features Scheduled for Phase 5**:
    - Neither platform currently carries a protocol handshake `version` negotiation message (`v = 1` exists in `JamFrame`, with no mismatch prompt), `60 s` session-resume tokens, automatic host handoff on host departure, slow-guest isolation (`3 stalls in 2 min`), or unified diagnostics counters (`last 10 corrections`, `bytes in/out`).
