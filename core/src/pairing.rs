//! Pairing helpers (PROTOCOL.md §5): QR URI encoding/decoding and tokens.

use base64::engine::general_purpose::{STANDARD as B64, URL_SAFE_NO_PAD as B64URL};
use base64::Engine;
use serde::{Deserialize, Serialize};

use crate::crypto::{device_id, random_bytes};

pub const QR_PREFIX: &str = "orbit://pair?d=";

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct QrPayload {
    pub id: String,
    pub name: String,
    /// Base64 (standard) static public key.
    pub k: String,
    #[serde(default)]
    pub a: Vec<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub r: Option<String>,
    /// Base64url (no padding) 16-byte token.
    pub t: String,
}

#[derive(Debug, thiserror::Error)]
pub enum QrError {
    #[error("not an orbit pairing URI")]
    Prefix,
    #[error("bad base64url payload")]
    Encoding,
    #[error("bad JSON payload: {0}")]
    Json(String),
    #[error("static key invalid or does not match id")]
    Key,
}

pub fn new_token() -> String {
    B64URL.encode(random_bytes::<16>())
}

impl QrPayload {
    pub fn to_uri(&self) -> String {
        let json = serde_json::to_vec(self).expect("serializes");
        format!("{QR_PREFIX}{}", B64URL.encode(json))
    }

    pub fn parse(uri: &str) -> Result<Self, QrError> {
        let uri = uri.trim();
        // Accept `orbit://pair?d=...` possibly followed by other query params.
        let rest = uri.strip_prefix("orbit://pair?").ok_or(QrError::Prefix)?;
        let d = rest
            .split('&')
            .find_map(|kv| kv.strip_prefix("d="))
            .ok_or(QrError::Prefix)?;
        let d = d.trim_end_matches('=');
        let bytes = B64URL.decode(d).map_err(|_| QrError::Encoding)?;
        let p: QrPayload =
            serde_json::from_slice(&bytes).map_err(|e| QrError::Json(e.to_string()))?;
        let key = p.static_key().ok_or(QrError::Key)?;
        if device_id(&key) != p.id {
            return Err(QrError::Key);
        }
        Ok(p)
    }

    pub fn static_key(&self) -> Option<[u8; 32]> {
        B64.decode(&self.k).ok().and_then(|v| v.try_into().ok())
    }
}

/// Constant-time token comparison.
pub fn token_eq(a: &str, b: &str) -> bool {
    let (a, b) = (a.as_bytes(), b.as_bytes());
    if a.len() != b.len() {
        return false;
    }
    a.iter().zip(b).fold(0u8, |acc, (x, y)| acc | (x ^ y)) == 0
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::crypto::KeyPair;

    #[test]
    fn qr_roundtrip() {
        let kp = KeyPair::generate();
        let p = QrPayload {
            id: device_id(&kp.public_bytes()),
            name: "Mac".into(),
            k: B64.encode(kp.public_bytes()),
            a: vec!["192.168.1.5:47820".into()],
            r: Some("wss://relay.example.workers.dev".into()),
            t: new_token(),
        };
        let uri = p.to_uri();
        assert!(uri.starts_with(QR_PREFIX));
        let d = &uri[QR_PREFIX.len()..];
        assert!(!d.contains('+') && !d.contains('/') && !d.contains('='));
        assert_eq!(QrPayload::parse(&uri).unwrap(), p);
        let mut bad = p.clone();
        bad.id = "00".repeat(16);
        assert!(matches!(QrPayload::parse(&bad.to_uri()), Err(QrError::Key)));
        assert!(token_eq(&p.t, &p.t.clone()));
        assert!(!token_eq(&p.t, &new_token()));
    }
}
