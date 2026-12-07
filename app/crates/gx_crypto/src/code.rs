use rand_core::{OsRng, RngCore};

use crate::error::CryptoError;

const CROCKFORD_ALPHABET: &[u8; 32] = b"0123456789ABCDEFGHJKMNPQRSTVWXYZ";

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct NormalizedCode {
    pub nameplate: String,
    pub secret: String,
    pub canonical: String,
}

pub fn encode_crockford_base32(bytes: &[u8]) -> String {
    let mut out = String::with_capacity((bytes.len() * 8).div_ceil(5));
    let mut buffer: u16 = 0;
    let mut bits_left: u8 = 0;
    for &b in bytes {
        buffer = (buffer << 8) | (b as u16);
        bits_left += 8;
        while bits_left >= 5 {
            bits_left -= 5;
            let idx = ((buffer >> bits_left) & 0x1F) as usize;
            out.push(CROCKFORD_ALPHABET[idx] as char);
        }
    }
    if bits_left > 0 {
        let idx = ((buffer << (5 - bits_left)) & 0x1F) as usize;
        out.push(CROCKFORD_ALPHABET[idx] as char);
    }
    out
}

pub fn decode_crockford_char(c: char) -> Option<u8> {
    let mapped = match c.to_ascii_uppercase() {
        'O' => '0',
        'I' | 'L' => '1',
        other => other,
    };
    CROCKFORD_ALPHABET
        .iter()
        .position(|&b| b as char == mapped)
        .map(|p| p as u8)
}

fn normalize_crockford_char(c: char) -> Option<char> {
    decode_crockford_char(c).map(|idx| CROCKFORD_ALPHABET[idx as usize] as char)
}

#[uniffi::export]
pub fn generate_code_secret() -> String {
    let mut raw = [0u8; 5]; // 40 bits -> exactly 8 Crockford Base32 chars
    OsRng.fill_bytes(&mut raw);
    encode_crockford_base32(&raw)
}

pub fn generate_nonce_hex() -> String {
    let mut raw = [0u8; 16];
    OsRng.fill_bytes(&mut raw);
    raw.iter().map(|b| format!("{b:02x}")).collect()
}

#[uniffi::export]
pub fn format_code(nameplate: String, secret: String) -> Result<String, CryptoError> {
    normalize_code(format!("{nameplate}{secret}")).map(|n| n.canonical)
}

#[uniffi::export]
pub fn normalize_code(input: String) -> Result<NormalizedCode, CryptoError> {
    let cleaned: String = input
        .chars()
        .filter(|c| !c.is_whitespace() && *c != '-' && *c != '·' && *c != '.')
        .collect();

    if cleaned.len() != 12 {
        return Err(CryptoError::InvalidCode);
    }

    let mut chars = cleaned.chars();
    let mut nameplate = String::with_capacity(4);
    for _ in 0..4 {
        let c = chars.next().ok_or(CryptoError::InvalidCode)?;
        let mapped = match c.to_ascii_uppercase() {
            'O' => '0',
            'I' | 'L' => '1',
            other if other.is_ascii_alphanumeric() => other,
            _ => return Err(CryptoError::InvalidCode),
        };
        nameplate.push(mapped);
    }

    let mut secret = String::with_capacity(8);
    for _ in 0..8 {
        let c = chars.next().ok_or(CryptoError::InvalidCode)?;
        let norm = normalize_crockford_char(c).ok_or(CryptoError::InvalidCode)?;
        secret.push(norm);
    }

    let canonical = format!("{nameplate}-{}-{}", &secret[0..4], &secret[4..8]);
    Ok(NormalizedCode {
        nameplate,
        secret,
        canonical,
    })
}
