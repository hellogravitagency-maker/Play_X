use thiserror::Error;

#[derive(Debug, Error, uniffi::Error)]
pub enum JamError {
    #[error("CBOR validation failed: {msg}")]
    InvalidCbor { msg: String },
    #[error("Protocol error: {msg}")]
    Protocol { msg: String },
    #[error("Ask your friend to update GX Player")]
    ProtocolVersionMismatch,
    #[error("Transport error: {msg}")]
    Transport { msg: String },
    #[error("Invalid state: {msg}")]
    InvalidState { msg: String },
}

impl From<gx_crypto::error::CryptoError> for JamError {
    fn from(e: gx_crypto::error::CryptoError) -> Self {
        Self::Protocol { msg: e.to_string() }
    }
}
