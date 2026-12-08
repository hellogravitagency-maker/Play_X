use std::collections::BTreeSet;

use gx_crypto::channel::{create_stream_cipher, derive_session_keys, JamRole};
use gx_crypto::code::generate_code_secret;
use gx_crypto::error::CryptoError;
use gx_crypto::identity::generate_identity;
use gx_crypto::noise::NoiseKkSession;
use gx_crypto::pake::Spake2Session;
use proptest::prelude::*;

#[test]
fn spake2_pairing_succeeds_with_right_code() {
    let nameplate = "4821".to_string();
    let secret = generate_code_secret();

    let host = Spake2Session::new(nameplate.clone(), secret.clone(), JamRole::Host).unwrap();
    let guest = Spake2Session::new(nameplate, secret, JamRole::Guest).unwrap();

    let host_msg = host.outbound_message().unwrap();
    let guest_msg = guest.outbound_message().unwrap();

    let host_confirm = host.process_peer_message(guest_msg).unwrap();
    let guest_confirm = guest.process_peer_message(host_msg).unwrap();

    let host_crypto = host.verify_peer_confirmation(guest_confirm).unwrap();
    let guest_crypto = guest.verify_peer_confirmation(host_confirm).unwrap();

    assert_eq!(host_crypto.safety_words(), guest_crypto.safety_words());
    assert_eq!(host_crypto.safety_words().len(), 3);

    let frame = host_crypto.encrypt_frame(b"play@42000".to_vec()).unwrap();
    let decrypted = guest_crypto.decrypt_frame(frame).unwrap();
    assert_eq!(decrypted.seq, 1);
    assert_eq!(decrypted.plaintext, b"play@42000");

    let reply = guest_crypto.encrypt_frame(b"ready".to_vec()).unwrap();
    let reply_dec = host_crypto.decrypt_frame(reply).unwrap();
    assert_eq!(reply_dec.seq, 1);
    assert_eq!(reply_dec.plaintext, b"ready");
}

#[test]
fn spake2_wrong_code_fails_key_confirmation_cleanly() {
    let nameplate = "9104".to_string();
    let host_secret = generate_code_secret();
    let wrong_secret = if host_secret == "AAAA-BBBB" {
        "CCCC-DDDD".to_string()
    } else {
        "AAAA-BBBB".to_string()
    };

    let host = Spake2Session::new(nameplate.clone(), host_secret, JamRole::Host).unwrap();
    let guest = Spake2Session::new(nameplate, wrong_secret, JamRole::Guest).unwrap();

    let host_msg = host.outbound_message().unwrap();
    let guest_msg = guest.outbound_message().unwrap();

    let host_confirm = host.process_peer_message(guest_msg).unwrap();
    let guest_confirm = guest.process_peer_message(host_msg).unwrap();

    assert!(matches!(
        host.verify_peer_confirmation(guest_confirm),
        Err(CryptoError::KeyConfirmationFailed)
    ));
    assert!(matches!(
        guest.verify_peer_confirmation(host_confirm),
        Err(CryptoError::KeyConfirmationFailed)
    ));
}

#[test]
fn spake2_tampered_key_confirmation_mac_is_rejected() {
    let nameplate = "2244".to_string();
    let secret = generate_code_secret();

    let host = Spake2Session::new(nameplate.clone(), secret.clone(), JamRole::Host).unwrap();
    let guest = Spake2Session::new(nameplate, secret, JamRole::Guest).unwrap();

    let host_msg = host.outbound_message().unwrap();
    let guest_msg = guest.outbound_message().unwrap();

    let _host_confirm = host.process_peer_message(guest_msg).unwrap();
    let mut guest_confirm = guest.process_peer_message(host_msg).unwrap();
    guest_confirm[0] ^= 0xFF;

    assert!(matches!(
        host.verify_peer_confirmation(guest_confirm),
        Err(CryptoError::KeyConfirmationFailed)
    ));
}

#[test]
fn noise_kk_succeeds_with_correct_static_keys_and_fails_with_wrong_key() {
    let host_id = generate_identity();
    let guest_id = generate_identity();
    let impostor_id = generate_identity();

    // Valid static keys succeed
    let host = NoiseKkSession::new_initiator(
        host_id.x_priv.clone(),
        guest_id.x_pub.clone(),
        "7731".to_string(),
        JamRole::Host,
    )
    .unwrap();
    let guest = NoiseKkSession::new_responder(
        guest_id.x_priv.clone(),
        host_id.x_pub.clone(),
        "7731".to_string(),
        JamRole::Guest,
    )
    .unwrap();

    let msg1 = host.write_handshake_message().unwrap();
    guest.read_handshake_message(msg1).unwrap();
    let msg2 = guest.write_handshake_message().unwrap();
    host.read_handshake_message(msg2).unwrap();

    let host_crypto = host.finish().unwrap();
    let guest_crypto = guest.finish().unwrap();
    assert_eq!(host_crypto.safety_words(), guest_crypto.safety_words());

    let pkt = host_crypto.encrypt_frame(b"noise-kk-ok".to_vec()).unwrap();
    assert_eq!(
        guest_crypto.decrypt_frame(pkt).unwrap().plaintext,
        b"noise-kk-ok"
    );

    // Wrong static peer key fails cleanly
    let bad_host = NoiseKkSession::new_initiator(
        host_id.x_priv,
        impostor_id.x_pub,
        "7731".to_string(),
        JamRole::Host,
    )
    .unwrap();
    let good_guest = NoiseKkSession::new_responder(
        guest_id.x_priv,
        host_id.x_pub,
        "7731".to_string(),
        JamRole::Guest,
    )
    .unwrap();

    let bad_msg1 = bad_host.write_handshake_message().unwrap();
    assert!(matches!(
        good_guest.read_handshake_message(bad_msg1),
        Err(CryptoError::HandshakeFailed)
    ));
}

#[test]
fn hkdf_yields_four_distinct_subkeys() {
    let ikm = b"shared-secret-material-32-bytes!";
    let transcript = [0xA5u8; 32];

    let keys = derive_session_keys(ikm, &transcript).unwrap();
    let all = [
        keys.k_confirm,
        keys.k_host_to_guest,
        keys.k_guest_to_host,
        keys.k_sas,
    ];

    for (i, k) in all.iter().enumerate() {
        assert_ne!(k, &[0u8; 32], "subkey {i} must not be all zeroes");
        for (j, other) in all.iter().enumerate() {
            if i != j {
                assert_ne!(k, other, "subkeys {i} and {j} must be distinct");
            }
        }
    }

    // Domain/transcript separation check
    let mut alt_transcript = transcript;
    alt_transcript[0] ^= 1;
    let alt_keys = derive_session_keys(ikm, &alt_transcript).unwrap();
    assert_ne!(keys.k_confirm, alt_keys.k_confirm);
    assert_ne!(keys.k_host_to_guest, alt_keys.k_host_to_guest);
    assert_ne!(keys.k_guest_to_host, alt_keys.k_guest_to_host);
    assert_ne!(keys.k_sas, alt_keys.k_sas);
}

#[test]
fn replay_window_8192_accepts_reordered_and_rejects_duplicates_and_old() {
    let secret = vec![0x5Cu8; 32];
    let sender = create_stream_cipher(JamRole::Host, secret.clone()).unwrap();
    let receiver = create_stream_cipher(JamRole::Guest, secret).unwrap();

    // Generate 8194 sequential frames (seq 1..=8194)
    let mut frames = Vec::with_capacity(8194);
    for seq in 1..=8194u32 {
        frames.push(sender.encrypt_frame(seq.to_le_bytes().to_vec()).unwrap());
    }

    // Deliver frame 8192 first -> sets last_recv_seq = 8192
    assert_eq!(
        receiver.decrypt_frame(frames[8191].clone()).unwrap().seq,
        8192
    );

    // Seq 1 has diff = 8192 - 1 = 8191 (< 8192): inside window -> accepted!
    assert_eq!(receiver.decrypt_frame(frames[0].clone()).unwrap().seq, 1);
    // Duplicate of seq 1 -> rejected
    assert!(matches!(
        receiver.decrypt_frame(frames[0].clone()),
        Err(CryptoError::ReplayRejected)
    ));
    // Duplicate of head seq 8192 -> rejected
    assert!(matches!(
        receiver.decrypt_frame(frames[8191].clone()),
        Err(CryptoError::ReplayRejected)
    ));

    // Advance head to 8194 (index 8193)
    assert_eq!(
        receiver.decrypt_frame(frames[8193].clone()).unwrap().seq,
        8194
    );

    // Seq 2 has diff = 8194 - 2 = 8192 (>= 8192): strictly older than window -> rejected!
    assert!(matches!(
        receiver.decrypt_frame(frames[1].clone()),
        Err(CryptoError::ReplayRejected)
    ));

    // Seq 3 has diff = 8194 - 3 = 8191 (< 8192): exact oldest slot inside window -> accepted!
    assert_eq!(receiver.decrypt_frame(frames[2].clone()).unwrap().seq, 3);
    // Duplicate of seq 3 -> rejected
    assert!(matches!(
        receiver.decrypt_frame(frames[2].clone()),
        Err(CryptoError::ReplayRejected)
    ));

    // Reordered interior word-boundary frames (64, 65, 4096, 8193) -> accepted once, rejected on replay
    for idx in [63usize, 64, 4095, 8192] {
        let dec = receiver.decrypt_frame(frames[idx].clone()).unwrap();
        assert_eq!(dec.seq, (idx + 1) as u64);
        assert!(matches!(
            receiver.decrypt_frame(frames[idx].clone()),
            Err(CryptoError::ReplayRejected)
        ));
    }
}

#[test]
fn tampered_ciphertext_wrong_seq_aad_and_truncated_frames_error_safely() {
    let secret = vec![0x99u8; 32];
    let sender = create_stream_cipher(JamRole::Host, secret.clone()).unwrap();
    let receiver = create_stream_cipher(JamRole::Guest, secret).unwrap();

    let f1 = sender.encrypt_frame(b"first".to_vec()).unwrap();
    assert_eq!(receiver.decrypt_frame(f1).unwrap().seq, 1);

    let valid_f2 = sender.encrypt_frame(b"second-payload".to_vec()).unwrap();

    // Every truncated length must return Err without panicking
    for len in 0..valid_f2.len() {
        let trunc = valid_f2[..len].to_vec();
        assert!(
            receiver.decrypt_frame(trunc).is_err(),
            "len={len} should fail"
        );
    }

    // Wrong seq in AAD/header (seq 2 -> 258, above last_recv_seq=1) fails AEAD, doesn't poison seq 2 or 258
    let mut wrong_seq = valid_f2.clone();
    wrong_seq[25] ^= 0x01;
    assert!(matches!(
        receiver.decrypt_frame(wrong_seq),
        Err(CryptoError::DecryptionFailed)
    ));

    // Tampered Poly1305 tag fails AEAD without marking seq 2 consumed
    let mut tampered_tag = valid_f2.clone();
    let last = tampered_tag.len() - 1;
    tampered_tag[last] ^= 0x80;
    assert!(matches!(
        receiver.decrypt_frame(tampered_tag),
        Err(CryptoError::DecryptionFailed)
    ));

    // Tampered nonce fails AEAD without marking seq 2 consumed
    let mut tampered_nonce = valid_f2.clone();
    tampered_nonce[0] ^= 0x01;
    assert!(matches!(
        receiver.decrypt_frame(tampered_nonce),
        Err(CryptoError::DecryptionFailed)
    ));

    // seq == 0 fails ReplayRejected
    let mut zero_seq = valid_f2.clone();
    zero_seq[24..32].fill(0);
    assert!(matches!(
        receiver.decrypt_frame(zero_seq),
        Err(CryptoError::ReplayRejected)
    ));

    // Authentic frame 2 still succeeds cleanly after all rejected tampering attempts
    let dec = receiver.decrypt_frame(valid_f2).unwrap();
    assert_eq!(dec.seq, 2);
    assert_eq!(dec.plaintext, b"second-payload");
}

proptest! {
    #![proptest_config(ProptestConfig::with_cases(32))]

    #[test]
    fn prop_replay_window_accepts_any_permutation_within_8192(
        n in 1usize..=8192,
        seed in any::<u64>(),
    ) {
        let secret = vec![0x33u8; 32];
        let sender = create_stream_cipher(JamRole::Host, secret.clone()).unwrap();
        let receiver = create_stream_cipher(JamRole::Guest, secret).unwrap();

        let mut frames = Vec::with_capacity(n);
        for i in 1..=n {
            frames.push(sender.encrypt_frame(i.to_le_bytes().to_vec()).unwrap());
        }

        // Deterministic Fisher-Yates shuffle driven by proptest seed
        let mut order: Vec<usize> = (0..n).collect();
        let mut x = seed ^ 0x9E37_79B9_7F4A_7C15;
        for i in (1..n).rev() {
            x ^= x << 13;
            x ^= x >> 7;
            x ^= x << 17;
            let j = (x as usize) % (i + 1);
            order.swap(i, j);
        }

        for &idx in &order {
            let dec = receiver.decrypt_frame(frames[idx].clone()).unwrap();
            prop_assert_eq!(dec.seq, (idx + 1) as u64);
        }
        // Replaying a sample must always be rejected
        for &idx in order.iter().step_by((n / 16).max(1)) {
            let res = receiver.decrypt_frame(frames[idx].clone());
            prop_assert!(matches!(res, Err(CryptoError::ReplayRejected)));
        }
    }

    #[test]
    fn prop_replay_window_matches_reference_model_for_arbitrary_arrivals(
        arrivals in proptest::collection::vec(1usize..=10_000, 1..400),
    ) {
        let max_seq_needed = arrivals.iter().copied().max().unwrap_or(1);
        let secret = vec![0x7Au8; 32];
        let sender = create_stream_cipher(JamRole::Host, secret.clone()).unwrap();
        let receiver = create_stream_cipher(JamRole::Guest, secret).unwrap();

        let mut frames = Vec::with_capacity(max_seq_needed);
        for i in 1..=max_seq_needed {
            frames.push(sender.encrypt_frame(i.to_le_bytes().to_vec()).unwrap());
        }

        let mut max_seen: u64 = 0;
        let mut accepted = BTreeSet::new();

        for seq_idx in arrivals {
            let seq = seq_idx as u64;
            let expect_ok = !accepted.contains(&seq) && (seq > max_seen || max_seen - seq < 8192);
            let res = receiver.decrypt_frame(frames[seq_idx - 1].clone());
            if expect_ok {
                let dec = res.unwrap();
                prop_assert_eq!(dec.seq, seq);
                if seq > max_seen {
                    max_seen = seq;
                }
                accepted.insert(seq);
            } else {
                prop_assert!(matches!(res, Err(CryptoError::ReplayRejected)));
            }
        }
    }

    #[test]
    fn prop_arbitrary_frame_bytes_never_panic(data in any::<Vec<u8>>()) {
        let cipher = create_stream_cipher(JamRole::Guest, vec![0x11u8; 32]).unwrap();
        prop_assert!(cipher.decrypt_frame(data).is_err());
    }
}
