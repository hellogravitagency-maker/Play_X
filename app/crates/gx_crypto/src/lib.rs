pub mod channel;
pub mod code;
pub mod error;
pub mod identity;
pub mod noise;
pub mod pake;

uniffi::setup_scaffolding!();

#[cfg(test)]
mod tests {
    use super::*;
    use channel::JamRole;
    use code::{format_code, generate_code_secret, normalize_code};
    use error::CryptoError;
    use identity::{
        compute_friend_id, compute_mailbox_id, compute_safety_number, generate_identity,
        open_invite, seal_invite, sign_ed25519, verify_ed25519,
    };
    use noise::NoiseKkSession;
    use pake::Spake2Session;

    #[test]
    fn crockford_code_generation_and_normalization() {
        let secret = generate_code_secret();
        assert_eq!(secret.len(), 8);
        let formatted = format_code("4821".into(), secret.clone()).unwrap();
        assert!(formatted.starts_with("4821-"));

        // Case-insensitive, spaces, middle dots, O->0, I/L->1
        let parsed = normalize_code(" 4821 · oil2 - k7p2 ".into()).unwrap();
        assert_eq!(parsed.nameplate, "4821");
        assert_eq!(parsed.secret, "0112K7P2");
        assert_eq!(parsed.canonical, "4821-0112-K7P2");

        // Reject wrong lengths or invalid chars like U
        assert!(matches!(
            normalize_code("4821-UUUU-1234".into()),
            Err(CryptoError::InvalidCode)
        ));
        assert!(matches!(
            normalize_code("123".into()),
            Err(CryptoError::InvalidCode)
        ));
    }

    #[test]
    fn spake2_handshake_key_confirmation_and_aead_replay_protection() {
        let nameplate = "4821".to_string();
        let secret = generate_code_secret();

        let host = Spake2Session::new(nameplate.clone(), secret.clone(), JamRole::Host).unwrap();
        let guest = Spake2Session::new(nameplate.clone(), secret.clone(), JamRole::Guest).unwrap();

        let host_msg = host.outbound_message().unwrap();
        let guest_msg = guest.outbound_message().unwrap();

        let host_mac = host.process_peer_message(guest_msg).unwrap();
        let guest_mac = guest.process_peer_message(host_msg).unwrap();

        let host_crypto = host.verify_peer_confirmation(guest_mac).unwrap();
        let guest_crypto = guest.verify_peer_confirmation(host_mac).unwrap();

        assert_eq!(host_crypto.safety_words(), guest_crypto.safety_words());
        assert_eq!(host_crypto.safety_words().len(), 3);

        // Host -> Guest AEAD
        let frame1 = host_crypto.encrypt_frame(b"play@1200".to_vec()).unwrap();
        let frame2 = host_crypto.encrypt_frame(b"seek@4500".to_vec()).unwrap();

        let dec1 = guest_crypto.decrypt_frame(frame1.clone()).unwrap();
        assert_eq!(dec1.seq, 1);
        assert_eq!(dec1.plaintext, b"play@1200");

        // Replay of frame1 must fail
        assert!(matches!(
            guest_crypto.decrypt_frame(frame1),
            Err(CryptoError::ReplayRejected)
        ));

        let dec2 = guest_crypto.decrypt_frame(frame2).unwrap();
        assert_eq!(dec2.seq, 2);
        assert_eq!(dec2.plaintext, b"seek@4500");

        // Guest -> Host AEAD
        let g_frame = guest_crypto.encrypt_frame(b"ready".to_vec()).unwrap();
        let h_dec = host_crypto.decrypt_frame(g_frame).unwrap();
        assert_eq!(h_dec.seq, 1);
        assert_eq!(h_dec.plaintext, b"ready");

        // Wrong-direction key confusion must fail
        let bad_frame = host_crypto.encrypt_frame(b"oops".to_vec()).unwrap();
        assert!(matches!(
            host_crypto.decrypt_frame(bad_frame),
            Err(CryptoError::DecryptionFailed)
        ));
    }

    #[test]
    fn spake2_wrong_secret_fails_key_confirmation() {
        let host = Spake2Session::new("7777".into(), "K7P2QM9X".into(), JamRole::Host).unwrap();
        let guest = Spake2Session::new("7777".into(), "K7P2QM9Y".into(), JamRole::Guest).unwrap();

        let h_msg = host.outbound_message().unwrap();
        let g_msg = guest.outbound_message().unwrap();

        let h_mac = host.process_peer_message(g_msg).unwrap();
        let g_mac = guest.process_peer_message(h_msg).unwrap();

        assert!(matches!(
            host.verify_peer_confirmation(g_mac),
            Err(CryptoError::KeyConfirmationFailed)
        ));
        assert!(matches!(
            guest.verify_peer_confirmation(h_mac),
            Err(CryptoError::KeyConfirmationFailed)
        ));
    }

    #[test]
    fn noise_kk_handshake_establishes_matching_aead_channels() {
        let alice = generate_identity();
        let bob = generate_identity();

        let init = NoiseKkSession::new_initiator(
            alice.x_priv.clone(),
            bob.x_pub.clone(),
            "9102".into(),
            JamRole::Host,
        )
        .unwrap();
        let resp = NoiseKkSession::new_responder(
            bob.x_priv.clone(),
            alice.x_pub.clone(),
            "9102".into(),
            JamRole::Guest,
        )
        .unwrap();

        let m1 = init.write_handshake_message().unwrap();
        resp.read_handshake_message(m1).unwrap();
        let m2 = resp.write_handshake_message().unwrap();
        init.read_handshake_message(m2).unwrap();

        let host_c = init.finish().unwrap();
        let guest_c = resp.finish().unwrap();

        assert_eq!(host_c.safety_words(), guest_c.safety_words());
        let ct = host_c.encrypt_frame(b"friend-jam-hello".to_vec()).unwrap();
        let pt = guest_c.decrypt_frame(ct).unwrap();
        assert_eq!(pt.plaintext, b"friend-jam-hello");
    }

    #[test]
    fn identity_safety_number_and_sealed_invite_roundtrip() {
        let alice = generate_identity();
        let bob = generate_identity();
        let mallory = generate_identity();

        let sn_ab = compute_safety_number(alice.ed_pub.clone(), bob.ed_pub.clone()).unwrap();
        let sn_ba = compute_safety_number(bob.ed_pub.clone(), alice.ed_pub.clone()).unwrap();
        assert_eq!(sn_ab.len(), 30);
        assert_eq!(sn_ab, sn_ba);

        let fid = compute_friend_id(alice.ed_pub.clone()).unwrap();
        assert_eq!(fid.len(), 16);
        let mid = compute_mailbox_id(bob.ed_pub.clone()).unwrap();
        assert_eq!(mid.len(), 64);

        let sig = sign_ed25519(alice.ed_priv.clone(), b"challenge-123".to_vec()).unwrap();
        assert!(
            verify_ed25519(alice.ed_pub.clone(), b"challenge-123".to_vec(), sig.clone()).unwrap()
        );
        assert!(!verify_ed25519(bob.ed_pub.clone(), b"challenge-123".to_vec(), sig).unwrap());

        let payload = br#"{"nameplate":"1042","ts":1733222222}"#.to_vec();
        let sealed =
            seal_invite(alice.ed_priv.clone(), bob.x_pub.clone(), payload.clone()).unwrap();

        // Wrong receiver cannot decrypt
        assert!(matches!(
            open_invite(mallory.x_priv.clone(), sealed.clone()),
            Err(CryptoError::DecryptionFailed)
        ));

        // Intended receiver decrypts and verifies inviter Ed25519 key + payload
        let opened = open_invite(bob.x_priv.clone(), sealed.clone()).unwrap();
        assert_eq!(opened.inviter_ed_pub, alice.ed_pub);
        assert_eq!(opened.payload, payload);

        // Tampered sealed invite ciphertext must fail
        let mut tampered = sealed.clone();
        let last = tampered.len() - 1;
        tampered[last] ^= 0xFF;
        assert!(matches!(
            open_invite(bob.x_priv, tampered),
            Err(CryptoError::DecryptionFailed)
        ));
    }

    #[test]
    fn noise_kk_rejects_impersonator() {
        let alice = generate_identity();
        let bob = generate_identity();
        let eve = generate_identity();

        let init = NoiseKkSession::new_initiator(
            alice.x_priv.clone(),
            bob.x_pub.clone(),
            "3344".into(),
            JamRole::Host,
        )
        .unwrap();
        // Eve pretends to be Bob when talking to Alice
        let eve_resp =
            NoiseKkSession::new_responder(eve.x_priv, alice.x_pub, "3344".into(), JamRole::Guest)
                .unwrap();

        let m1 = init.write_handshake_message().unwrap();
        // Noise KK fails immediately when static key doesn't match
        assert!(matches!(
            eve_resp.read_handshake_message(m1),
            Err(CryptoError::HandshakeFailed)
        ));
    }

    #[test]
    fn aead_rejects_tampered_seq_or_ciphertext() {
        let host = Spake2Session::new("1001".into(), "ABCD1234".into(), JamRole::Host).unwrap();
        let guest = Spake2Session::new("1001".into(), "ABCD1234".into(), JamRole::Guest).unwrap();
        let h_msg = host.outbound_message().unwrap();
        let g_msg = guest.outbound_message().unwrap();
        let h_mac = host.process_peer_message(g_msg).unwrap();
        let g_mac = guest.process_peer_message(h_msg).unwrap();
        let h_c = host.verify_peer_confirmation(g_mac).unwrap();
        let g_c = guest.verify_peer_confirmation(h_mac).unwrap();

        let frame = h_c.encrypt_frame(b"secret".to_vec()).unwrap();
        // Flipping bit 0 of byte 24 turns seq 1 -> 0 -> ReplayRejected
        let mut seq_zero = frame.clone();
        seq_zero[24] ^= 0x01;
        assert!(matches!(
            g_c.decrypt_frame(seq_zero),
            Err(CryptoError::ReplayRejected)
        ));

        // Flipping byte 25 turns seq 1 -> 257 -> passes seq check, fails AEAD AAD check
        let mut tampered_seq = frame.clone();
        tampered_seq[25] ^= 0x01;
        assert!(matches!(
            g_c.decrypt_frame(tampered_seq),
            Err(CryptoError::DecryptionFailed)
        ));

        // Flipping ciphertext byte -> fails Poly1305 tag check
        let mut tampered_ct = frame;
        let last = tampered_ct.len() - 1;
        tampered_ct[last] ^= 0xFF;
        assert!(matches!(
            g_c.decrypt_frame(tampered_ct),
            Err(CryptoError::DecryptionFailed)
        ));
    }

    #[test]
    fn sliding_replay_window_allows_out_of_order_and_rejects_duplicates() {
        use channel::create_stream_cipher;
        let secret = vec![0x42u8; 32];
        let host = create_stream_cipher(JamRole::Host, secret.clone()).unwrap();
        let guest = create_stream_cipher(JamRole::Guest, secret).unwrap();

        let f1 = host.encrypt_frame(b"one".to_vec()).unwrap();
        let f2 = host.encrypt_frame(b"two".to_vec()).unwrap();
        let f3 = host.encrypt_frame(b"three".to_vec()).unwrap();

        // Deliver out of order: 3, 1, 2
        assert_eq!(guest.decrypt_frame(f3.clone()).unwrap().plaintext, b"three");
        assert_eq!(guest.decrypt_frame(f1.clone()).unwrap().plaintext, b"one");
        assert_eq!(guest.decrypt_frame(f2.clone()).unwrap().plaintext, b"two");

        // Replaying any of them must fail
        assert!(matches!(
            guest.decrypt_frame(f1),
            Err(CryptoError::ReplayRejected)
        ));
        assert!(matches!(
            guest.decrypt_frame(f2),
            Err(CryptoError::ReplayRejected)
        ));
        assert!(matches!(
            guest.decrypt_frame(f3),
            Err(CryptoError::ReplayRejected)
        ));
    }
}
