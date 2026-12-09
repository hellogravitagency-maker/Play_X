# GX Jam Golden CBOR Wire Vectors

Each `.cbor` fixture in this directory contains a canonical definite-length CBOR wire message encoded by Rust `ciborium` (`app/src/jam.rs`), covering all 23 `JamFrameType` variants wrapped in `JamFrame` (together with their embedded inner payload CBOR bytes) plus the two standalone CBOR payloads (`SealedFriendInvitePayload` and `UdpChunkFragmentPayload`).

## Fixtures
| File | Outer Type | Inner / Standalone Payload | Description |
| --- | --- | --- | --- |
| `01_hello.cbor` | `JamFrameType::HELLO` | `HelloPayload` | Peer greeting with participant ID, display name, avatar color, Ed25519 & X25519 public keys |
| `02_file_fp.cbor` | `JamFrameType::FILE_FP` | `FileFingerprintPayload` | 12 MiB edge-sampled SHA-256 fingerprint, file size, and duration |
| `03_clock_ping.cbor` | `JamFrameType::CLOCK_PING` | `ClockPingPayload` | NTP clock-sync probe (`pingId`, monotonic `t0Ms`) |
| `04_clock_pong.cbor` | `JamFrameType::CLOCK_PONG` | `ClockPongPayload` | Host NTP reply (`hostRecvMs`, `hostSendMs`) |
| `05_state.cbor` | `JamFrameType::STATE` | `RoomStatePayload` | Authoritative host playback state, control mode, participants list (`ParticipantSummary`) |
| `06_req_play.cbor` | `JamFrameType::REQ_PLAY` | *(empty)* | Guest request to resume room playback |
| `07_req_pause.cbor` | `JamFrameType::REQ_PAUSE` | *(empty)* | Guest request to pause room playback |
| `08_req_seek.cbor` | `JamFrameType::REQ_SEEK` | `ReqSeekPayload` | Request to seek room to `positionMs` |
| `09_req_rate.cbor` | `JamFrameType::REQ_RATE` | `ReqRatePayload` | Request to change playback speed (`rate`) |
| `10_buffering.cbor` | `JamFrameType::BUFFERING` | *(empty in Rust; `BufferingPayload(true)` on Android)* | Peer buffering notification |
| `11_ready.cbor` | `JamFrameType::READY` | *(empty in Rust; `BufferingPayload(false)` on Android)* | Peer ready notification |
| `12_chat.cbor` | `JamFrameType::CHAT` | `ChatPayload` | Encrypted E2EE room chat message |
| `13_react.cbor` | `JamFrameType::REACT` | `ReactPayload` | Floating emoji reaction |
| `14_friend_save.cbor` | `JamFrameType::FRIEND_SAVE` | `FriendSavePayload` | In-session mutual friend identity exchange |
| `15_stream_meta.cbor` | `JamFrameType::STREAM_META` | `StreamMetaPayload` | Mode B host-stream metadata (`streamId`, size, chunk size, MIME, resolution, poster) |
| `16_stream_req.cbor` | `JamFrameType::STREAM_REQ` | `StreamChunkReqPayload` | Guest Mode B chunk byte-range pull request |
| `17_stream_data.cbor` | `JamFrameType::STREAM_DATA` | `StreamChunkDataPayload` | Mode B encrypted chunk response (`cbor_bytes` / `@ByteString` + `eof`) |
| `18_stream_ready.cbor` | `JamFrameType::STREAM_READY` | `StreamReadyPayload` | Guest Mode B warm-up ready acknowledgement |
| `19_subtitle_share.cbor` | `JamFrameType::SUBTITLE_SHARE` | `SubtitleSharePayload` | Shared external subtitle text (`<= 2 MiB`) |
| `20_direct_offer.cbor` | `JamFrameType::DIRECT_OFFER` | `DirectOfferPayload` | Direct TCP LAN host stream endpoint offer |
| `21_udp_offer.cbor` | `JamFrameType::UDP_OFFER` | `UdpOfferPayload` | Direct UDP P2P STUN/LAN endpoint offer |
| `22_req_change_video.cbor` | `JamFrameType::REQ_CHANGE_VIDEO` | *(empty)* | Request for active video switch permission/notification |
| `23_bye.cbor` | `JamFrameType::BYE` | *(empty)* | Clean session leave / host shutdown notification |
| `24_sealed_friend_invite.cbor` | *(standalone)* | `SealedFriendInvitePayload` | Direct friend room invite sealed in Ed25519+X25519 envelope |
| `25_udp_chunk_fragment.cbor` | *(standalone)* | `UdpChunkFragmentPayload` | UDP chunk fragment envelope reassembled into `STREAM_DATA` |
| `26_ready_check.cbor` | `JamFrameType::READY_CHECK` | `ReadyCheckPayload` | Host-initiated `"Ready?"` check, participant readiness list, and synced 3-2-1 countdown start timestamp |
| `27_ready_ack.cbor` | `JamFrameType::READY_ACK` | `ReadyAckPayload` | Peer response marking readiness for the active `checkId` |
| `28_react_timestamped.cbor` | `JamFrameType::REACT` | `ReactPayload` | Floating emoji reaction pinned to a specific video timestamp (`positionMs`) |
| `29_queue_state.cbor` | `JamFrameType::QUEUE_STATE` | `QueueStatePayload` | Authoritative shared room queue (`items`, vote counts, Mode A/B choice, member add permission) |
| `30_queue_op.cbor` | `JamFrameType::QUEUE_OP` | `QueueOpPayload` | Shared queue operation (add, upvote, remove, advance, mode select, permission update) |
| `31_scheduled_party.cbor` | `JamFrameType::SCHEDULED_INVITE` | `ScheduledPartyPayload` | E2EE scheduled watch party invite with target start epoch (`scheduledStartEpochMs`) |
| `32_presence_heartbeat.cbor` | `JamFrameType::PRESENCE_HEARTBEAT` | `PresenceHeartbeatPayload` | Opt-in E2EE mailbox presence heartbeat (`online`, `tsMs`, `nonceHex`) sent every 60 s |
| `33_draw_stroke.cbor` | `JamFrameType::DRAW_STROKE` | `DrawStrokePayload` | Host pause-frame vector stroke (normalized 0..1 points, 3-colour index, 4 dp width) |
| `34_draw_clear.cbor` | `JamFrameType::DRAW_CLEAR` | *(empty)* | Clears all draw-on-pause vector strokes across the room |
| `35_voice_state.cbor` | `JamFrameType::VOICE_STATE` | `VoiceStatePayload` | Voice chat push-to-talk / open-mic speaking state for 40% video ducking and UI indicators |

## Cross-Platform Protocol Divergences Found (`JamProtocol.kt` vs `app/src/jam.rs`)

Both runtimes interoperate when decoding each other's messages because `ciborium` accepts both definite and indefinite containers and ignores missing fields with `#[serde(default)]`, and Kotlin `Cbor { ignoreUnknownKeys = true }` accepts definite containers and fills Kotlin property defaults when fields are omitted. However, **byte-for-byte re-encoding in Kotlin disagrees with Rust** on the following points (preserved intentionally to maintain v1.0.8 wire compatibility):

1. **Map / array framing & omitted defaults (library encoder difference)**:
   - `ciborium` encodes **definite-length** maps (`0xaN`) and arrays (`0x8N`), and emits every struct field (including default values and `Option::None` as CBOR `null`).
   - `kotlinx.serialization.cbor` (`Cbor { ignoreUnknownKeys = true }`) encodes **indefinite-length** maps (`0xbf..0xff`) and arrays (`0x9f..0xff`), and has `encodeDefaults = false`, omitting fields equal to their Kotlin defaults (`JamFrame.v = 1`, `JamFrame.payload = ByteArray(0)`, `RoomStatePayload.scheduledStartHostMs = null`, `waitingForName = null`, `controlMode = EVERYONE`, `stateSeq = 0`, `participants = []`, `activeSourcePeerId = ""`, `allowViewerVideoChange = false`, `HelloPayload.edPubHex/xPubHex = ""`, `ParticipantSummary` boolean/color defaults, `ChatPayload.messageId = ""`, `ReactPayload.reactionId = 0`, `SealedFriendInvitePayload` optional fields, `StreamMetaPayload` default fields, `StreamChunkReqPayload.lengthBytes = 65536`, `StreamChunkDataPayload.eof = false`, `DirectOfferPayload`/`UdpOfferPayload` defaults, `UdpChunkFragmentPayload.eof = false`).
2. **`BufferingPayload` (`BUFFERING` / `READY`)**:
   - Kotlin (`JamProtocol.kt`) defines `BufferingPayload(val buffering: Boolean)` and encodes it inside `BUFFERING` (`true`) / `READY` (`false`) frames.
   - Rust (`app/src/jam.rs`) defines **no** `BufferingPayload` struct and always encodes an empty `payload = []`, ignoring incoming payload bytes on receipt.
3. **`StreamMetaPayload.mimeType` default mismatch**:
   - Kotlin defaults `mimeType: String = "video/mp4"`, omitting the key when it equals `"video/mp4"`.
   - Rust sets `#[serde(default)] pub mime_type: String` (empty string `""`). When Kotlin omits `mimeType` for `"video/mp4"`, Rust decodes `""` instead of `"video/mp4"`; conversely when Rust sends `""`, Kotlin sees `""` rather than `"video/mp4"`.
4. **`StreamReadyPayload` required vs `#[serde(default)]` fields**:
   - Rust annotates `stream_id`, `buffered_bytes`, and `buffered_ms` with `#[serde(default)]`, requiring only `ready`.
   - Kotlin declares all 4 fields (`streamId`, `bufferedBytes`, `bufferedMs`, `ready`) as required without default values.
5. **Floating-point encoding in `RoomStatePayload.rate` & `ReqRatePayload.rate`**:
   - Rust `ciborium` encodes `1.25f32` / `1.5f32` using minimal half-precision float16 (`0xf9 ...`), whereas `kotlinx.serialization.cbor` encodes `Float` as 32-bit float32 (`0xfa ...`).
