use std::sync::{Arc, Mutex};

use rand_core::{OsRng, RngCore};
use snow::HandshakeState;
use zeroize::{Zeroize, ZeroizeOnDrop, Zeroizing};

use crate::channel::{derive_session_keys, JamRole, JamSessionCrypto};
use crate::error::CryptoError;

const NOISE_PATTERN: &str = "Noise_KK_25519_ChaChaPoly_SHA256";

#[derive(Zeroize, ZeroizeOnDrop)]
struct NoiseSeeds {
    local_seed: [u8; 32],
    remote_seed: Option<[u8; 32]>,
    sent_seed: bool,
}

struct NoiseInner {
    state: HandshakeState,
    role: JamRole,
    is_initiator: bool,
    seeds: NoiseSeeds,
}

#[derive(uniffi::Object)]
pub struct NoiseKkSession {
    inner: Mutex<Option<NoiseInner>>,
}

impl NoiseKkSession {
    fn create(
        my_x_priv: Vec<u8>,
        peer_x_pub: Vec<u8>,
        nameplate: String,
        role: JamRole,
        is_initiator: bool,
    ) -> Result<Self, CryptoError> {
        if my_x_priv.len() != 32 || peer_x_pub.len() != 32 {
            return Err(CryptoError::InvalidKeyLength);
        }
        let prologue = format!("gx-jam-v1|{nameplate}");
        let params: snow::params::NoiseParams = NOISE_PATTERN
            .parse()
            .map_err(|_| CryptoError::HandshakeFailed)?;

        let builder = snow::Builder::new(params)
            .prologue(prologue.as_bytes())
            .local_private_key(&my_x_priv)
            .remote_public_key(&peer_x_pub);

        let state = if is_initiator {
            builder.build_initiator()
        } else {
            builder.build_responder()
        }
        .map_err(|_| CryptoError::HandshakeFailed)?;

        let mut local_seed = [0u8; 32];
        OsRng.fill_bytes(&mut local_seed);

        Ok(Self {
            inner: Mutex::new(Some(NoiseInner {
                state,
                role,
                is_initiator,
                seeds: NoiseSeeds {
                    local_seed,
                    remote_seed: None,
                    sent_seed: false,
                },
            })),
        })
    }
}

#[uniffi::export]
impl NoiseKkSession {
    #[uniffi::constructor]
    pub fn new_initiator(
        my_x_priv: Vec<u8>,
        peer_x_pub: Vec<u8>,
        nameplate: String,
        role: JamRole,
    ) -> Result<Self, CryptoError> {
        Self::create(my_x_priv, peer_x_pub, nameplate, role, true)
    }

    #[uniffi::constructor]
    pub fn new_responder(
        my_x_priv: Vec<u8>,
        peer_x_pub: Vec<u8>,
        nameplate: String,
        role: JamRole,
    ) -> Result<Self, CryptoError> {
        Self::create(my_x_priv, peer_x_pub, nameplate, role, false)
    }

    pub fn write_handshake_message(&self) -> Result<Vec<u8>, CryptoError> {
        let mut guard = self
            .inner
            .lock()
            .map_err(|_| CryptoError::InternalError { msg: "mutex poisoned".into() })?;
        let inner = guard.as_mut().ok_or(CryptoError::HandshakeFailed)?;

        let mut buf = vec![0u8; 256];
        let payload = inner.seeds.local_seed;
        let len = inner
            .state
            .write_message(&payload, &mut buf)
            .map_err(|_| CryptoError::HandshakeFailed)?;
        inner.seeds.sent_seed = true;
        buf.truncate(len);
        Ok(buf)
    }

    pub fn read_handshake_message(&self, msg: Vec<u8>) -> Result<(), CryptoError> {
        let mut guard = self
            .inner
            .lock()
            .map_err(|_| CryptoError::InternalError { msg: "mutex poisoned".into() })?;
        let inner = guard.as_mut().ok_or(CryptoError::HandshakeFailed)?;

        let mut payload_buf = Zeroizing::new(vec![0u8; 256]);
        let len = inner
            .state
            .read_message(&msg, &mut payload_buf)
            .map_err(|_| CryptoError::HandshakeFailed)?;
        if len != 32 {
            return Err(CryptoError::HandshakeFailed);
        }
        let mut remote = [0u8; 32];
        remote.copy_from_slice(&payload_buf[..32]);
        inner.seeds.remote_seed = Some(remote);
        Ok(())
    }

    pub fn finish(&self) -> Result<Arc<JamSessionCrypto>, CryptoError> {
        let mut guard = self
            .inner
            .lock()
            .map_err(|_| CryptoError::InternalError { msg: "mutex poisoned".into() })?;
        let inner = guard.take().ok_or(CryptoError::HandshakeFailed)?;

        if !inner.state.is_handshake_finished() || !inner.seeds.sent_seed {
            return Err(CryptoError::HandshakeFailed);
        }
        let remote_seed = inner.seeds.remote_seed.ok_or(CryptoError::HandshakeFailed)?;
        let hs_hash_slice = inner.state.get_handshake_hash();
        if hs_hash_slice.len() != 32 {
            return Err(CryptoError::HandshakeFailed);
        }
        let mut hs_hash = [0u8; 32];
        hs_hash.copy_from_slice(hs_hash_slice);

        let mut ikm = Zeroizing::new([0u8; 64]);
        if inner.is_initiator {
            ikm[0..32].copy_from_slice(&inner.seeds.local_seed);
            ikm[32..64].copy_from_slice(&remote_seed);
        } else {
            ikm[0..32].copy_from_slice(&remote_seed);
            ikm[32..64].copy_from_slice(&inner.seeds.local_seed);
        }

        let keys = derive_session_keys(&*ikm, &hs_hash)?;
        Ok(Arc::new(JamSessionCrypto::from_keys(inner.role, &keys)))
    }
}
