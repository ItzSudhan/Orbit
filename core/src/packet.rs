//! JSON packets (PROTOCOL.md §6).

use serde::{Deserialize, Serialize};
use serde_json::{json, Map, Value};

pub mod types {
    pub const DEVICE_INFO: &str = "device.info";
    pub const PAIR_REQUEST: &str = "pair.request";
    pub const PAIR_ACCEPT: &str = "pair.accept";
    pub const PAIR_REJECT: &str = "pair.reject";
    pub const UNPAIR: &str = "unpair";
    pub const PING: &str = "ping";
    pub const BATTERY: &str = "battery";
    pub const CLIPBOARD: &str = "clipboard";
    pub const SHARE_URL: &str = "share.url";
    pub const SHARE_TEXT: &str = "share.text";
    pub const FINDMYPHONE: &str = "findmyphone";
    pub const FILE_OFFER: &str = "file.offer";
    pub const FILE_ACCEPT: &str = "file.accept";
    pub const FILE_REJECT: &str = "file.reject";
    pub const FILE_COMPLETE: &str = "file.complete";
    pub const FILE_RECEIVED: &str = "file.received";
    pub const FILE_CANCEL: &str = "file.cancel";
}

/// Default capability list (§6).
pub const ALL_CAPABILITIES: &[&str] = &[
    "clipboard",
    "notifications",
    "battery",
    "ping",
    "findmyphone",
    "share",
    "files",
    "media",
    "input",
    "commands",
    "telephony",
    // v1.1 (§6b)
    "fs",
    "screen",
    "remote",
    "sms",
    "contacts",
    "camera",
    "volume",
    "connectivity",
];

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Packet {
    pub id: String,
    #[serde(rename = "type")]
    pub ty: String,
    #[serde(default = "empty_body")]
    pub body: Value,
}

fn empty_body() -> Value {
    Value::Object(Map::new())
}

impl Packet {
    pub fn new(ty: &str, body: Value) -> Self {
        let body = if body.is_object() { body } else { empty_body() };
        Self {
            id: uuid::Uuid::new_v4().to_string(),
            ty: ty.to_string(),
            body,
        }
    }

    pub fn empty(ty: &str) -> Self {
        Self::new(ty, json!({}))
    }

    pub fn to_json(&self) -> Vec<u8> {
        serde_json::to_vec(self).expect("packet serializes")
    }

    pub fn parse(bytes: &[u8]) -> Option<Self> {
        let p: Packet = serde_json::from_slice(bytes).ok()?;
        if !p.body.is_object() {
            return None;
        }
        Some(p)
    }

    pub fn str_field(&self, key: &str) -> Option<&str> {
        self.body.get(key).and_then(Value::as_str)
    }
}

/// Packet types an unpaired session may carry (§5): only `pair.*` and `device.info`.
/// Everything else (incl. the v1.1 `fs.*`, `sms.*`, `remote.*`, `screen.*` … packets and live
/// frames) requires a paired session.
pub fn allowed_unpaired(ty: &str) -> bool {
    ty == types::DEVICE_INFO || ty.starts_with("pair.")
}

/// Packet types the core sends/handles itself; apps may not send them via `send_packet`.
pub fn core_managed(ty: &str) -> bool {
    allowed_unpaired(ty) || ty == types::UNPAIR || ty.starts_with("file.")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn unpaired_gate() {
        for ok in ["pair.request", "pair.accept", "pair.reject", "device.info"] {
            assert!(allowed_unpaired(ok), "{ok}");
        }
        for no in [
            "unpair", "ping", "clipboard", "file.offer", "fs.list", "fs.get", "sms.send",
            "remote.tap", "screen.stream.start", "screen.capture", "contacts.request", "pairing",
        ] {
            assert!(!allowed_unpaired(no), "{no}");
        }
        assert!(core_managed("unpair") && core_managed("file.cancel") && !core_managed("fs.list"));
    }
}

/// `device.info` body.
#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct DeviceInfoBody {
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub device_type: String,
    #[serde(default)]
    pub platform: String,
    #[serde(default)]
    pub app_version: String,
    #[serde(default)]
    pub capabilities: Vec<String>,
    #[serde(default)]
    pub addresses: Vec<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub relay: Option<String>,
}
