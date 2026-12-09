use std::path::{Path, PathBuf};

use gx_jam::protocol::{
    decode_cbor, encode_cbor, ChatPayload, ClockPingPayload, ClockPongPayload, DirectOfferPayload,
    DrawStrokePayload, FileFingerprintPayload, FriendSavePayload, HelloPayload, JamFrame,
    JamFrameType, PresenceHeartbeatPayload, QueueOpPayload, QueueStatePayload, ReactPayload,
    ReadyAckPayload, ReadyCheckPayload, ReqRatePayload, ReqSeekPayload, RoomStatePayload,
    ScheduledPartyPayload, SealedFriendInvitePayload, StreamChunkDataPayload,
    StreamChunkReqPayload, StreamMetaPayload, StreamReadyPayload, SubtitleSharePayload,
    UdpChunkFragmentPayload, UdpOfferPayload, VoiceStatePayload, PROTOCOL_VERSION_MAJOR,
    PROTOCOL_VERSION_MINOR,
};

fn vectors_dir() -> PathBuf {
    Path::new(env!("CARGO_MANIFEST_DIR"))
        .parent()
        .expect("crates dir")
        .parent()
        .expect("app dir")
        .parent()
        .expect("repo root")
        .join("tests")
        .join("vectors")
        .join("jam")
}

fn verify_and_reencode_payload(frame: &JamFrame) -> Result<Vec<u8>, String> {
    let re_payload = match frame.frame_type {
        JamFrameType::HELLO => {
            encode_cbor(&decode_cbor::<HelloPayload>(&frame.payload).map_err(|e| e.to_string())?)
                .map_err(|e| e.to_string())?
        }
        JamFrameType::FILE_FP => encode_cbor(
            &decode_cbor::<FileFingerprintPayload>(&frame.payload).map_err(|e| e.to_string())?,
        )
        .map_err(|e| e.to_string())?,
        JamFrameType::CLOCK_PING => encode_cbor(
            &decode_cbor::<ClockPingPayload>(&frame.payload).map_err(|e| e.to_string())?,
        )
        .map_err(|e| e.to_string())?,
        JamFrameType::CLOCK_PONG => encode_cbor(
            &decode_cbor::<ClockPongPayload>(&frame.payload).map_err(|e| e.to_string())?,
        )
        .map_err(|e| e.to_string())?,
        JamFrameType::STATE => encode_cbor(
            &decode_cbor::<RoomStatePayload>(&frame.payload).map_err(|e| e.to_string())?,
        )
        .map_err(|e| e.to_string())?,
        JamFrameType::REQ_PLAY
        | JamFrameType::REQ_PAUSE
        | JamFrameType::BUFFERING
        | JamFrameType::READY
        | JamFrameType::REQ_CHANGE_VIDEO
        | JamFrameType::DRAW_CLEAR
        | JamFrameType::BYE => {
            assert!(
                frame.payload.is_empty(),
                "expected empty payload for {:?}",
                frame.frame_type
            );
            Vec::new()
        }
        JamFrameType::REQ_SEEK => {
            encode_cbor(&decode_cbor::<ReqSeekPayload>(&frame.payload).map_err(|e| e.to_string())?)
                .map_err(|e| e.to_string())?
        }
        JamFrameType::REQ_RATE => {
            encode_cbor(&decode_cbor::<ReqRatePayload>(&frame.payload).map_err(|e| e.to_string())?)
                .map_err(|e| e.to_string())?
        }
        JamFrameType::CHAT => {
            encode_cbor(&decode_cbor::<ChatPayload>(&frame.payload).map_err(|e| e.to_string())?)
                .map_err(|e| e.to_string())?
        }
        JamFrameType::REACT => {
            encode_cbor(&decode_cbor::<ReactPayload>(&frame.payload).map_err(|e| e.to_string())?)
                .map_err(|e| e.to_string())?
        }
        JamFrameType::FRIEND_SAVE => encode_cbor(
            &decode_cbor::<FriendSavePayload>(&frame.payload).map_err(|e| e.to_string())?,
        )
        .map_err(|e| e.to_string())?,
        JamFrameType::STREAM_META => encode_cbor(
            &decode_cbor::<StreamMetaPayload>(&frame.payload).map_err(|e| e.to_string())?,
        )
        .map_err(|e| e.to_string())?,
        JamFrameType::STREAM_REQ => encode_cbor(
            &decode_cbor::<StreamChunkReqPayload>(&frame.payload).map_err(|e| e.to_string())?,
        )
        .map_err(|e| e.to_string())?,
        JamFrameType::STREAM_DATA => encode_cbor(
            &decode_cbor::<StreamChunkDataPayload>(&frame.payload).map_err(|e| e.to_string())?,
        )
        .map_err(|e| e.to_string())?,
        JamFrameType::STREAM_READY => encode_cbor(
            &decode_cbor::<StreamReadyPayload>(&frame.payload).map_err(|e| e.to_string())?,
        )
        .map_err(|e| e.to_string())?,
        JamFrameType::SUBTITLE_SHARE => encode_cbor(
            &decode_cbor::<SubtitleSharePayload>(&frame.payload).map_err(|e| e.to_string())?,
        )
        .map_err(|e| e.to_string())?,
        JamFrameType::DIRECT_OFFER => encode_cbor(
            &decode_cbor::<DirectOfferPayload>(&frame.payload).map_err(|e| e.to_string())?,
        )
        .map_err(|e| e.to_string())?,
        JamFrameType::UDP_OFFER => {
            encode_cbor(&decode_cbor::<UdpOfferPayload>(&frame.payload).map_err(|e| e.to_string())?)
                .map_err(|e| e.to_string())?
        }
        JamFrameType::READY_CHECK => encode_cbor(
            &decode_cbor::<ReadyCheckPayload>(&frame.payload).map_err(|e| e.to_string())?,
        )
        .map_err(|e| e.to_string())?,
        JamFrameType::READY_ACK => {
            encode_cbor(&decode_cbor::<ReadyAckPayload>(&frame.payload).map_err(|e| e.to_string())?)
                .map_err(|e| e.to_string())?
        }
        JamFrameType::QUEUE_STATE => encode_cbor(
            &decode_cbor::<QueueStatePayload>(&frame.payload).map_err(|e| e.to_string())?,
        )
        .map_err(|e| e.to_string())?,
        JamFrameType::QUEUE_OP => {
            encode_cbor(&decode_cbor::<QueueOpPayload>(&frame.payload).map_err(|e| e.to_string())?)
                .map_err(|e| e.to_string())?
        }
        JamFrameType::SCHEDULED_INVITE => encode_cbor(
            &decode_cbor::<ScheduledPartyPayload>(&frame.payload).map_err(|e| e.to_string())?,
        )
        .map_err(|e| e.to_string())?,
        JamFrameType::PRESENCE_HEARTBEAT => encode_cbor(
            &decode_cbor::<PresenceHeartbeatPayload>(&frame.payload).map_err(|e| e.to_string())?,
        )
        .map_err(|e| e.to_string())?,
        JamFrameType::DRAW_STROKE => encode_cbor(
            &decode_cbor::<DrawStrokePayload>(&frame.payload).map_err(|e| e.to_string())?,
        )
        .map_err(|e| e.to_string())?,
        JamFrameType::VOICE_STATE => encode_cbor(
            &decode_cbor::<VoiceStatePayload>(&frame.payload).map_err(|e| e.to_string())?,
        )
        .map_err(|e| e.to_string())?,
    };
    assert_eq!(
        re_payload, frame.payload,
        "inner payload mismatch for {:?}",
        frame.frame_type
    );
    encode_cbor(&JamFrame {
        v: frame.v,
        seq: frame.seq,
        frame_type: frame.frame_type,
        sent_at: frame.sent_at,
        payload: re_payload,
    })
    .map_err(|e| e.to_string())
}

#[test]
fn all_phase1_golden_vectors_roundtrip_byte_for_byte_through_gx_jam() {
    let dir = vectors_dir();
    let entries: Vec<_> = std::fs::read_dir(&dir)
        .unwrap_or_else(|e| panic!("failed to read {}: {e}", dir.display()))
        .filter_map(|res| res.ok())
        .map(|entry| entry.path())
        .filter(|path| path.extension().and_then(|s| s.to_str()) == Some("cbor"))
        .collect();

    assert_eq!(
        entries.len(),
        35,
        "expected 35 golden vectors in {}",
        dir.display()
    );

    for path in entries {
        let name = path.file_name().unwrap().to_string_lossy().to_string();
        let on_disk = std::fs::read(&path).unwrap();
        match name.as_str() {
            "24_sealed_friend_invite.cbor" => {
                let dec: SealedFriendInvitePayload =
                    decode_cbor(&on_disk).unwrap_or_else(|e| panic!("{name}: {e}"));
                let re = encode_cbor(&dec).unwrap();
                assert_eq!(re, on_disk, "byte mismatch for {name}");
            }
            "25_udp_chunk_fragment.cbor" => {
                let dec: UdpChunkFragmentPayload =
                    decode_cbor(&on_disk).unwrap_or_else(|e| panic!("{name}: {e}"));
                let re = encode_cbor(&dec).unwrap();
                assert_eq!(re, on_disk, "byte mismatch for {name}");
            }
            _ => {
                let frame: JamFrame =
                    decode_cbor(&on_disk).unwrap_or_else(|e| panic!("{name}: {e}"));
                let re = verify_and_reencode_payload(&frame)
                    .unwrap_or_else(|e| panic!("{name} inner payload: {e}"));
                assert_eq!(re, on_disk, "byte mismatch for {name}");
            }
        }
    }
}

#[test]
fn hello_with_and_without_protocol_version_remains_wire_compatible_with_v1_0_8() {
    let legacy_hello_path = vectors_dir().join("01_hello.cbor");
    let legacy_bytes = std::fs::read(&legacy_hello_path).unwrap();
    let legacy_frame: JamFrame = decode_cbor(&legacy_bytes).unwrap();
    let legacy_hello: HelloPayload = decode_cbor(&legacy_hello_path_bytes(&legacy_frame)).unwrap();
    assert_eq!(legacy_hello.protocol_major, None);
    assert_eq!(legacy_hello.protocol_minor, None);
    assert_eq!(legacy_hello.resume_token_hex, None);

    // Phase 5 Hello adds optional version/resume metadata without breaking v1.0.8 readers.
    let v2_hello = HelloPayload {
        protocol_major: Some(PROTOCOL_VERSION_MAJOR),
        protocol_minor: Some(PROTOCOL_VERSION_MINOR),
        resume_token_hex: Some("abcd".repeat(8)),
        ..legacy_hello
    };
    let encoded = encode_cbor(&v2_hello).unwrap();
    let decoded: HelloPayload = decode_cbor(&encoded).unwrap();
    assert_eq!(decoded.protocol_major, Some(PROTOCOL_VERSION_MAJOR));
    assert_eq!(decoded.protocol_minor, Some(PROTOCOL_VERSION_MINOR));
    assert_eq!(
        decoded.resume_token_hex.as_deref(),
        Some("abcdabcdabcdabcdabcdabcdabcdabcd")
    );
}

fn legacy_hello_path_bytes(frame: &JamFrame) -> Vec<u8> {
    frame.payload.clone()
}
