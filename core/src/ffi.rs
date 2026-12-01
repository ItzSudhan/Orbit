//! The UniFFI surface: [`OrbitNode`].
//!
//! Every method returns quickly: network work is spawned onto the node's own tokio runtime.

use std::path::PathBuf;
use std::sync::{Arc, Mutex};

use serde_json::{json, Value};

use crate::node::{Event, Inner, Settings};
use crate::packet::types;
use crate::store::{load_or_create_identity, PairedStore};
use crate::transport::relay::normalize_base;
use crate::transport::stream::{attach, AttachedStream};
use crate::types::*;

#[derive(uniffi::Object)]
pub struct OrbitNode {
    inner: Arc<Inner>,
    runtime: Mutex<Option<tokio::runtime::Runtime>>,
}

fn parse_body(body_json: &str) -> Result<Value, OrbitError> {
    let v: Value = if body_json.trim().is_empty() {
        json!({})
    } else {
        serde_json::from_str(body_json).map_err(|e| OrbitError::InvalidArgument(format!("body JSON: {e}")))?
    };
    if !v.is_object() {
        return Err(OrbitError::InvalidArgument("body must be a JSON object".into()));
    }
    Ok(v)
}

fn event_thread(listener: Arc<dyn NodeListener>, rx: std::sync::mpsc::Receiver<Event>) {
    std::thread::Builder::new()
        .name("orbit-events".into())
        .spawn(move || {
            for ev in rx {
                match ev {
                    Event::DeviceAdded(d) => listener.on_device_added(d),
                    Event::DeviceChanged(d) => listener.on_device_changed(d),
                    Event::DeviceRemoved(id) => listener.on_device_removed(id),
                    Event::PairRequest(r) => listener.on_pair_request(r),
                    Event::PairResult(r) => listener.on_pair_result(r),
                    Event::Packet { device_id, ty, body } => listener.on_packet(device_id, ty, body),
                    Event::Transfer(t) => listener.on_transfer(t),
                    Event::QrChanged(u) => listener.on_pairing_qr_changed(u),
                    Event::Log(l, m) => listener.on_log(l, m),
                }
            }
        })
        .expect("spawn event thread");
}

#[uniffi::export]
impl OrbitNode {
    /// Create a node. Loads (or creates) the identity in `config.data_dir`. Does not touch the
    /// network until [`OrbitNode::start`].
    #[uniffi::constructor]
    pub fn new(config: NodeConfig, listener: Arc<dyn NodeListener>) -> Result<Arc<Self>, OrbitError> {
        if config.data_dir.trim().is_empty() || config.download_dir.trim().is_empty() {
            return Err(OrbitError::InvalidArgument("data_dir and download_dir are required".into()));
        }
        let data_dir = PathBuf::from(&config.data_dir);
        let identity = load_or_create_identity(&data_dir)?;
        let store = PairedStore::load(&data_dir)?;
        let relay_url = match config.relay_url.as_deref().filter(|u| !u.trim().is_empty()) {
            Some(u) => Some(normalize_base(u).map_err(OrbitError::InvalidArgument)?),
            None => None,
        };
        let runtime = tokio::runtime::Builder::new_multi_thread()
            .worker_threads(2)
            .max_blocking_threads(8)
            .thread_keep_alive(std::time::Duration::from_secs(5))
            .thread_name("orbit-core")
            .enable_all()
            .build()
            .map_err(|e| OrbitError::Internal(e.to_string()))?;
        let (tx, rx) = std::sync::mpsc::channel();
        event_thread(listener, rx);
        let settings = Settings {
            name: config.device_name,
            device_type: config.device_type,
            platform: config.platform,
            app_version: config.app_version,
            capabilities: config.capabilities,
            relay_url,
            download_dir: PathBuf::from(config.download_dir),
            auto_accept_files: config.auto_accept_files,
            listen_port: config.listen_port,
            enable_discovery: config.enable_discovery,
            verbose: config.verbose_logs,
            auto_dial: true,
        };
        let inner = Inner::new(identity, settings, store, tx, runtime.handle().clone());
        inner.frames.spawn();
        Ok(Arc::new(Self {
            inner,
            runtime: Mutex::new(Some(runtime)),
        }))
    }

    /// Start listening, discovery, the dialer and relay rooms. Idempotent.
    pub fn start(&self) -> Result<(), OrbitError> {
        self.inner.start()
    }

    /// Stop all networking. The node can be started again.
    pub fn stop(&self) {
        self.inner.stop()
    }

    pub fn is_running(&self) -> bool {
        self.inner.port().is_some()
    }

    /// Our deviceId (32 hex chars).
    pub fn device_id(&self) -> String {
        self.inner.device_id().to_string()
    }

    pub fn device_name(&self) -> String {
        self.inner.name_and_type().0
    }

    /// The TCP port actually bound (after `start`).
    pub fn listen_port(&self) -> Option<u16> {
        self.inner.port()
    }

    /// Our LAN/Tailscale addresses as `ip:port` (after `start`).
    pub fn local_addresses(&self) -> Vec<String> {
        self.inner.local_addresses()
    }

    /// All known devices: paired (connected or not) and discovered/connected unpaired ones.
    pub fn devices(&self) -> Vec<DeviceInfo> {
        self.inner.devices()
    }

    pub fn device(&self, device_id: String) -> Option<DeviceInfo> {
        self.inner.device_info(&device_id)
    }

    /// Ask a device to pair (numeric comparison). Connects first if needed. Emits
    /// `on_pair_request(incoming=false)` with the SAS once sent, then `on_pair_result`.
    pub fn request_pairing(&self, device_id: String) -> Result<(), OrbitError> {
        self.inner.request_pairing(&device_id)
    }

    /// Accept a pending incoming pair request (after the user compared the SAS).
    pub fn accept_pairing(&self, device_id: String) -> Result<(), OrbitError> {
        self.inner.accept_pairing(&device_id)
    }

    pub fn reject_pairing(&self, device_id: String) -> Result<(), OrbitError> {
        self.inner.reject_pairing(&device_id)
    }

    /// Unpair on both sides (sends `unpair` if connected) and forget the device's key.
    pub fn unpair(&self, device_id: String) -> Result<(), OrbitError> {
        self.inner.unpair(&device_id)
    }

    /// Change our display name (sent to connected peers, re-announced). Not persisted: pass the
    /// new name in `NodeConfig.device_name` next launch.
    pub fn rename_self(&self, name: String) -> Result<(), OrbitError> {
        let name = name.trim().to_string();
        if name.is_empty() {
            return Err(OrbitError::InvalidArgument("name must not be empty".into()));
        }
        self.inner.rename(&name);
        Ok(())
    }

    /// Set or clear (`None`/empty) the relay URL. Reconnects relay rooms. Not persisted.
    pub fn set_relay_url(&self, url: Option<String>) -> Result<(), OrbitError> {
        self.inner.set_relay_url(url)
    }

    pub fn relay_url(&self) -> Option<String> {
        self.inner.settings.read().unwrap().relay_url.clone()
    }

    pub fn set_auto_accept_files(&self, enabled: bool) {
        self.inner.settings.write().unwrap().auto_accept_files = enabled;
    }

    /// Dial `host:port` directly (e.g. a Tailscale address typed by the user).
    pub fn connect_address(&self, address: String) -> Result<(), OrbitError> {
        self.inner.connect_address(&address)
    }

    /// Show-QR side: returns `orbit://pair?d=…` and keeps the node in the relay pairing room
    /// until [`OrbitNode::stop_pairing_qr`]. Calling again returns the same URI.
    pub fn pairing_qr_uri(&self) -> Result<String, OrbitError> {
        self.inner.pairing_qr_uri()
    }

    /// New token (invalidates the previous QR). Also emits `on_pairing_qr_changed`.
    pub fn rotate_pairing_qr(&self) -> Result<String, OrbitError> {
        self.inner.rotate_pairing_qr()
    }

    /// The QR is no longer on screen: leave the pairing room, invalidate the token.
    pub fn stop_pairing_qr(&self) {
        self.inner.stop_pairing_qr()
    }

    /// Scan side: pair with the device in a scanned `orbit://pair?d=…` URI. Dials every address
    /// and the relay pairing room in parallel. Returns the target deviceId immediately; the
    /// outcome arrives via `on_pair_result` (times out after 90 s).
    pub fn pair_from_qr(&self, uri: String) -> Result<String, OrbitError> {
        self.inner.pair_from_qr(&uri)
    }

    /// Send any application packet to a paired device on its best live link.
    /// `body_json` must be a JSON object ("" means `{}`). Pairing, `device.info` and `file.*`
    /// are managed by the core and rejected here.
    pub fn send_packet(&self, device_id: String, packet_type: String, body_json: String) -> Result<(), OrbitError> {
        let body = parse_body(&body_json)?;
        self.inner.send_packet(&device_id, &packet_type, body)
    }

    /// Send to every connected paired device. Returns how many devices it was sent to.
    pub fn broadcast_packet(&self, packet_type: String, body_json: String) -> Result<u32, OrbitError> {
        let body = parse_body(&body_json)?;
        self.inner.broadcast_packet(&packet_type, body)
    }

    pub fn send_ping(&self, device_id: String, message: Option<String>) -> Result<(), OrbitError> {
        let body = match message {
            Some(m) => json!({ "message": m }),
            None => json!({}),
        };
        self.inner.send_packet(&device_id, types::PING, body)
    }

    pub fn send_clipboard(&self, device_id: String, text: String) -> Result<(), OrbitError> {
        self.inner.send_packet(&device_id, types::CLIPBOARD, json!({ "text": text }))
    }

    /// Broadcast our battery state to all connected paired devices.
    pub fn send_battery(&self, level: u8, charging: bool) -> Result<u32, OrbitError> {
        self.inner
            .broadcast_packet(types::BATTERY, json!({ "level": level.min(100), "charging": charging }))
    }

    pub fn share_url(&self, device_id: String, url: String) -> Result<(), OrbitError> {
        self.inner.send_packet(&device_id, types::SHARE_URL, json!({ "url": url }))
    }

    pub fn share_text(&self, device_id: String, text: String) -> Result<(), OrbitError> {
        self.inner.send_packet(&device_id, types::SHARE_TEXT, json!({ "text": text }))
    }

    pub fn find_my_phone(&self, device_id: String) -> Result<(), OrbitError> {
        self.inner.send_packet(&device_id, types::FINDMYPHONE, json!({}))
    }

    /// Offer a file to a paired, connected device. Returns the transfer id.
    pub fn send_file(&self, device_id: String, path: String) -> Result<String, OrbitError> {
        self.inner.send_file(&device_id, &path)
    }

    /// Like `send_file`, plus the v1.1 `file.offer` fields: `purpose` ("screenshot" | "photo" |
    /// "fs" | "share"; `None` = user send) and `target_dir` (folder to upload into, for
    /// `fs.put`; advisory for the receiver).
    pub fn send_file_with_options(
        &self,
        device_id: String,
        path: String,
        purpose: Option<String>,
        target_dir: Option<String>,
    ) -> Result<String, OrbitError> {
        self.inner.send_file_with_options(&device_id, &path, purpose, target_dir)
    }

    /// Send a live frame (§6b) to a paired device: `channel` (1 = screen) + opaque `data`
    /// (max ~1 MiB). Returns immediately. Latest-wins: an older frame on the same channel that
    /// has not been sent yet is dropped. Packets always go first; frames and file chunks share
    /// the remaining bandwidth.
    pub fn send_frame(&self, device_id: String, channel: u8, data: Vec<u8>) -> Result<(), OrbitError> {
        self.inner.send_frame(&device_id, channel, &data)
    }

    /// Register (or clear with `None`) the receiver of live frames. Frames arriving while no
    /// listener is set are dropped.
    pub fn set_frame_listener(&self, listener: Option<Arc<dyn FrameListener>>) {
        self.inner.frames.set_listener(listener);
    }

    /// Offer several files; returns one transfer id per path (fails fast on the first error).
    pub fn send_files(&self, device_id: String, paths: Vec<String>) -> Result<Vec<String>, OrbitError> {
        paths.iter().map(|p| self.inner.send_file(&device_id, p)).collect()
    }

    /// Accept an incoming offer (only needed when auto-accept is off).
    pub fn accept_transfer(&self, transfer_id: String) -> Result<(), OrbitError> {
        self.inner.accept_transfer(&transfer_id)
    }

    pub fn reject_transfer(&self, transfer_id: String) -> Result<(), OrbitError> {
        self.inner.reject_transfer(&transfer_id)
    }

    /// Cancel an incoming or outgoing transfer (notifies the peer).
    pub fn cancel_transfer(&self, transfer_id: String) -> Result<(), OrbitError> {
        self.inner.cancel_transfer(&transfer_id)
    }

    /// Active and recently finished transfers.
    pub fn transfers(&self) -> Vec<TransferInfo> {
        self.inner.transfers()
    }

    /// Run the protocol over a platform-owned byte stream (BLE L2CAP). The core writes through
    /// `sink`; the app pushes received bytes into the returned [`AttachedStream`].
    pub fn attach_stream(&self, sink: Arc<dyn StreamSink>, transport: Transport) -> Result<Arc<AttachedStream>, OrbitError> {
        let cancel = self.inner.running_cancel().ok_or(OrbitError::NotStarted)?;
        let _g = self.inner.rt.enter();
        Ok(attach(self.inner.clone(), sink, transport, &cancel))
    }

    /// Hint from the app that connectivity changed (Wi-Fi joined/left, VPN up/down):
    /// re-announces, resets dial backoff, redials, and reconnects relay sockets.
    pub fn network_changed(&self) {
        self.inner.network_changed()
    }
}

/// Rust-only helpers (not exported over FFI).
impl OrbitNode {
    /// Disable the background dialer (explicit `connect_address`/pairing dials still work).
    /// Used by tests that must control which transports exist.
    #[doc(hidden)]
    pub fn set_auto_dial(&self, enabled: bool) {
        self.inner.settings.write().unwrap().auto_dial = enabled;
    }
}

impl Drop for OrbitNode {
    fn drop(&mut self) {
        self.inner.stop();
        self.inner.close_events();
        self.inner.frames.close();
        if let Some(rt) = self.runtime.lock().unwrap().take() {
            rt.shutdown_background();
        }
    }
}
