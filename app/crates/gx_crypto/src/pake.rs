use std::sync::{Arc, Mutex};

use hmac::{Hmac, Mac};
use sha2::{Digest, Sha256};
use spake2::{Ed25519Group, Identity, Password, Spake2};
use zeroize::Zeroizing;

use crate::channel::{derive_session_keys, DerivedKeys, JamRole, JamSessionCrypto};
use crate::code::normalize_code;
use crate::error::CryptoError;

type HmacSha256 = Hmac<Sha256>;

enum Spake2Phase {
    Init {
        state: Spake2<Ed25519Group>,
        outbound_msg: Vec<u8>,
        nameplate: String,
        role: JamRole,
    },
    AwaitingConfirm {
        keys: DerivedKeys,
        transcript_hash: [u8; 32],
        role: JamRole,
    },
    Done,
}

#[derive(uniffi::Object)]
pub struct Spake2Session {
    phase: Mutex<Spake2Phase>,
}

#[uniffi::export]
impl Spake2Session {
    #[uniffi::constructor]
    pub fn new(nameplate: String, secret: String, role: JamRole) -> Result<Self, CryptoError> {
        let normalized = normalize_code(format!("{nameplate}{secret}"))?;
        let identity_str = format!("gx-jam-v1|{}", normalized.nameplate);
        let (state, outbound_msg) = Spake2::<Ed25519Group>::start_symmetric(
            &Password::new(normalized.secret.as_bytes()),
            &Identity::new(identity_str.as_bytes()),
        );
        Ok(Self {
            phase: Mutex::new(Spake2Phase::Init {
                state,
                outbound_msg,
                nameplate: normalized.nameplate,
                role,
            }),
        })
    }

    pub fn outbound_message(&self) -> Result<Vec<u8>, CryptoError> {
        let guard = self
            .phase
            .lock()
            .map_err(|_| CryptoError::InternalError { msg: "mutex poisoned".into() })?;
        match &*guard {
            Spake2Phase::Init { outbound_msg, .. } => Ok(outbound_msg.clone()),
            _ => Err(CryptoError::HandshakeFailed),
        }
    }

    pub fn process_peer_message(&self, peer_msg: Vec<u8>) -> Result<Vec<u8>, CryptoError> {
        let mut guard = self
            .phase
            .lock()
            .map_err(|_| CryptoError::InternalError { msg: "mutex poisoned".into() })?;
        let current = std::mem::replace(&mut *guard, Spake2Phase::Done);

        let (state, outbound_msg, nameplate, role) = match current {
            Spake2Phase::Init {
                state,
                outbound_msg,
                nameplate,
                role,
            } => (state, outbound_msg, nameplate, role),
            _ => return Err(CryptoError::HandshakeFailed),
        };

        let shared_secret = Zeroizing::new(
            state
                .finish(&peer_msg)
                .map_err(|_| CryptoError::HandshakeFailed)?,
        );

        let (host_msg, guest_msg) = match role {
            JamRole::Host => (&outbound_msg, &peer_msg),
            JamRole::Guest => (&peer_msg, &outbound_msg),
        };

        let mut hasher = Sha256::new();
        hasher.update(b"gx-jam-v1|");
        hasher.update(nameplate.as_bytes());
        hasher.update(b"|");
        hasher.update((host_msg.len() as u32).to_le_bytes());
        hasher.update(host_msg);
        hasher.update((guest_msg.len() as u32).to_le_bytes());
        hasher.update(guest_msg);
        let transcript_hash: [u8; 32] = hasher.finalize().into();

        let keys = derive_session_keys(&shared_secret, &transcript_hash)?;
        let confirm_mac = compute_confirm_mac(&keys.k_confirm, role, &transcript_hash)?;

        *guard = Spake2Phase::AwaitingConfirm {
            keys,
            transcript_hash,
            role,
        };
        Ok(confirm_mac)
    }

    pub fn verify_peer_confirmation(
        &self,
        peer_confirm_mac: Vec<u8>,
    ) -> Result<Arc<JamSessionCrypto>, CryptoError> {
        let mut guard = self
            .phase
            .lock()
            .map_err(|_| CryptoError::InternalError { msg: "mutex poisoned".into() })?;
        let current = std::mem::replace(&mut *guard, Spake2Phase::Done);

        let (keys, transcript_hash, role) = match current {
            Spake2Phase::AwaitingConfirm {
                keys,
                transcript_hash,
                role,
            } => (keys, transcript_hash, role),
            _ => return Err(CryptoError::HandshakeFailed),
        };

        let mut mac = HmacSha256::new_from_slice(&keys.k_confirm)
            .map_err(|e| CryptoError::InternalError { msg: e.to_string() })?;
        mac.update(role.peer().label());
        mac.update(&transcript_hash);
        mac.verify_slice(&peer_confirm_mac)
            .map_err(|_| CryptoError::KeyConfirmationFailed)?;

        Ok(Arc::new(JamSessionCrypto::from_keys(role, &keys)))
    }
}

fn compute_confirm_mac(
    k_confirm: &[u8; 32],
    role: JamRole,
    transcript_hash: &[u8; 32],
) -> Result<Vec<u8>, CryptoError> {
    let mut mac = HmacSha256::new_from_slice(k_confirm)
        .map_err(|e| CryptoError::InternalError { msg: e.to_string() })?;
    mac.update(role.label());
    mac.update(transcript_hash);
    Ok(mac.finalize().into_bytes().to_vec())
}
