use std::path::{Path, PathBuf};

use playx::jam::{
    decode_cbor, encode_cbor, ChatPayload, ClockPingPayload, ClockPongPayload, DirectOfferPayload,
    DrawPoint, DrawStrokePayload, FileFingerprintPayload, FriendSavePayload, HelloPayload,
    JamControlMode, JamFrame, JamFrameType, JamQueueOpKind, JamQueuePlaybackMode,
    ParticipantSummary, PresenceHeartbeatPayload, QueueOpPayload, QueueStatePayload, ReactPayload,
    ReadyAckPayload, ReadyCheckPayload, ReqRatePayload, ReqSeekPayload, RoomStatePayload,
    ScheduledPartyPayload, SealedFriendInvitePayload, SharedQueueItem, StreamChunkDataPayload,
    StreamChunkReqPayload, StreamMetaPayload, StreamReadyPayload, SubtitleSharePayload,
    UdpChunkFragmentPayload, UdpOfferPayload, VoiceStatePayload,
};

fn vectors_dir() -> PathBuf {
    Path::new(env!("CARGO_MANIFEST_DIR"))
        .parent()
        .expect("workspace root")
        .join("tests")
        .join("vectors")
        .join("jam")
}

struct VectorSpec {
    file: &'static str,
    bytes: Vec<u8>,
}

fn build_all_canonical_vectors() -> Vec<VectorSpec> {
    let ed_host = "11".repeat(32);
    let x_host = "22".repeat(32);
    let ed_friend = "33".repeat(32);
    let x_friend = "44".repeat(32);
    let sha_file = "aa".repeat(32);

    let frame = |seq: i64, frame_type: JamFrameType, sent_at: i64, payload: Vec<u8>| -> Vec<u8> {
        encode_cbor(&JamFrame {
            v: 1,
            seq,
            frame_type,
            sent_at,
            payload,
        })
        .expect("encode JamFrame")
    };

    vec![
        VectorSpec {
            file: "01_hello.cbor",
            bytes: frame(
                1,
                JamFrameType::HELLO,
                1_700_000_000_100,
                encode_cbor(&HelloPayload {
                    participant_id: "host-01".into(),
                    display_name: "Alice".into(),
                    avatar_color: -1,
                    ed_pub_hex: ed_host.clone(),
                    x_pub_hex: x_host.clone(),
                    protocol_major: None,
                    protocol_minor: None,
                    resume_token_hex: None,
                })
                .unwrap(),
            ),
        },
        VectorSpec {
            file: "02_file_fp.cbor",
            bytes: frame(
                2,
                JamFrameType::FILE_FP,
                1_700_000_000_200,
                encode_cbor(&FileFingerprintPayload {
                    sha256_hex: sha_file,
                    size_bytes: 734_003_200,
                    duration_ms: 5_400_000,
                })
                .unwrap(),
            ),
        },
        VectorSpec {
            file: "03_clock_ping.cbor",
            bytes: frame(
                3,
                JamFrameType::CLOCK_PING,
                1_700_000_000_300,
                encode_cbor(&ClockPingPayload {
                    ping_id: 7,
                    t0_ms: 10_000,
                })
                .unwrap(),
            ),
        },
        VectorSpec {
            file: "04_clock_pong.cbor",
            bytes: frame(
                4,
                JamFrameType::CLOCK_PONG,
                1_700_000_000_400,
                encode_cbor(&ClockPongPayload {
                    ping_id: 7,
                    t0_ms: 10_000,
                    host_recv_ms: 10_024,
                    host_send_ms: 10_025,
                })
                .unwrap(),
            ),
        },
        VectorSpec {
            file: "05_state.cbor",
            bytes: frame(
                5,
                JamFrameType::STATE,
                1_700_000_000_500,
                encode_cbor(&RoomStatePayload {
                    playing: true,
                    position_ms: 42_500,
                    rate: 1.25f32,
                    host_time_ms: 100_000,
                    scheduled_start_host_ms: Some(100_180),
                    control_mode: JamControlMode::HOST_ONLY,
                    waiting_for_name: Some("Bob".into()),
                    state_seq: 9,
                    participants: vec![ParticipantSummary {
                        id: "host-01".into(),
                        display_name: "Alice".into(),
                        avatar_color: 0x0A84FF,
                        is_host: true,
                        file_matched: true,
                        is_buffering: false,
                        can_control: true,
                        catching_up: false,
                    }],
                    active_source_peer_id: "host-01".into(),
                    allow_viewer_video_change: true,
                })
                .unwrap(),
            ),
        },
        VectorSpec {
            file: "06_req_play.cbor",
            bytes: frame(6, JamFrameType::REQ_PLAY, 1_700_000_000_600, vec![]),
        },
        VectorSpec {
            file: "07_req_pause.cbor",
            bytes: frame(7, JamFrameType::REQ_PAUSE, 1_700_000_000_700, vec![]),
        },
        VectorSpec {
            file: "08_req_seek.cbor",
            bytes: frame(
                8,
                JamFrameType::REQ_SEEK,
                1_700_000_000_800,
                encode_cbor(&ReqSeekPayload {
                    position_ms: 85_000,
                })
                .unwrap(),
            ),
        },
        VectorSpec {
            file: "09_req_rate.cbor",
            bytes: frame(
                9,
                JamFrameType::REQ_RATE,
                1_700_000_000_900,
                encode_cbor(&ReqRatePayload { rate: 1.5f32 }).unwrap(),
            ),
        },
        VectorSpec {
            file: "10_buffering.cbor",
            bytes: frame(10, JamFrameType::BUFFERING, 1_700_000_001_000, vec![]),
        },
        VectorSpec {
            file: "11_ready.cbor",
            bytes: frame(11, JamFrameType::READY, 1_700_000_001_100, vec![]),
        },
        VectorSpec {
            file: "12_chat.cbor",
            bytes: frame(
                12,
                JamFrameType::CHAT,
                1_700_000_001_200,
                encode_cbor(&ChatPayload {
                    message_id: "msg-1".into(),
                    sender_id: "guest-01".into(),
                    sender_name: "Bob".into(),
                    text: "Hello Jam".into(),
                })
                .unwrap(),
            ),
        },
        VectorSpec {
            file: "13_react.cbor",
            bytes: frame(
                13,
                JamFrameType::REACT,
                1_700_000_001_300,
                encode_cbor(&ReactPayload {
                    reaction_id: 77,
                    sender_id: "guest-01".into(),
                    sender_name: "Bob".into(),
                    symbol: "👏".into(),
                    position_ms: None,
                })
                .unwrap(),
            ),
        },
        VectorSpec {
            file: "14_friend_save.cbor",
            bytes: frame(
                14,
                JamFrameType::FRIEND_SAVE,
                1_700_000_001_400,
                encode_cbor(&FriendSavePayload {
                    ed_pub_hex: ed_friend,
                    x_pub_hex: x_friend,
                    display_name: "Bob".into(),
                })
                .unwrap(),
            ),
        },
        VectorSpec {
            file: "15_stream_meta.cbor",
            bytes: frame(
                15,
                JamFrameType::STREAM_META,
                1_700_000_001_500,
                encode_cbor(&StreamMetaPayload {
                    stream_id: "4821".into(),
                    file_size_bytes: 734_003_200,
                    chunk_size_bytes: 131_072,
                    mime_type: "video/mp4".into(),
                    duration_ms: 5_400_000,
                    title_hint: "Movie.mkv".into(),
                    resolution_label: "1080p".into(),
                    bitrate_bps: 4_500_000,
                    poster_webp_b64: "UklGRg==".into(),
                    stream_limit_reached: false,
                    source_peer_id: "host-01".into(),
                    external_url: String::new(),
                    platform_label: String::new(),
                })
                .unwrap(),
            ),
        },
        VectorSpec {
            file: "16_stream_req.cbor",
            bytes: frame(
                16,
                JamFrameType::STREAM_REQ,
                1_700_000_001_600,
                encode_cbor(&StreamChunkReqPayload {
                    stream_id: "4821".into(),
                    offset_bytes: 262_144,
                    length_bytes: 65_536,
                })
                .unwrap(),
            ),
        },
        VectorSpec {
            file: "17_stream_data.cbor",
            bytes: frame(
                17,
                JamFrameType::STREAM_DATA,
                1_700_000_001_700,
                encode_cbor(&StreamChunkDataPayload {
                    stream_id: "4821".into(),
                    offset_bytes: 262_144,
                    data: vec![0xDE, 0xAD, 0xBE, 0xEF],
                    eof: true,
                })
                .unwrap(),
            ),
        },
        VectorSpec {
            file: "18_stream_ready.cbor",
            bytes: frame(
                18,
                JamFrameType::STREAM_READY,
                1_700_000_001_800,
                encode_cbor(&StreamReadyPayload {
                    stream_id: "4821".into(),
                    buffered_bytes: 2_097_152,
                    buffered_ms: 10_000,
                    ready: true,
                })
                .unwrap(),
            ),
        },
        VectorSpec {
            file: "19_subtitle_share.cbor",
            bytes: frame(
                19,
                JamFrameType::SUBTITLE_SHARE,
                1_700_000_001_900,
                encode_cbor(&SubtitleSharePayload {
                    file_name: "en.srt".into(),
                    content: "1\n00:00:01,000 --> 00:00:03,000\nHello".into(),
                })
                .unwrap(),
            ),
        },
        VectorSpec {
            file: "20_direct_offer.cbor",
            bytes: frame(
                20,
                JamFrameType::DIRECT_OFFER,
                1_700_000_002_000,
                encode_cbor(&DirectOfferPayload {
                    endpoints: vec!["192.168.1.10:42000".into()],
                    auth_token_hex: "ab".repeat(16),
                    stream_secret_b64: "AQIDBAUGBwg=".into(),
                })
                .unwrap(),
            ),
        },
        VectorSpec {
            file: "21_udp_offer.cbor",
            bytes: frame(
                21,
                JamFrameType::UDP_OFFER,
                1_700_000_002_100,
                encode_cbor(&UdpOfferPayload {
                    endpoints: vec!["192.168.1.10:42001".into()],
                    auth_token_hex: "ab".repeat(16),
                    stream_secret_b64: "AQIDBAUGBwg=".into(),
                })
                .unwrap(),
            ),
        },
        VectorSpec {
            file: "22_req_change_video.cbor",
            bytes: frame(
                22,
                JamFrameType::REQ_CHANGE_VIDEO,
                1_700_000_002_200,
                vec![],
            ),
        },
        VectorSpec {
            file: "23_bye.cbor",
            bytes: frame(23, JamFrameType::BYE, 1_700_000_002_300, vec![]),
        },
        VectorSpec {
            file: "24_sealed_friend_invite.cbor",
            bytes: encode_cbor(&SealedFriendInvitePayload {
                nameplate: "4821".into(),
                host_uid: "host-01".into(),
                host_ed_pub_hex: ed_host.clone(),
                host_x_pub_hex: x_host.clone(),
                host_name: "Alice".into(),
                video_title: "Film.mkv".into(),
                ts_ms: 1_700_000_002_400,
                nonce_hex: "55".repeat(16),
            })
            .unwrap(),
        },
        VectorSpec {
            file: "25_udp_chunk_fragment.cbor",
            bytes: encode_cbor(&UdpChunkFragmentPayload {
                stream_id: "4821".into(),
                offset_bytes: 131_072,
                total_len: 4096,
                frag_idx: 1,
                frag_count: 4,
                data: vec![1, 2, 3, 4],
                eof: false,
            })
            .unwrap(),
        },
        VectorSpec {
            file: "26_ready_check.cbor",
            bytes: frame(
                26,
                JamFrameType::READY_CHECK,
                1_700_000_002_600,
                encode_cbor(&ReadyCheckPayload {
                    check_id: "rc-1".into(),
                    initiated_by: "host-01".into(),
                    active: true,
                    deadline_host_ms: 1_700_000_017_600,
                    ready_peer_ids: vec!["host-01".into()],
                    countdown_start_host_ms: None,
                })
                .unwrap(),
            ),
        },
        VectorSpec {
            file: "27_ready_ack.cbor",
            bytes: frame(
                27,
                JamFrameType::READY_ACK,
                1_700_000_002_700,
                encode_cbor(&ReadyAckPayload {
                    check_id: "rc-1".into(),
                    participant_id: "guest-01".into(),
                    ready: true,
                })
                .unwrap(),
            ),
        },
        VectorSpec {
            file: "28_react_timestamped.cbor",
            bytes: frame(
                28,
                JamFrameType::REACT,
                1_700_000_002_800,
                encode_cbor(&ReactPayload {
                    reaction_id: 88,
                    sender_id: "guest-01".into(),
                    sender_name: "Bob".into(),
                    symbol: "🔥".into(),
                    position_ms: Some(142_500),
                })
                .unwrap(),
            ),
        },
        VectorSpec {
            file: "29_queue_state.cbor",
            bytes: frame(
                29,
                JamFrameType::QUEUE_STATE,
                1_700_000_002_900,
                encode_cbor(&QueueStatePayload {
                    queue_seq: 3,
                    items: vec![SharedQueueItem {
                        item_id: "q-1".into(),
                        title: "NextEpisode.mkv".into(),
                        duration_ms: 1_440_000,
                        added_by_id: "host-01".into(),
                        added_by_name: "Alice".into(),
                        playback_mode: JamQueuePlaybackMode::MODE_A,
                        voter_ids: vec!["host-01".into(), "guest-01".into()],
                        added_seq: 1,
                        external_url: String::new(),
                    }],
                    can_members_add: true,
                    external_url: String::new(),
                })
                .unwrap(),
            ),
        },
        VectorSpec {
            file: "30_queue_op.cbor",
            bytes: frame(
                30,
                JamFrameType::QUEUE_OP,
                1_700_000_003_000,
                encode_cbor(&QueueOpPayload {
                    op: JamQueueOpKind::UPVOTE,
                    item_id: "q-1".into(),
                    title: String::new(),
                    duration_ms: 0,
                    playback_mode: JamQueuePlaybackMode::MODE_B,
                    can_members_add: false,
                    external_url: String::new(),
                })
                .unwrap(),
            ),
        },
        VectorSpec {
            file: "31_scheduled_party.cbor",
            bytes: frame(
                31,
                JamFrameType::SCHEDULED_INVITE,
                1_700_000_003_100,
                encode_cbor(&ScheduledPartyPayload {
                    party_id: "party-1".into(),
                    host_uid: "host-01".into(),
                    host_ed_pub_hex: ed_host.clone(),
                    host_x_pub_hex: x_host.clone(),
                    host_name: "Alice".into(),
                    video_title: "Blade Runner 2049.mkv".into(),
                    scheduled_start_epoch_ms: 1_760_003_600_000,
                    ts_ms: 1_700_000_003_100,
                    nonce_hex: "66".repeat(16),
                })
                .unwrap(),
            ),
        },
        VectorSpec {
            file: "32_presence_heartbeat.cbor",
            bytes: frame(
                32,
                JamFrameType::PRESENCE_HEARTBEAT,
                1_700_000_003_200,
                encode_cbor(&PresenceHeartbeatPayload {
                    sender_ed_pub_hex: ed_host.clone(),
                    ts_ms: 1_700_000_003_200,
                    nonce_hex: "77".repeat(16),
                    online: true,
                })
                .unwrap(),
            ),
        },
        VectorSpec {
            file: "33_draw_stroke.cbor",
            bytes: frame(
                33,
                JamFrameType::DRAW_STROKE,
                1_700_000_003_300,
                encode_cbor(&DrawStrokePayload {
                    stroke_id: "draw-1".into(),
                    sender_id: "host-01".into(),
                    color_idx: 1,
                    stroke_dp: 4.0,
                    points: vec![
                        DrawPoint { x: 0.25, y: 0.25 },
                        DrawPoint { x: 0.75, y: 0.5 },
                    ],
                })
                .unwrap(),
            ),
        },
        VectorSpec {
            file: "34_draw_clear.cbor",
            bytes: frame(34, JamFrameType::DRAW_CLEAR, 1_700_000_003_400, Vec::new()),
        },
        VectorSpec {
            file: "35_voice_state.cbor",
            bytes: frame(
                35,
                JamFrameType::VOICE_STATE,
                1_700_000_003_500,
                encode_cbor(&VoiceStatePayload {
                    participant_id: "guest-01".into(),
                    speaking: true,
                    open_mic: false,
                })
                .unwrap(),
            ),
        },
    ]
}

fn verify_and_reencode_payload(frame: &JamFrame) -> Result<Vec<u8>, gx_jam::error::JamError> {
    let re_payload = match frame.frame_type {
        JamFrameType::HELLO => encode_cbor(&decode_cbor::<HelloPayload>(&frame.payload)?)?,
        JamFrameType::FILE_FP => {
            encode_cbor(&decode_cbor::<FileFingerprintPayload>(&frame.payload)?)?
        }
        JamFrameType::CLOCK_PING => encode_cbor(&decode_cbor::<ClockPingPayload>(&frame.payload)?)?,
        JamFrameType::CLOCK_PONG => encode_cbor(&decode_cbor::<ClockPongPayload>(&frame.payload)?)?,
        JamFrameType::STATE => encode_cbor(&decode_cbor::<RoomStatePayload>(&frame.payload)?)?,
        JamFrameType::REQ_PLAY
        | JamFrameType::REQ_PAUSE
        | JamFrameType::BUFFERING
        | JamFrameType::READY
        | JamFrameType::REQ_CHANGE_VIDEO
        | JamFrameType::DRAW_CLEAR
        | JamFrameType::BYE => {
            assert!(frame.payload.is_empty());
            Vec::new()
        }
        JamFrameType::REQ_SEEK => encode_cbor(&decode_cbor::<ReqSeekPayload>(&frame.payload)?)?,
        JamFrameType::REQ_RATE => encode_cbor(&decode_cbor::<ReqRatePayload>(&frame.payload)?)?,
        JamFrameType::CHAT => encode_cbor(&decode_cbor::<ChatPayload>(&frame.payload)?)?,
        JamFrameType::REACT => encode_cbor(&decode_cbor::<ReactPayload>(&frame.payload)?)?,
        JamFrameType::FRIEND_SAVE => {
            encode_cbor(&decode_cbor::<FriendSavePayload>(&frame.payload)?)?
        }
        JamFrameType::STREAM_META => {
            encode_cbor(&decode_cbor::<StreamMetaPayload>(&frame.payload)?)?
        }
        JamFrameType::STREAM_REQ => {
            encode_cbor(&decode_cbor::<StreamChunkReqPayload>(&frame.payload)?)?
        }
        JamFrameType::STREAM_DATA => {
            encode_cbor(&decode_cbor::<StreamChunkDataPayload>(&frame.payload)?)?
        }
        JamFrameType::STREAM_READY => {
            encode_cbor(&decode_cbor::<StreamReadyPayload>(&frame.payload)?)?
        }
        JamFrameType::SUBTITLE_SHARE => {
            encode_cbor(&decode_cbor::<SubtitleSharePayload>(&frame.payload)?)?
        }
        JamFrameType::DIRECT_OFFER => {
            encode_cbor(&decode_cbor::<DirectOfferPayload>(&frame.payload)?)?
        }
        JamFrameType::UDP_OFFER => encode_cbor(&decode_cbor::<UdpOfferPayload>(&frame.payload)?)?,
        JamFrameType::READY_CHECK => {
            encode_cbor(&decode_cbor::<ReadyCheckPayload>(&frame.payload)?)?
        }
        JamFrameType::READY_ACK => encode_cbor(&decode_cbor::<ReadyAckPayload>(&frame.payload)?)?,
        JamFrameType::QUEUE_STATE => {
            encode_cbor(&decode_cbor::<QueueStatePayload>(&frame.payload)?)?
        }
        JamFrameType::QUEUE_OP => encode_cbor(&decode_cbor::<QueueOpPayload>(&frame.payload)?)?,
        JamFrameType::SCHEDULED_INVITE => {
            encode_cbor(&decode_cbor::<ScheduledPartyPayload>(&frame.payload)?)?
        }
        JamFrameType::PRESENCE_HEARTBEAT => {
            encode_cbor(&decode_cbor::<PresenceHeartbeatPayload>(&frame.payload)?)?
        }
        JamFrameType::DRAW_STROKE => {
            encode_cbor(&decode_cbor::<DrawStrokePayload>(&frame.payload)?)?
        }
        JamFrameType::VOICE_STATE => {
            encode_cbor(&decode_cbor::<VoiceStatePayload>(&frame.payload)?)?
        }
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
}

#[test]
fn golden_jam_wire_vectors_decode_and_reencode_byte_for_byte() {
    let dir = vectors_dir();
    if std::env::var_os("GX_WRITE_JAM_VECTORS").is_some() {
        std::fs::create_dir_all(&dir).expect("create vectors dir");
        for spec in build_all_canonical_vectors() {
            std::fs::write(dir.join(spec.file), &spec.bytes).expect("write vector");
        }
    }

    for spec in build_all_canonical_vectors() {
        let path = dir.join(spec.file);
        let on_disk = std::fs::read(&path)
            .unwrap_or_else(|e| panic!("missing vector {}: {e}", path.display()));
        match spec.file {
            "24_sealed_friend_invite.cbor" => {
                let decoded: SealedFriendInvitePayload =
                    decode_cbor(&on_disk).expect("decode sealed invite");
                let reencoded = encode_cbor(&decoded).expect("reencode sealed invite");
                assert_eq!(reencoded, on_disk, "{}", spec.file);
            }
            "25_udp_chunk_fragment.cbor" => {
                let decoded: UdpChunkFragmentPayload =
                    decode_cbor(&on_disk).expect("decode udp chunk frag");
                let reencoded = encode_cbor(&decoded).expect("reencode udp chunk frag");
                assert_eq!(reencoded, on_disk, "{}", spec.file);
            }
            _ => {
                let decoded: JamFrame = decode_cbor(&on_disk)
                    .unwrap_or_else(|e| panic!("decode {} failed: {e}", spec.file));
                let reencoded = verify_and_reencode_payload(&decoded)
                    .unwrap_or_else(|e| panic!("payload {} failed: {e}", spec.file));
                assert_eq!(reencoded, on_disk, "byte mismatch for {}", spec.file);
            }
        }
    }

    // Document default-value cross-language divergence without changing wire behavior:
    // Rust StreamMetaPayload omits nothing and defaults mime_type to "".
    let default_meta = StreamMetaPayload {
        stream_id: "s1".into(),
        file_size_bytes: 100,
        chunk_size_bytes: 65_536,
        mime_type: String::new(),
        duration_ms: 0,
        title_hint: String::new(),
        resolution_label: String::new(),
        bitrate_bps: 0,
        poster_webp_b64: String::new(),
        stream_limit_reached: false,
        source_peer_id: String::new(),
        external_url: String::new(),
        platform_label: String::new(),
    };
    let dec: StreamMetaPayload = decode_cbor(&encode_cbor(&default_meta).unwrap()).unwrap();
    assert_eq!(dec.mime_type, "");
}
