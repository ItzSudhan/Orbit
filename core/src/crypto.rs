//! Cryptography for Orbit protocol v1 (PROTOCOL.md §1, §3, §4, §7).
//!
//! - X25519 static + ephemeral keys
//! - HKDF-SHA256 key schedule producing directional ChaCha20-Poly1305 keys and the 6-digit SAS
//! - Relay room identifiers

use chacha20poly1305::aead::{Aead, KeyInit};
use chacha20poly1305::{ChaCha20Poly1305, Key, Nonce};
use hkdf::Hkdf;
use sha2::{Digest, Sha256};
use x25519_dalek::{PublicKey, StaticSecret};

use crate::frame::FRAME_ENCRYPTED;

pub const KEY_LEN: usize = 32;
pub const NONCE_LEN: usize = 12;
pub const TAG_LEN: usize = 16;

#[derive(Debug, thiserror::Error, PartialEq, Eq)]
pub enum CryptoError {
    #[error("ephemeral keys are equal")]
    EqualEphemeralKeys,
    #[error("non-contributory Diffie-Hellman result (low-order point)")]
    NonContributory,
    #[error("decryption failed")]
    Decrypt,
    #[error("frame too short or not an encrypted frame")]
    BadFrame,
}

/// Fill a buffer with OS randomness.
pub fn random_bytes<const N: usize>() -> [u8; N] {
    let mut b = [0u8; N];
    getrandom::fill(&mut b).expect("OS random number generator unavailable");
    b
}

/// An X25519 keypair (used for both the long-term static key and per-link ephemeral keys).
#[derive(Clone)]
pub struct KeyPair {
    secret: StaticSecret,
    public: PublicKey,
}

impl KeyPair {
    pub fn generate() -> Self {
        Self::from_secret_bytes(random_bytes::<32>())
    }

    pub fn from_secret_bytes(bytes: [u8; 32]) -> Self {
        let secret = StaticSecret::from(bytes);
        let public = PublicKey::from(&secret);
        Self { secret, public }
    }

    pub fn secret_bytes(&self) -> [u8; 32] {
        self.secret.to_bytes()
    }

    pub fn public_bytes(&self) -> [u8; 32] {
        *self.public.as_bytes()
    }

    /// X25519 with a peer public key. Rejects non-contributory results.
    pub fn dh(&self, peer_public: &[u8; 32]) -> Result<[u8; 32], CryptoError> {
        let shared = self.secret.diffie_hellman(&PublicKey::from(*peer_public));
        if !shared.was_contributory() {
            return Err(CryptoError::NonContributory);
        }
        Ok(*shared.as_bytes())
    }
}

pub fn sha256(parts: &[&[u8]]) -> [u8; 32] {
    let mut h = Sha256::new();
    for p in parts {
        h.update(p);
    }
    h.finalize().into()
}

/// `deviceId` = lowercase hex of the first 16 bytes of SHA-256(staticPublicKey).
pub fn device_id(static_public: &[u8; 32]) -> String {
    hex::encode(&sha256(&[static_public])[..16])
}

fn hkdf(ikm: &[u8], salt: &[u8], info: &[u8], out: &mut [u8]) {
    Hkdf::<Sha256>::new(Some(salt), ikm)
        .expand(info, out)
        .expect("HKDF output length is valid");
}

/// Output of the handshake key schedule (§4).
#[derive(Clone)]
pub struct SessionKeys {
    pub send_key: [u8; 32],
    pub recv_key: [u8; 32],
    pub sas: String,
    /// True when our ephemeral public key sorts lower (we send with kLo).
    pub we_are_lo: bool,
}

/// Raw key-schedule intermediates; exposed for test vectors.
pub struct KeySchedule {
    pub ikm: [u8; 64],
    pub salt: [u8; 32],
    pub k_lo: [u8; 32],
    pub k_hi: [u8; 32],
    pub sas: String,
}

pub fn key_schedule(
    my_static: &KeyPair,
    my_ephemeral: &KeyPair,
    peer_static: &[u8; 32],
    peer_ephemeral: &[u8; 32],
) -> Result<(KeySchedule, bool), CryptoError> {
    let my_eph_pub = my_ephemeral.public_bytes();
    if &my_eph_pub == peer_ephemeral {
        return Err(CryptoError::EqualEphemeralKeys);
    }
    let we_are_lo = my_eph_pub.as_slice() < peer_ephemeral.as_slice();
    let (lo, hi) = if we_are_lo {
        (&my_eph_pub, peer_ephemeral)
    } else {
        (peer_ephemeral, &my_eph_pub)
    };
    let dh1 = my_ephemeral.dh(peer_ephemeral)?;
    let dh2 = my_static.dh(peer_static)?;
    let mut ikm = [0u8; 64];
    ikm[..32].copy_from_slice(&dh1);
    ikm[32..].copy_from_slice(&dh2);
    let salt = sha256(&[lo, hi]);
    let mut okm = [0u8; 64];
    hkdf(&ikm, &salt, b"orbit/v1/session", &mut okm);
    let mut sas_bytes = [0u8; 4];
    hkdf(&ikm, &salt, b"orbit/v1/sas", &mut sas_bytes);
    let sas_n = u32::from_be_bytes(sas_bytes) % 1_000_000;
    let mut k_lo = [0u8; 32];
    let mut k_hi = [0u8; 32];
    k_lo.copy_from_slice(&okm[..32]);
    k_hi.copy_from_slice(&okm[32..]);
    Ok((
        KeySchedule {
            ikm,
            salt,
            k_lo,
            k_hi,
            sas: format!("{sas_n:06}"),
        },
        we_are_lo,
    ))
}

pub fn derive_session(
    my_static: &KeyPair,
    my_ephemeral: &KeyPair,
    peer_static: &[u8; 32],
    peer_ephemeral: &[u8; 32],
) -> Result<SessionKeys, CryptoError> {
    let (ks, we_are_lo) = key_schedule(my_static, my_ephemeral, peer_static, peer_ephemeral)?;
    let (send_key, recv_key) = if we_are_lo {
        (ks.k_lo, ks.k_hi)
    } else {
        (ks.k_hi, ks.k_lo)
    };
    Ok(SessionKeys {
        send_key,
        recv_key,
        sas: ks.sas,
        we_are_lo,
    })
}

/// Paired relay room id (§7): hex(HKDF(X25519(myStatic, peerStatic), salt=0^32, "orbit/v1/room", 16)).
pub fn paired_room_id(my_static: &KeyPair, peer_static: &[u8; 32]) -> Result<String, CryptoError> {
    let shared = my_static.dh(peer_static)?;
    let mut out = [0u8; 16];
    hkdf(&shared, &[0u8; 32], b"orbit/v1/room", &mut out);
    Ok(hex::encode(out))
}

/// Pairing relay room id (§7): hex(SHA-256("orbit/v1/pair" ‖ macStaticPub)[0..16]).
pub fn pairing_room_id(mac_static_public: &[u8; 32]) -> String {
    hex::encode(&sha256(&[b"orbit/v1/pair", mac_static_public])[..16])
}

/// Directional AEAD state for one session.
pub struct Cipher {
    send: ChaCha20Poly1305,
    recv: ChaCha20Poly1305,
}

impl Cipher {
    pub fn new(keys: &SessionKeys) -> Self {
        Self {
            send: ChaCha20Poly1305::new(Key::from_slice(&keys.send_key)),
            recv: ChaCha20Poly1305::new(Key::from_slice(&keys.recv_key)),
        }
    }

    /// Build an encrypted frame `0x01 ‖ nonce ‖ ciphertext ‖ tag` with a random nonce.
    pub fn seal(&self, plaintext: &[u8]) -> Vec<u8> {
        self.seal_with_nonce(&random_bytes::<NONCE_LEN>(), plaintext)
    }

    pub fn seal_with_nonce(&self, nonce: &[u8; NONCE_LEN], plaintext: &[u8]) -> Vec<u8> {
        let ct = self
            .send
            .encrypt(Nonce::from_slice(nonce), plaintext)
            .expect("ChaCha20-Poly1305 encryption cannot fail for in-range lengths");
        let mut frame = Vec::with_capacity(1 + NONCE_LEN + ct.len());
        frame.push(FRAME_ENCRYPTED);
        frame.extend_from_slice(nonce);
        frame.extend_from_slice(&ct);
        frame
    }

    /// Open an encrypted frame (including its leading 0x01 byte).
    pub fn open(&self, frame: &[u8]) -> Result<Vec<u8>, CryptoError> {
        if frame.len() < 1 + NONCE_LEN + TAG_LEN || frame[0] != FRAME_ENCRYPTED {
            return Err(CryptoError::BadFrame);
        }
        let nonce = Nonce::from_slice(&frame[1..1 + NONCE_LEN]);
        self.recv
            .decrypt(nonce, &frame[1 + NONCE_LEN..])
            .map_err(|_| CryptoError::Decrypt)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use base64::Engine;

    fn vectors() -> serde_json::Value {
        let path = concat!(env!("CARGO_MANIFEST_DIR"), "/../protocol/test-vectors.json");
        serde_json::from_str(&std::fs::read_to_string(path).unwrap()).unwrap()
    }

    fn arr32(h: &str) -> [u8; 32] {
        hex::decode(h).unwrap().try_into().unwrap()
    }

    fn s<'a>(v: &'a serde_json::Value, path: &[&str]) -> &'a str {
        let mut cur = v;
        for p in path {
            cur = &cur[*p];
        }
        cur.as_str().unwrap_or_else(|| panic!("missing {path:?}"))
    }

    #[test]
    fn test_vectors() {
        let v = vectors();
        let a_static = KeyPair::from_secret_bytes(arr32(s(&v, &["a", "staticPriv"])));
        let b_static = KeyPair::from_secret_bytes(arr32(s(&v, &["b", "staticPriv"])));
        let a_eph = KeyPair::from_secret_bytes(arr32(s(&v, &["a", "ephemeralPriv"])));
        let b_eph = KeyPair::from_secret_bytes(arr32(s(&v, &["b", "ephemeralPriv"])));

        assert_eq!(hex::encode(a_static.public_bytes()), s(&v, &["a", "staticPub"]));
        assert_eq!(hex::encode(b_static.public_bytes()), s(&v, &["b", "staticPub"]));
        let b64 = base64::engine::general_purpose::STANDARD;
        assert_eq!(b64.encode(a_static.public_bytes()), s(&v, &["a", "staticPubB64"]));
        assert_eq!(b64.encode(b_static.public_bytes()), s(&v, &["b", "staticPubB64"]));
        assert_eq!(device_id(&a_static.public_bytes()), s(&v, &["a", "deviceId"]));
        assert_eq!(device_id(&b_static.public_bytes()), s(&v, &["b", "deviceId"]));
        assert_eq!(hex::encode(a_eph.public_bytes()), s(&v, &["a", "ephemeralPub"]));
        assert_eq!(hex::encode(b_eph.public_bytes()), s(&v, &["b", "ephemeralPub"]));

        let (ks_a, a_lo) =
            key_schedule(&a_static, &a_eph, &b_static.public_bytes(), &b_eph.public_bytes()).unwrap();
        let (ks_b, b_lo) =
            key_schedule(&b_static, &b_eph, &a_static.public_bytes(), &a_eph.public_bytes()).unwrap();
        assert_eq!(a_lo, v["aEphemeralIsLo"].as_bool().unwrap());
        assert_eq!(b_lo, !a_lo);
        for ks in [&ks_a, &ks_b] {
            assert_eq!(hex::encode(ks.ikm), s(&v, &["ikm"]));
            assert_eq!(hex::encode(ks.salt), s(&v, &["salt"]));
            assert_eq!(hex::encode(ks.k_lo), s(&v, &["kLo"]));
            assert_eq!(hex::encode(ks.k_hi), s(&v, &["kHi"]));
            assert_eq!(ks.sas, s(&v, &["sas"]));
        }

        assert_eq!(paired_room_id(&a_static, &b_static.public_bytes()).unwrap(), s(&v, &["roomId"]));
        assert_eq!(paired_room_id(&b_static, &a_static.public_bytes()).unwrap(), s(&v, &["roomId"]));
        assert_eq!(pairing_room_id(&a_static.public_bytes()), s(&v, &["pairRoomIdForA"]));

        // Encrypted frame from A, then B decrypts it.
        let keys_a =
            derive_session(&a_static, &a_eph, &b_static.public_bytes(), &b_eph.public_bytes()).unwrap();
        let keys_b =
            derive_session(&b_static, &b_eph, &a_static.public_bytes(), &a_eph.public_bytes()).unwrap();
        assert_eq!(keys_a.sas, keys_b.sas);
        assert_eq!(keys_a.send_key, keys_b.recv_key);
        let nonce: [u8; 12] = hex::decode(s(&v, &["encryptedFrameFromA", "nonce"]))
            .unwrap()
            .try_into()
            .unwrap();
        let plaintext = hex::decode(s(&v, &["encryptedFrameFromA", "plaintext"])).unwrap();
        let frame = Cipher::new(&keys_a).seal_with_nonce(&nonce, &plaintext);
        assert_eq!(hex::encode(&frame), s(&v, &["encryptedFrameFromA", "frame"]));
        assert_eq!(Cipher::new(&keys_b).open(&frame).unwrap(), plaintext);
        // A cannot decrypt its own frame (directional keys).
        assert_eq!(Cipher::new(&keys_a).open(&frame), Err(CryptoError::Decrypt));
        // Tampering is detected.
        let mut bad = frame.clone();
        *bad.last_mut().unwrap() ^= 1;
        assert_eq!(Cipher::new(&keys_b).open(&bad), Err(CryptoError::Decrypt));
    }

    #[test]
    fn equal_ephemeral_rejected() {
        let s1 = KeyPair::generate();
        let e = KeyPair::generate();
        assert!(matches!(
            derive_session(&s1, &e, &KeyPair::generate().public_bytes(), &e.public_bytes()),
            Err(CryptoError::EqualEphemeralKeys)
        ));
    }

    #[test]
    fn low_order_point_rejected() {
        let s1 = KeyPair::generate();
        assert_eq!(s1.dh(&[0u8; 32]), Err(CryptoError::NonContributory));
    }
}
