use std::sync::{Arc, Mutex};

use chacha20poly1305::{
    aead::{Aead, Payload},
    KeyInit, XChaCha20Poly1305, XNonce,
};
use hkdf::Hkdf;
use rand_core::{OsRng, RngCore};
use sha2::Sha256;
use zeroize::{Zeroize, ZeroizeOnDrop, Zeroizing};

use crate::error::CryptoError;

const REPLAY_WORDS: usize = 128; // 128 * 64 = 8192-frame sliding replay window (handles multi-chunk UDP bursts)
const REPLAY_WINDOW_SIZE: u64 = (REPLAY_WORDS * 64) as u64;

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum JamRole {
    Host,
    Guest,
}

impl JamRole {
    pub fn label(self) -> &'static [u8] {
        match self {
            JamRole::Host => b"host",
            JamRole::Guest => b"guest",
        }
    }

    pub fn peer(self) -> Self {
        match self {
            JamRole::Host => JamRole::Guest,
            JamRole::Guest => JamRole::Host,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct DecryptedFrame {
    pub seq: u64,
    pub plaintext: Vec<u8>,
}

#[derive(Zeroize, ZeroizeOnDrop)]
pub struct DerivedKeys {
    pub k_confirm: [u8; 32],
    pub k_host_to_guest: [u8; 32],
    pub k_guest_to_host: [u8; 32],
    pub k_sas: [u8; 32],
}

pub fn derive_session_keys(
    ikm: &[u8],
    transcript_hash: &[u8; 32],
) -> Result<DerivedKeys, CryptoError> {
    let hk = Hkdf::<Sha256>::new(Some(transcript_hash), ikm);
    let mut k_confirm = [0u8; 32];
    let mut k_host_to_guest = [0u8; 32];
    let mut k_guest_to_host = [0u8; 32];
    let mut k_sas = [0u8; 32];

    hk.expand(b"gx-jam-v1|confirm", &mut k_confirm)
        .map_err(|e| CryptoError::InternalError { msg: e.to_string() })?;
    hk.expand(b"gx-jam-v1|host-to-guest", &mut k_host_to_guest)
        .map_err(|e| CryptoError::InternalError { msg: e.to_string() })?;
    hk.expand(b"gx-jam-v1|guest-to-host", &mut k_guest_to_host)
        .map_err(|e| CryptoError::InternalError { msg: e.to_string() })?;
    hk.expand(b"gx-jam-v1|sas", &mut k_sas)
        .map_err(|e| CryptoError::InternalError { msg: e.to_string() })?;

    Ok(DerivedKeys {
        k_confirm,
        k_host_to_guest,
        k_guest_to_host,
        k_sas,
    })
}

const SAS_WORDS: [&str; 256] = [
    "amber", "anchor", "apple", "apron", "arch", "arrow", "aspen", "atlas", "autumn", "badge",
    "baker", "bamboo", "banjo", "barley", "barrel", "basin", "beacon", "beaver", "bison", "blade",
    "blazer", "bloom", "bluff", "bolt", "bonfire", "boulder", "branch", "brass", "breeze", "brick",
    "bridge", "bright", "brook", "bubble", "bucket", "buck", "budget", "buffalo", "bugle", "cabin",
    "cable", "cactus", "canyon", "canvas", "caper", "carbon", "cargo", "carpet", "castle", "cedar",
    "cello", "chalk", "champ", "charm", "chase", "cherry", "chest", "chime", "cider", "cinder",
    "circle", "citrus", "claim", "clamp", "cliff", "climb", "cloak", "clock", "cloud", "clover",
    "coach", "coast", "cobalt", "cobra", "coffee", "coil", "comet", "compass", "condor", "copper",
    "coral", "corner", "cosmic", "cotton", "cougar", "cover", "coyote", "craft", "crane", "crater",
    "creek", "crest", "cricket", "crimson", "cross", "crown", "cruise", "crystal", "current",
    "custom", "cypress", "dagger", "daisy", "dance", "dawn", "delta", "desert", "detail",
    "diamond", "dingo", "disco", "dock", "dolphin", "domino", "donkey", "dove", "dragon", "drift",
    "drum", "dune", "eagle", "earth", "echo", "eclipse", "edge", "elder", "ember", "emerald",
    "engine", "epoch", "equinox", "falcon", "fable", "feather", "fern", "ferry", "festival",
    "fiber", "field", "figure", "finch", "fjord", "flame", "flash", "fleet", "flint", "flora",
    "flute", "focus", "forest", "forge", "fossil", "fountain", "fox", "frost", "fruit", "galaxy",
    "garden", "garnet", "gazelle", "gecko", "geyser", "ghost", "giant", "ginger", "glacier",
    "glade", "glass", "gleam", "glider", "globe", "glow", "granite", "grape", "gravel", "gravity",
    "griffin", "grove", "guitar", "gull", "hammer", "harbor", "harvest", "haven", "hawk", "hazel",
    "hearth", "heather", "helmet", "heron", "hickory", "horizon", "hornet", "hound", "humming",
    "iceberg", "igloo", "indigo", "inkwell", "iris", "iron", "island", "ivory", "jacket", "jade",
    "jaguar", "jasper", "javelin", "jay", "jester", "jigsaw", "jockey", "journey", "juniper",
    "kayak", "kestrel", "kettle", "key", "king", "kite", "kitten", "knight", "koala", "lagoon",
    "lantern", "lapis", "lark", "laser", "laurel", "lava", "leaf", "legend", "lemon", "leopard",
    "level", "liberty", "lilac", "linden", "lion", "lizard", "llama", "lobster", "lodge", "lotus",
    "lumber", "lunar", "lynx", "lyric", "magnet", "magpie", "mahogany", "maize", "mammoth",
    "mango", "mantis", "maple",
];

pub(crate) fn derive_safety_words(k_sas: &[u8; 32]) -> Vec<String> {
    vec![
        SAS_WORDS[k_sas[0] as usize].to_string(),
        SAS_WORDS[k_sas[1] as usize].to_string(),
        SAS_WORDS[k_sas[2] as usize].to_string(),
    ]
}

#[derive(Zeroize, ZeroizeOnDrop)]
struct ChannelState {
    send_key: [u8; 32],
    recv_key: [u8; 32],
    send_seq: u64,
    last_recv_seq: u64,
    replay_bitmap: [u64; REPLAY_WORDS],
}

impl ChannelState {
    fn check_replay(&self, seq: u64) -> bool {
        if seq == 0 {
            return false;
        }
        if seq > self.last_recv_seq {
            return true;
        }
        let diff = self.last_recv_seq - seq;
        if diff >= REPLAY_WINDOW_SIZE {
            return false;
        }
        let word = (diff / 64) as usize;
        let bit = diff % 64;
        (self.replay_bitmap[word] & (1u64 << bit)) == 0
    }

    fn mark_accepted(&mut self, seq: u64) {
        if seq > self.last_recv_seq {
            let shift = seq - self.last_recv_seq;
            if shift >= REPLAY_WINDOW_SIZE {
                self.replay_bitmap = [0u64; REPLAY_WORDS];
            } else {
                let word_shift = (shift / 64) as usize;
                let bit_shift = (shift % 64) as u32;
                let mut next = [0u64; REPLAY_WORDS];
                for (i, slot) in next
                    .iter_mut()
                    .enumerate()
                    .take(REPLAY_WORDS)
                    .skip(word_shift)
                {
                    let mut val = self.replay_bitmap[i - word_shift] << bit_shift;
                    if bit_shift > 0 && i > word_shift {
                        val |= self.replay_bitmap[i - word_shift - 1] >> (64 - bit_shift);
                    }
                    *slot = val;
                }
                self.replay_bitmap = next;
            }
            self.last_recv_seq = seq;
            self.replay_bitmap[0] |= 1u64;
        } else {
            let diff = self.last_recv_seq - seq;
            if diff < REPLAY_WINDOW_SIZE {
                let word = (diff / 64) as usize;
                let bit = diff % 64;
                self.replay_bitmap[word] |= 1u64 << bit;
            }
        }
    }
}

#[derive(uniffi::Object)]
pub struct JamSessionCrypto {
    state: Mutex<ChannelState>,
    safety_words_list: Vec<String>,
}

impl JamSessionCrypto {
    pub(crate) fn from_keys(role: JamRole, keys: &DerivedKeys) -> Self {
        let (send_key, recv_key) = match role {
            JamRole::Host => (keys.k_host_to_guest, keys.k_guest_to_host),
            JamRole::Guest => (keys.k_guest_to_host, keys.k_host_to_guest),
        };
        let words = derive_safety_words(&keys.k_sas);
        Self {
            state: Mutex::new(ChannelState {
                send_key,
                recv_key,
                send_seq: 0,
                last_recv_seq: 0,
                replay_bitmap: [0u64; REPLAY_WORDS],
            }),
            safety_words_list: words,
        }
    }

    pub fn from_stream_secret(role: JamRole, shared_secret: &[u8]) -> Result<Self, CryptoError> {
        if shared_secret.len() < 16 {
            return Err(CryptoError::InvalidKeyLength);
        }
        let hk = Hkdf::<Sha256>::new(Some(b"gx-jam-v1|direct-stream"), shared_secret);
        let mut k_h2g = [0u8; 32];
        let mut k_g2h = [0u8; 32];
        hk.expand(b"gx-jam-v1|stream-h2g", &mut k_h2g)
            .map_err(|e| CryptoError::InternalError { msg: e.to_string() })?;
        hk.expand(b"gx-jam-v1|stream-g2h", &mut k_g2h)
            .map_err(|e| CryptoError::InternalError { msg: e.to_string() })?;
        let (send_key, recv_key) = match role {
            JamRole::Host => (k_h2g, k_g2h),
            JamRole::Guest => (k_g2h, k_h2g),
        };
        Ok(Self {
            state: Mutex::new(ChannelState {
                send_key,
                recv_key,
                send_seq: 0,
                last_recv_seq: 0,
                replay_bitmap: [0u64; REPLAY_WORDS],
            }),
            safety_words_list: Vec::new(),
        })
    }
}

#[uniffi::export]
pub fn create_stream_cipher(
    role: JamRole,
    shared_secret: Vec<u8>,
) -> Result<Arc<JamSessionCrypto>, CryptoError> {
    JamSessionCrypto::from_stream_secret(role, &shared_secret).map(Arc::new)
}

#[uniffi::export]
impl JamSessionCrypto {
    pub fn safety_words(&self) -> Vec<String> {
        self.safety_words_list.clone()
    }

    pub fn encrypt_frame(&self, plaintext: Vec<u8>) -> Result<Vec<u8>, CryptoError> {
        let mut st = self.state.lock().map_err(|_| CryptoError::InternalError {
            msg: "mutex poisoned".into(),
        })?;

        let next_seq = st
            .send_seq
            .checked_add(1)
            .ok_or_else(|| CryptoError::InternalError {
                msg: "seq overflow".into(),
            })?;
        st.send_seq = next_seq;

        let mut nonce_bytes = [0u8; 24];
        OsRng.fill_bytes(&mut nonce_bytes);

        let key_copy = Zeroizing::new(st.send_key);
        let cipher = XChaCha20Poly1305::new((&*key_copy).into());
        let seq_bytes = next_seq.to_le_bytes();

        let ciphertext = cipher
            .encrypt(
                XNonce::from_slice(&nonce_bytes),
                Payload {
                    msg: &plaintext,
                    aad: &seq_bytes,
                },
            )
            .map_err(|_| CryptoError::InternalError {
                msg: "aead encrypt failed".into(),
            })?;

        let mut frame = Vec::with_capacity(24 + 8 + ciphertext.len());
        frame.extend_from_slice(&nonce_bytes);
        frame.extend_from_slice(&seq_bytes);
        frame.extend_from_slice(&ciphertext);
        Ok(frame)
    }

    pub fn decrypt_frame(&self, frame: Vec<u8>) -> Result<DecryptedFrame, CryptoError> {
        // Minimum: 24-byte XNonce + 8-byte seq + 16-byte Poly1305 tag
        if frame.len() < 24 + 8 + 16 {
            return Err(CryptoError::DecryptionFailed);
        }
        let nonce = XNonce::from_slice(&frame[0..24]);
        let mut seq_bytes = [0u8; 8];
        seq_bytes.copy_from_slice(&frame[24..32]);
        let seq = u64::from_le_bytes(seq_bytes);
        let ciphertext = &frame[32..];

        let mut st = self.state.lock().map_err(|_| CryptoError::InternalError {
            msg: "mutex poisoned".into(),
        })?;

        if !st.check_replay(seq) {
            return Err(CryptoError::ReplayRejected);
        }

        let key_copy = Zeroizing::new(st.recv_key);
        let cipher = XChaCha20Poly1305::new((&*key_copy).into());
        let plaintext = cipher
            .decrypt(
                nonce,
                Payload {
                    msg: ciphertext,
                    aad: &seq_bytes,
                },
            )
            .map_err(|_| CryptoError::DecryptionFailed)?;

        st.mark_accepted(seq);
        Ok(DecryptedFrame { seq, plaintext })
    }
}
