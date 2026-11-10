//! Persistent state in `data_dir`: the static identity key and the paired-device store.
//!
//! Files:
//! - `identity.key` — 32-byte X25519 static secret, hex encoded, mode 0600.
//! - `paired.json`  — array of [`PairedDevice`], written atomically, mode 0600.

use std::collections::BTreeMap;
use std::fs;
use std::io::Write;
use std::path::{Path, PathBuf};

use base64::engine::general_purpose::STANDARD as B64;
use base64::Engine;
use serde::{Deserialize, Serialize};

use crate::crypto::{device_id, KeyPair};

const IDENTITY_FILE: &str = "identity.key";
const PAIRED_FILE: &str = "paired.json";
pub const MAX_REMEMBERED_ADDRESSES: usize = 12;

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct PairedDevice {
    pub id: String,
    pub name: String,
    pub device_type: String,
    pub platform: String,
    /// Base64 static public key.
    pub static_key: String,
    #[serde(default)]
    pub addresses: Vec<String>,
    /// Relay URL the peer advertised (used if we have none configured).
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub relay: Option<String>,
    #[serde(default)]
    pub paired_at_ms: u64,
    #[serde(default)]
    pub last_seen_ms: u64,
}

impl PairedDevice {
    pub fn static_key_bytes(&self) -> Option<[u8; 32]> {
        B64.decode(&self.static_key)
            .ok()
            .and_then(|v| v.try_into().ok())
    }

    /// Insert an address at the front (most recent first), de-duplicated and capped.
    pub fn remember_address(&mut self, addr: &str) -> bool {
        if self.addresses.first().map(String::as_str) == Some(addr) {
            return false;
        }
        self.addresses.retain(|a| a != addr);
        self.addresses.insert(0, addr.to_string());
        self.addresses.truncate(MAX_REMEMBERED_ADDRESSES);
        true
    }
}

#[cfg(unix)]
fn set_private(path: &Path) -> std::io::Result<()> {
    use std::os::unix::fs::PermissionsExt;
    fs::set_permissions(path, fs::Permissions::from_mode(0o600))
}

#[cfg(not(unix))]
fn set_private(_path: &Path) -> std::io::Result<()> {
    Ok(())
}

fn write_atomic_private(path: &Path, bytes: &[u8]) -> std::io::Result<()> {
    let tmp = path.with_extension("tmp");
    {
        let mut opts = fs::OpenOptions::new();
        opts.write(true).create(true).truncate(true);
        #[cfg(unix)]
        {
            use std::os::unix::fs::OpenOptionsExt;
            opts.mode(0o600);
        }
        let mut f = opts.open(&tmp)?;
        f.write_all(bytes)?;
        f.sync_all()?;
    }
    set_private(&tmp)?;
    fs::rename(&tmp, path)
}

/// Load the static identity from `data_dir`, generating and persisting it on first use.
pub fn load_or_create_identity(data_dir: &Path) -> std::io::Result<KeyPair> {
    fs::create_dir_all(data_dir)?;
    let path = data_dir.join(IDENTITY_FILE);
    if path.exists() {
        let text = fs::read_to_string(&path)?;
        let bytes: [u8; 32] = hex::decode(text.trim())
            .ok()
            .and_then(|v| v.try_into().ok())
            .ok_or_else(|| {
                std::io::Error::new(std::io::ErrorKind::InvalidData, "corrupt identity.key")
            })?;
        let _ = set_private(&path);
        return Ok(KeyPair::from_secret_bytes(bytes));
    }
    let kp = KeyPair::generate();
    write_atomic_private(&path, hex::encode(kp.secret_bytes()).as_bytes())?;
    Ok(kp)
}

/// Paired-device store backed by `paired.json`.
pub struct PairedStore {
    path: PathBuf,
    devices: BTreeMap<String, PairedDevice>,
}

impl PairedStore {
    pub fn load(data_dir: &Path) -> std::io::Result<Self> {
        fs::create_dir_all(data_dir)?;
        let path = data_dir.join(PAIRED_FILE);
        let mut devices = BTreeMap::new();
        if path.exists() {
            let text = fs::read_to_string(&path)?;
            let list: Vec<PairedDevice> = serde_json::from_str(&text).map_err(|e| {
                std::io::Error::new(std::io::ErrorKind::InvalidData, format!("paired.json: {e}"))
            })?;
            for d in list {
                // Drop entries whose id does not match the key (tampered/corrupt).
                match d.static_key_bytes() {
                    Some(k) if device_id(&k) == d.id => {
                        devices.insert(d.id.clone(), d);
                    }
                    _ => {}
                }
            }
        }
        Ok(Self { path, devices })
    }

    pub fn get(&self, id: &str) -> Option<&PairedDevice> {
        self.devices.get(id)
    }

    pub fn get_mut(&mut self, id: &str) -> Option<&mut PairedDevice> {
        self.devices.get_mut(id)
    }

    pub fn contains(&self, id: &str) -> bool {
        self.devices.contains_key(id)
    }

    pub fn all(&self) -> impl Iterator<Item = &PairedDevice> {
        self.devices.values()
    }

    pub fn upsert(&mut self, d: PairedDevice) -> std::io::Result<()> {
        self.devices.insert(d.id.clone(), d);
        self.save()
    }

    pub fn remove(&mut self, id: &str) -> std::io::Result<Option<PairedDevice>> {
        let r = self.devices.remove(id);
        if r.is_some() {
            self.save()?;
        }
        Ok(r)
    }

    pub fn save(&self) -> std::io::Result<()> {
        let list: Vec<&PairedDevice> = self.devices.values().collect();
        let json = serde_json::to_vec_pretty(&list).expect("serializes");
        write_atomic_private(&self.path, &json)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn identity_persists_with_0600() {
        let dir = tempfile::tempdir().unwrap();
        let a = load_or_create_identity(dir.path()).unwrap();
        let b = load_or_create_identity(dir.path()).unwrap();
        assert_eq!(a.public_bytes(), b.public_bytes());
        #[cfg(unix)]
        {
            use std::os::unix::fs::PermissionsExt;
            let mode = fs::metadata(dir.path().join(IDENTITY_FILE)).unwrap().permissions().mode();
            assert_eq!(mode & 0o777, 0o600);
        }
    }

    #[test]
    fn store_roundtrip() {
        let dir = tempfile::tempdir().unwrap();
        let kp = KeyPair::generate();
        let id = device_id(&kp.public_bytes());
        let mut s = PairedStore::load(dir.path()).unwrap();
        s.upsert(PairedDevice {
            id: id.clone(),
            name: "Phone".into(),
            device_type: "phone".into(),
            platform: "android".into(),
            static_key: B64.encode(kp.public_bytes()),
            addresses: vec!["10.0.0.2:47820".into()],
            relay: None,
            paired_at_ms: 1,
            last_seen_ms: 2,
        })
        .unwrap();
        let s2 = PairedStore::load(dir.path()).unwrap();
        assert_eq!(s2.get(&id).unwrap().name, "Phone");
        let mut s3 = s2;
        assert!(s3.remove(&id).unwrap().is_some());
        assert!(PairedStore::load(dir.path()).unwrap().get(&id).is_none());
    }
}
