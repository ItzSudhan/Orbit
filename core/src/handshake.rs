//! Handshake (PROTOCOL.md §4): plaintext hello exchange + key schedule.

use base64::engine::general_purpose::STANDARD as B64;
use base64::Engine;
use serde::{Deserialize, Serialize};

use crate::crypto::{derive_session, device_id, CryptoError, KeyPair, SessionKeys};
use crate::frame::FRAME_HELLO;

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Hello {
    #[serde(rename = "type")]
    pub ty: String,
    pub v: u32,
    pub id: String,
    pub name: String,
    pub device_type: String,
    pub platform: String,
    pub static_key: String,
    pub ephemeral_key: String,
}

/// A validated peer hello.
#[derive(Debug, Clone)]
pub struct PeerHello {
    pub id: String,
    pub name: String,
    pub device_type: String,
    pub platform: String,
    pub static_key: [u8; 32],
    pub ephemeral_key: [u8; 32],
}

#[derive(Debug, thiserror::Error)]
pub enum HandshakeError {
    #[error("malformed hello: {0}")]
    Malformed(String),
    #[error("hello id does not match its static key")]
    IdMismatch,
    #[error("unsupported protocol version {0}")]
    Version(u32),
    #[error(transparent)]
    Crypto(#[from] CryptoError),
}

/// Local identity fields placed into hello.
#[derive(Debug, Clone)]
pub struct LocalHelloInfo {
    pub name: String,
    pub device_type: String,
    pub platform: String,
}

pub fn hello_frame(identity: &KeyPair, ephemeral: &KeyPair, info: &LocalHelloInfo) -> Vec<u8> {
    let hello = Hello {
        ty: "hello".into(),
        v: 1,
        id: device_id(&identity.public_bytes()),
        name: info.name.clone(),
        device_type: info.device_type.clone(),
        platform: info.platform.clone(),
        static_key: B64.encode(identity.public_bytes()),
        ephemeral_key: B64.encode(ephemeral.public_bytes()),
    };
    let mut f = vec![FRAME_HELLO];
    f.extend_from_slice(&serde_json::to_vec(&hello).expect("hello serializes"));
    f
}

fn key32(s: &str) -> Result<[u8; 32], HandshakeError> {
    B64.decode(s)
        .ok()
        .and_then(|v| <[u8; 32]>::try_from(v).ok())
        .ok_or_else(|| HandshakeError::Malformed("bad key encoding".into()))
}

/// Parse and validate a hello frame (including the 0x00 byte).
pub fn parse_hello(frame: &[u8]) -> Result<PeerHello, HandshakeError> {
    if frame.first() != Some(&FRAME_HELLO) {
        return Err(HandshakeError::Malformed("not a hello frame".into()));
    }
    let h: Hello =
        serde_json::from_slice(&frame[1..]).map_err(|e| HandshakeError::Malformed(e.to_string()))?;
    if h.ty != "hello" {
        return Err(HandshakeError::Malformed(format!("type {}", h.ty)));
    }
    if h.v != 1 {
        return Err(HandshakeError::Version(h.v));
    }
    let static_key = key32(&h.static_key)?;
    let ephemeral_key = key32(&h.ephemeral_key)?;
    if device_id(&static_key) != h.id {
        return Err(HandshakeError::IdMismatch);
    }
    Ok(PeerHello {
        id: h.id,
        name: h.name,
        device_type: h.device_type,
        platform: h.platform,
        static_key,
        ephemeral_key,
    })
}

pub fn derive(
    identity: &KeyPair,
    ephemeral: &KeyPair,
    peer: &PeerHello,
) -> Result<SessionKeys, HandshakeError> {
    Ok(derive_session(
        identity,
        ephemeral,
        &peer.static_key,
        &peer.ephemeral_key,
    )?)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn hello_roundtrip_and_tamper() {
        let id = KeyPair::generate();
        let eph = KeyPair::generate();
        let info = LocalHelloInfo {
            name: "Mac".into(),
            device_type: "laptop".into(),
            platform: "macos".into(),
        };
        let f = hello_frame(&id, &eph, &info);
        let h = parse_hello(&f).unwrap();
        assert_eq!(h.static_key, id.public_bytes());
        assert_eq!(h.id, device_id(&id.public_bytes()));

        // swap static key → id mismatch
        let mut v: serde_json::Value = serde_json::from_slice(&f[1..]).unwrap();
        v["staticKey"] = B64.encode(KeyPair::generate().public_bytes()).into();
        let mut bad = vec![0u8];
        bad.extend(serde_json::to_vec(&v).unwrap());
        assert!(matches!(parse_hello(&bad), Err(HandshakeError::IdMismatch)));
    }
}
