use chacha20poly1305::{
    aead::{Aead, Payload},
    KeyInit, XChaCha20Poly1305, XNonce,
};
use ed25519_dalek::{Signature, Signer, SigningKey, Verifier, VerifyingKey};
use hkdf::Hkdf;
use rand_core::{OsRng, RngCore};
use sha2::{Digest, Sha256, Sha512};
use x25519_dalek::{PublicKey as X25519PublicKey, StaticSecret as X25519StaticSecret};
use zeroize::Zeroizing;

use crate::code::encode_crockford_base32;
use crate::error::CryptoError;

#[derive(Debug, Clone, uniffi::Record)]
pub struct IdentityKeypair {
    pub ed_pub: Vec<u8>,
    pub ed_priv: Vec<u8>,
    pub x_pub: Vec<u8>,
    pub x_priv: Vec<u8>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct OpenedInvite {
    pub inviter_ed_pub: Vec<u8>,
    pub payload: Vec<u8>,
}

#[uniffi::export]
pub fn generate_identity() -> IdentityKeypair {
    let ed_signing = SigningKey::generate(&mut OsRng);
    let ed_verifying = ed_signing.verifying_key();
    let x_secret = X25519StaticSecret::random_from_rng(OsRng);
    let x_public = X25519PublicKey::from(&x_secret);

    IdentityKeypair {
        ed_pub: ed_verifying.to_bytes().to_vec(),
        ed_priv: ed_signing.to_bytes().to_vec(),
        x_pub: x_public.to_bytes().to_vec(),
        x_priv: x_secret.to_bytes().to_vec(),
    }
}

#[uniffi::export]
pub fn sign_ed25519(ed_priv: Vec<u8>, message: Vec<u8>) -> Result<Vec<u8>, CryptoError> {
    let bytes: [u8; 32] = ed_priv
        .try_into()
        .map_err(|_| CryptoError::InvalidKeyLength)?;
    let signing = SigningKey::from_bytes(&bytes);
    let sig = signing.sign(&message);
    Ok(sig.to_bytes().to_vec())
}

#[uniffi::export]
pub fn verify_ed25519(
    ed_pub: Vec<u8>,
    message: Vec<u8>,
    signature: Vec<u8>,
) -> Result<bool, CryptoError> {
    let pub_bytes: [u8; 32] = ed_pub
        .try_into()
        .map_err(|_| CryptoError::InvalidKeyLength)?;
    let verifying =
        VerifyingKey::from_bytes(&pub_bytes).map_err(|_| CryptoError::InvalidKeyLength)?;
    let sig_bytes: [u8; 64] = signature
        .try_into()
        .map_err(|_| CryptoError::SignatureInvalid)?;
    let sig = Signature::from_bytes(&sig_bytes);
    Ok(verifying.verify(&message, &sig).is_ok())
}

#[uniffi::export]
pub fn compute_friend_id(ed_pub: Vec<u8>) -> Result<String, CryptoError> {
    if ed_pub.len() != 32 {
        return Err(CryptoError::InvalidKeyLength);
    }
    let digest: [u8; 32] = Sha256::digest(&ed_pub).into();
    let b32 = encode_crockford_base32(&digest);
    Ok(b32.chars().take(16).collect())
}

#[uniffi::export]
pub fn compute_mailbox_id(ed_pub: Vec<u8>) -> Result<String, CryptoError> {
    if ed_pub.len() != 32 {
        return Err(CryptoError::InvalidKeyLength);
    }
    let digest: [u8; 32] = Sha256::digest(&ed_pub).into();
    let mut hex = String::with_capacity(64);
    for b in digest {
        use std::fmt::Write;
        let _ = write!(&mut hex, "{b:02x}");
    }
    Ok(hex)
}

#[uniffi::export]
pub fn compute_safety_number(ed_pub_a: Vec<u8>, ed_pub_b: Vec<u8>) -> Result<String, CryptoError> {
    if ed_pub_a.len() != 32 || ed_pub_b.len() != 32 {
        return Err(CryptoError::InvalidKeyLength);
    }
    let (first, second) = if ed_pub_a <= ed_pub_b {
        (&ed_pub_a, &ed_pub_b)
    } else {
        (&ed_pub_b, &ed_pub_a)
    };
    let mut hasher = Sha512::new();
    hasher.update(first);
    hasher.update(second);
    let digest: [u8; 64] = hasher.finalize().into();

    // 6 groups of 5 digits = 30 digits
    let mut out = String::with_capacity(30);
    for i in 0..6 {
        let offset = i * 4;
        let val = u32::from_be_bytes([
            digest[offset],
            digest[offset + 1],
            digest[offset + 2],
            digest[offset + 3],
        ]) % 100_000;
        use std::fmt::Write;
        let _ = write!(&mut out, "{val:05}");
    }
    Ok(out)
}

/// Seals and signs an invite payload to `receiver_x_pub`:
/// - Wire format: `[eph_x_pub(32) || nonce(24) || XChaCha20Poly1305(inviter_ed_pub(32) || sig(64) || payload)]`
/// - Signature is over `"gx-jam-invite-v1|" || eph_x_pub || receiver_x_pub || payload`
#[uniffi::export]
pub fn seal_invite(
    inviter_ed_priv: Vec<u8>,
    receiver_x_pub: Vec<u8>,
    payload: Vec<u8>,
) -> Result<Vec<u8>, CryptoError> {
    let ed_priv_bytes: [u8; 32] = inviter_ed_priv
        .try_into()
        .map_err(|_| CryptoError::InvalidKeyLength)?;
    let recv_x_bytes: [u8; 32] = receiver_x_pub
        .try_into()
        .map_err(|_| CryptoError::InvalidKeyLength)?;

    let signing = SigningKey::from_bytes(&ed_priv_bytes);
    let inviter_ed_pub = signing.verifying_key().to_bytes();

    let eph_secret = X25519StaticSecret::random_from_rng(OsRng);
    let eph_pub = X25519PublicKey::from(&eph_secret);
    let recv_pk = X25519PublicKey::from(recv_x_bytes);

    let shared = Zeroizing::new(eph_secret.diffie_hellman(&recv_pk).to_bytes());

    let mut sig_msg = Vec::with_capacity(17 + 32 + 32 + payload.len());
    sig_msg.extend_from_slice(b"gx-jam-invite-v1|");
    sig_msg.extend_from_slice(eph_pub.as_bytes());
    sig_msg.extend_from_slice(&recv_x_bytes);
    sig_msg.extend_from_slice(&payload);
    let sig = signing.sign(&sig_msg).to_bytes();

    let mut salt = [0u8; 64];
    salt[0..32].copy_from_slice(eph_pub.as_bytes());
    salt[32..64].copy_from_slice(&recv_x_bytes);
    let hk = Hkdf::<Sha256>::new(Some(&salt), &*shared);
    let mut aead_key = Zeroizing::new([0u8; 32]);
    hk.expand(b"gx-jam-v1|invite-seal", &mut *aead_key)
        .map_err(|e| CryptoError::InternalError { msg: e.to_string() })?;

    let mut inner = Vec::with_capacity(32 + 64 + payload.len());
    inner.extend_from_slice(&inviter_ed_pub);
    inner.extend_from_slice(&sig);
    inner.extend_from_slice(&payload);

    let mut nonce_bytes = [0u8; 24];
    OsRng.fill_bytes(&mut nonce_bytes);

    let cipher = XChaCha20Poly1305::new((&*aead_key).into());
    let ciphertext = cipher
        .encrypt(
            XNonce::from_slice(&nonce_bytes),
            Payload {
                msg: &inner,
                aad: eph_pub.as_bytes(),
            },
        )
        .map_err(|_| CryptoError::InternalError {
            msg: "invite seal failed".into(),
        })?;

    let mut out = Vec::with_capacity(32 + 24 + ciphertext.len());
    out.extend_from_slice(eph_pub.as_bytes());
    out.extend_from_slice(&nonce_bytes);
    out.extend_from_slice(&ciphertext);
    Ok(out)
}

#[uniffi::export]
pub fn open_invite(
    receiver_x_priv: Vec<u8>,
    sealed_bytes: Vec<u8>,
) -> Result<OpenedInvite, CryptoError> {
    let recv_x_priv_bytes: [u8; 32] = receiver_x_priv
        .try_into()
        .map_err(|_| CryptoError::InvalidKeyLength)?;
    // Minimum: eph_pub(32) + nonce(24) + ed_pub(32) + sig(64) + tag(16)
    if sealed_bytes.len() < 32 + 24 + 32 + 64 + 16 {
        return Err(CryptoError::DecryptionFailed);
    }

    let mut eph_bytes = [0u8; 32];
    eph_bytes.copy_from_slice(&sealed_bytes[0..32]);
    let nonce = XNonce::from_slice(&sealed_bytes[32..56]);
    let ciphertext = &sealed_bytes[56..];

    let recv_secret = X25519StaticSecret::from(recv_x_priv_bytes);
    let recv_x_pub = X25519PublicKey::from(&recv_secret);
    let eph_pk = X25519PublicKey::from(eph_bytes);

    let shared = Zeroizing::new(recv_secret.diffie_hellman(&eph_pk).to_bytes());
    let mut salt = [0u8; 64];
    salt[0..32].copy_from_slice(&eph_bytes);
    salt[32..64].copy_from_slice(recv_x_pub.as_bytes());
    let hk = Hkdf::<Sha256>::new(Some(&salt), &*shared);
    let mut aead_key = Zeroizing::new([0u8; 32]);
    hk.expand(b"gx-jam-v1|invite-seal", &mut *aead_key)
        .map_err(|e| CryptoError::InternalError { msg: e.to_string() })?;

    let cipher = XChaCha20Poly1305::new((&*aead_key).into());
    let inner = cipher
        .decrypt(
            nonce,
            Payload {
                msg: ciphertext,
                aad: &eph_bytes,
            },
        )
        .map_err(|_| CryptoError::DecryptionFailed)?;

    if inner.len() < 32 + 64 {
        return Err(CryptoError::DecryptionFailed);
    }
    let inviter_ed_pub_bytes: [u8; 32] = inner[0..32]
        .try_into()
        .map_err(|_| CryptoError::DecryptionFailed)?;
    let sig_bytes: [u8; 64] = inner[32..96]
        .try_into()
        .map_err(|_| CryptoError::SignatureInvalid)?;
    let payload = inner[96..].to_vec();

    let verifying = VerifyingKey::from_bytes(&inviter_ed_pub_bytes)
        .map_err(|_| CryptoError::SignatureInvalid)?;
    let sig = Signature::from_bytes(&sig_bytes);

    let mut sig_msg = Vec::with_capacity(17 + 32 + 32 + payload.len());
    sig_msg.extend_from_slice(b"gx-jam-invite-v1|");
    sig_msg.extend_from_slice(&eph_bytes);
    sig_msg.extend_from_slice(recv_x_pub.as_bytes());
    sig_msg.extend_from_slice(&payload);

    verifying
        .verify(&sig_msg, &sig)
        .map_err(|_| CryptoError::SignatureInvalid)?;

    Ok(OpenedInvite {
        inviter_ed_pub: inviter_ed_pub_bytes.to_vec(),
        payload,
    })
}
