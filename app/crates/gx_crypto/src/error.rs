use thiserror::Error;

#[derive(Debug, Error, uniffi::Error)]
pub enum CryptoError {
    #[error("Invalid jam code format")]
    InvalidCode,
    #[error("Invalid cryptographic key length")]
    InvalidKeyLength,
    #[error("Invalid input: {msg}")]
    InvalidInput { msg: String },
    #[error("PAKE or Noise handshake failed")]
    HandshakeFailed,
    #[error("Key confirmation MAC mismatch")]
    KeyConfirmationFailed,
    #[error("Frame sequence replay or out-of-order rejected")]
    ReplayRejected,
    #[error("AEAD decryption or authentication failed")]
    DecryptionFailed,
    #[error("Ed25519 signature verification failed")]
    SignatureInvalid,
    #[error("Internal crypto error: {msg}")]
    InternalError { msg: String },
}
