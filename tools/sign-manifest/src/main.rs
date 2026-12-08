use base64::engine::general_purpose::STANDARD as B64;
use base64::Engine as _;
use ed25519_dalek::{Signature, Signer, SigningKey, Verifier, VerifyingKey};
use rand_core::OsRng;
use std::env;
use std::fs;
use std::path::PathBuf;
use std::process;

fn decode_hex(s: &str) -> Option<Vec<u8>> {
    let s = s.trim();
    if !s.len().is_multiple_of(2) || s.is_empty() {
        return None;
    }
    let mut out = Vec::with_capacity(s.len() / 2);
    let (chunks, _) = s.as_bytes().as_chunks::<2>();
    for chunk in chunks {
        let hi = (chunk[0] as char).to_digit(16)?;
        let lo = (chunk[1] as char).to_digit(16)?;
        out.push(((hi << 4) | lo) as u8);
    }
    Some(out)
}

fn encode_hex(bytes: &[u8]) -> String {
    const HEX: &[u8; 16] = b"0123456789abcdef";
    let mut out = String::with_capacity(bytes.len() * 2);
    for &b in bytes {
        out.push(HEX[(b >> 4) as usize] as char);
        out.push(HEX[(b & 0x0f) as usize] as char);
    }
    out
}

pub fn parse_signing_key_bytes(raw: &[u8]) -> Result<SigningKey, String> {
    if raw.len() == 32 {
        let seed: [u8; 32] = raw
            .try_into()
            .map_err(|_| "invalid 32-byte key slice".to_string())?;
        return Ok(SigningKey::from_bytes(&seed));
    }
    if raw.len() == 64 && !raw.iter().all(|b| b.is_ascii_hexdigit()) {
        let seed: [u8; 32] = raw[..32]
            .try_into()
            .map_err(|_| "invalid 64-byte key slice".to_string())?;
        return Ok(SigningKey::from_bytes(&seed));
    }
    let text = std::str::from_utf8(raw)
        .map_err(|_| "signing key is neither 32/64 raw bytes nor valid UTF-8".to_string())?
        .trim();
    if let Some(bytes) = decode_hex(text) {
        if bytes.len() == 32 || bytes.len() == 64 {
            let seed: [u8; 32] = bytes[..32]
                .try_into()
                .map_err(|_| "invalid hex key seed length".to_string())?;
            return Ok(SigningKey::from_bytes(&seed));
        }
    }
    if let Ok(bytes) = B64.decode(text) {
        if bytes.len() == 32 || bytes.len() == 64 {
            let seed: [u8; 32] = bytes[..32]
                .try_into()
                .map_err(|_| "invalid base64 key seed length".to_string())?;
            return Ok(SigningKey::from_bytes(&seed));
        }
    }
    Err("expected 32-byte Ed25519 seed (hex, base64, or raw)".into())
}

pub fn sign_manifest_bytes(manifest: &[u8], signing_key: &SigningKey) -> String {
    let sig: Signature = signing_key.sign(manifest);
    format!("{}\n", B64.encode(sig.to_bytes()))
}

pub fn verify_manifest_signature(
    manifest: &[u8],
    sig_text: &str,
    verifying_key: &VerifyingKey,
) -> Result<(), String> {
    let raw = B64
        .decode(sig_text.trim())
        .map_err(|e| format!("invalid base64 signature: {e}"))?;
    let sig = Signature::from_slice(&raw).map_err(|e| format!("invalid Ed25519 signature: {e}"))?;
    verifying_key
        .verify(manifest, &sig)
        .map_err(|e| format!("manifest signature mismatch: {e}"))
}

fn load_signing_key(key_file: Option<PathBuf>) -> Result<SigningKey, String> {
    if let Some(path) = key_file {
        let bytes =
            fs::read(&path).map_err(|e| format!("failed to read {}: {e}", path.display()))?;
        return parse_signing_key_bytes(&bytes);
    }
    if let Ok(path) = env::var("GX_MANIFEST_SIGNING_KEY_FILE") {
        if !path.trim().is_empty() {
            let bytes = fs::read(&path).map_err(|e| format!("failed to read {path}: {e}"))?;
            return parse_signing_key_bytes(&bytes);
        }
    }
    if let Ok(secret) = env::var("GX_MANIFEST_SIGNING_KEY") {
        if !secret.trim().is_empty() {
            return parse_signing_key_bytes(secret.as_bytes());
        }
    }
    Err(
        "no signing key provided (pass --key-file <path> or set GX_MANIFEST_SIGNING_KEY[_FILE])"
            .into(),
    )
}

fn main() {
    let args: Vec<String> = env::args().skip(1).collect();
    if args.first().map(String::as_str) == Some("--keygen") {
        let sk = SigningKey::generate(&mut OsRng);
        let pk = sk.verifying_key();
        println!("private_hex={}", encode_hex(&sk.to_bytes()));
        println!("public_hex={}", encode_hex(&pk.to_bytes()));
        return;
    }

    let mut key_file: Option<PathBuf> = None;
    let mut positional = Vec::new();
    let mut i = 0;
    while i < args.len() {
        if args[i] == "--key-file" {
            i += 1;
            let val = args.get(i).unwrap_or_else(|| {
                eprintln!("--key-file requires a path");
                process::exit(2);
            });
            key_file = Some(PathBuf::from(val));
        } else if args[i] == "--help" || args[i] == "-h" {
            eprintln!(
                "Usage: sign-manifest [--key-file <path>] [<manifest.json>] [<manifest.json.sig>]"
            );
            eprintln!("       sign-manifest --keygen");
            return;
        } else {
            positional.push(args[i].clone());
        }
        i += 1;
    }

    let manifest_path = PathBuf::from(
        positional
            .first()
            .cloned()
            .unwrap_or_else(|| "version.json".to_string()),
    );
    let sig_path = PathBuf::from(
        positional
            .get(1)
            .cloned()
            .unwrap_or_else(|| format!("{}.sig", manifest_path.display())),
    );

    let key = match load_signing_key(key_file) {
        Ok(k) => k,
        Err(e) => {
            eprintln!("sign-manifest error: {e}");
            process::exit(1);
        }
    };
    let manifest_bytes = match fs::read(&manifest_path) {
        Ok(b) => b,
        Err(e) => {
            eprintln!(
                "sign-manifest error reading {}: {e}",
                manifest_path.display()
            );
            process::exit(1);
        }
    };
    let sig_text = sign_manifest_bytes(&manifest_bytes, &key);
    if let Err(e) = fs::write(&sig_path, sig_text.as_bytes()) {
        eprintln!("sign-manifest error writing {}: {e}", sig_path.display());
        process::exit(1);
    }
    println!(
        "Signed {} -> {} (pubkey {})",
        manifest_path.display(),
        sig_path.display(),
        encode_hex(&key.verifying_key().to_bytes())
    );
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn signs_and_verifies_manifest_and_rejects_tampering() {
        let sk = SigningKey::from_bytes(&[0x42u8; 32]);
        let vk = sk.verifying_key();
        let manifest = br#"{"versionCode":9,"versionName":"1.0.8"}"#;

        let sig = sign_manifest_bytes(manifest, &sk);
        verify_manifest_signature(manifest, &sig, &vk).expect("valid signature must pass");

        let tampered = br#"{"versionCode":9,"versionName":"1.0.9"}"#;
        assert!(verify_manifest_signature(tampered, &sig, &vk).is_err());

        let parsed_hex = parse_signing_key_bytes(encode_hex(&sk.to_bytes()).as_bytes()).unwrap();
        assert_eq!(parsed_hex.to_bytes(), sk.to_bytes());

        let parsed_b64 = parse_signing_key_bytes(B64.encode(sk.to_bytes()).as_bytes()).unwrap();
        assert_eq!(parsed_b64.to_bytes(), sk.to_bytes());
    }
}
