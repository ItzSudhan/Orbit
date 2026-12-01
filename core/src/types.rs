//! Records, enums, errors and callback interfaces exposed through UniFFI.

/// Kind of device (PROTOCOL.md §1).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, uniffi::Enum)]
pub enum DeviceType {
    Desktop,
    Laptop,
    Phone,
    Tablet,
    /// A peer sent a value this version does not know.
    Unknown,
}

impl DeviceType {
    pub fn as_str(&self) -> &'static str {
        match self {
            DeviceType::Desktop => "desktop",
            DeviceType::Laptop => "laptop",
            DeviceType::Phone => "phone",
            DeviceType::Tablet => "tablet",
            DeviceType::Unknown => "unknown",
        }
    }
    pub fn parse(s: &str) -> Self {
        match s {
            "desktop" => DeviceType::Desktop,
            "laptop" => DeviceType::Laptop,
            "phone" => DeviceType::Phone,
            "tablet" => DeviceType::Tablet,
            _ => DeviceType::Unknown,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, uniffi::Enum)]
pub enum Platform {
    Macos,
    Android,
    Windows,
    /// Anything else (e.g. the CLI on Linux reports "linux").
    Other,
}

impl Platform {
    pub fn as_str(&self) -> &'static str {
        match self {
            Platform::Macos => "macos",
            Platform::Android => "android",
            Platform::Windows => "windows",
            Platform::Other => "other",
        }
    }
    pub fn parse(s: &str) -> Self {
        match s {
            "macos" => Platform::Macos,
            "android" => Platform::Android,
            "windows" => Platform::Windows,
            _ => Platform::Other,
        }
    }
}

/// Link kinds, ranked lan (3) > bluetooth (2) > relay (1).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord, uniffi::Enum)]
pub enum Transport {
    Relay,
    Bluetooth,
    Lan,
}

impl Transport {
    pub fn rank(&self) -> u8 {
        match self {
            Transport::Lan => 3,
            Transport::Bluetooth => 2,
            Transport::Relay => 1,
        }
    }
}

/// Configuration for [`crate::OrbitNode`].
#[derive(Debug, Clone, uniffi::Record)]
pub struct NodeConfig {
    /// Directory for `identity.key` and `paired.json`. Created if missing.
    pub data_dir: String,
    /// Directory where received files are written. Created if missing.
    pub download_dir: String,
    pub device_name: String,
    pub device_type: DeviceType,
    pub platform: Platform,
    pub app_version: String,
    /// Relay base URL, e.g. `wss://orbit-relay.example.workers.dev`. `None` disables the relay.
    #[uniffi(default = None)]
    pub relay_url: Option<String>,
    /// Capabilities advertised in `device.info`. Empty → all capabilities from PROTOCOL.md §6.
    #[uniffi(default = [])]
    pub capabilities: Vec<String>,
    /// TCP listen port. `None` → 47820 with OS-assigned fallback; `Some(0)` → OS-assigned.
    #[uniffi(default = None)]
    pub listen_port: Option<u16>,
    /// mDNS + UDP broadcast discovery. Disable for tests.
    #[uniffi(default = true)]
    pub enable_discovery: bool,
    /// Auto-accept file offers from paired devices.
    #[uniffi(default = true)]
    pub auto_accept_files: bool,
    /// Forward debug-level log lines to `on_log`.
    #[uniffi(default = false)]
    pub verbose_logs: bool,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct BatteryState {
    pub level: u8,
    pub charging: bool,
}

/// Everything the UI needs to render one device row.
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct DeviceInfo {
    pub id: String,
    pub name: String,
    pub device_type: DeviceType,
    pub platform: Platform,
    pub paired: bool,
    /// True when at least one encrypted session is live.
    pub connected: bool,
    /// The link packets are currently sent on (best live link).
    pub active_transport: Option<Transport>,
    /// All live links, best first.
    pub transports: Vec<Transport>,
    /// Known `ip:port` addresses (reported, discovered, or dialed).
    pub addresses: Vec<String>,
    pub battery: Option<BatteryState>,
    /// Unix time in milliseconds the device was last heard from.
    pub last_seen_ms: Option<u64>,
    pub app_version: Option<String>,
    pub capabilities: Vec<String>,
    /// Set when a link presented a key different from the paired key (link was closed).
    pub identity_mismatch: bool,
}

/// A pairing prompt. `incoming == true`: the peer asked, show Accept/Reject with the SAS.
/// `incoming == false`: we asked, show "Confirm <sas> on the other device".
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct PairRequest {
    pub device: DeviceInfo,
    pub sas: String,
    pub incoming: bool,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum PairOutcome {
    Paired,
    Rejected,
    Unpaired,
    Failed,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct PairResult {
    pub device_id: String,
    pub device_name: String,
    pub outcome: PairOutcome,
    pub message: Option<String>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum TransferDirection {
    Incoming,
    Outgoing,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum TransferState {
    /// Outgoing: offer sent, waiting for the peer. Incoming: waiting for the local user.
    Pending,
    InProgress,
    Completed,
    Failed,
    Cancelled,
    Rejected,
}

impl TransferState {
    pub fn is_final(&self) -> bool {
        matches!(
            self,
            TransferState::Completed
                | TransferState::Failed
                | TransferState::Cancelled
                | TransferState::Rejected
        )
    }
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct TransferInfo {
    pub id: String,
    pub device_id: String,
    pub direction: TransferDirection,
    pub name: String,
    pub size: u64,
    pub mime: String,
    pub bytes_transferred: u64,
    pub state: TransferState,
    /// Outgoing: the source path. Incoming: the final path once `Completed`.
    pub path: Option<String>,
    pub error: Option<String>,
    /// v1.1: `file.offer` purpose: "screenshot" | "photo" | "fs" | "share" (None = user send).
    #[uniffi(default = None)]
    pub purpose: Option<String>,
    /// v1.1: folder the sender asked to upload into (`fs.put`). Advisory only: the core always
    /// saves into the download dir; the app may move the file there if it chooses to.
    #[uniffi(default = None)]
    pub target_dir: Option<String>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, uniffi::Enum)]
pub enum LogLevel {
    Error,
    Warn,
    Info,
    Debug,
}

#[derive(Debug, thiserror::Error, uniffi::Error)]
#[uniffi(flat_error)]
pub enum OrbitError {
    #[error("invalid argument: {0}")]
    InvalidArgument(String),
    #[error("not found: {0}")]
    NotFound(String),
    #[error("device not connected: {0}")]
    NotConnected(String),
    #[error("device not paired: {0}")]
    NotPaired(String),
    #[error("node not started")]
    NotStarted,
    #[error("invalid pairing QR: {0}")]
    InvalidQr(String),
    #[error("I/O error: {0}")]
    Io(String),
    #[error("internal error: {0}")]
    Internal(String),
}

impl From<std::io::Error> for OrbitError {
    fn from(e: std::io::Error) -> Self {
        OrbitError::Io(e.to_string())
    }
}

/// Events from the core. Implemented by the app.
///
/// All methods are invoked on a single dedicated core thread ("orbit-events"), one at a time,
/// in order. Never on the main/UI thread — hop to it yourself. It is safe to call back into
/// `OrbitNode` from inside a callback. Keep callbacks quick; slow callbacks delay later events.
#[uniffi::export(foreign)]
pub trait NodeListener: Send + Sync {
    fn on_device_added(&self, device: DeviceInfo);
    fn on_device_changed(&self, device: DeviceInfo);
    fn on_device_removed(&self, device_id: String);
    fn on_pair_request(&self, request: PairRequest);
    fn on_pair_result(&self, result: PairResult);
    /// An application packet from a paired device (everything except pairing, device.info and
    /// file.* which the core handles). `body_json` is the packet body as a JSON object string.
    fn on_packet(&self, device_id: String, packet_type: String, body_json: String);
    /// Transfer created, progressed (throttled ~4/s) or changed state.
    fn on_transfer(&self, transfer: TransferInfo);
    /// The pairing QR URI changed (rotated after a successful pairing) or was hidden (`None`).
    fn on_pairing_qr_changed(&self, uri: Option<String>);
    fn on_log(&self, level: LogLevel, message: String);
}

/// Receives live frames (PROTOCOL.md §6b, plaintext 0x03), e.g. channel 1 = screen
/// (`width u16 BE ‖ height u16 BE ‖ JPEG`). Implemented by the app, registered with
/// `OrbitNode::set_frame_listener`.
///
/// Called on a dedicated thread ("orbit-frames"), separate from the `NodeListener` thread.
/// Delivery is latest-wins per (device, channel): while a call is in progress, newer frames
/// replace undelivered older ones, so a slow consumer sees fewer frames but never stale ones
/// and never delays packet events. Only frames from paired devices are delivered.
#[uniffi::export(foreign)]
pub trait FrameListener: Send + Sync {
    fn on_frame(&self, device_id: String, channel: u8, data: Vec<u8>);
}

/// The platform side of an attached byte stream (BLE L2CAP). Implemented by the app.
///
/// `write` is called from a core worker thread (never the main thread), one call at a time;
/// it may block until the bytes are written. Return `false` if the stream is broken.
/// `close_stream` is called once when the core is done with the stream: close the platform
/// stream (L2CAP channel / BluetoothSocket).
#[uniffi::export(foreign)]
pub trait StreamSink: Send + Sync {
    fn write(&self, data: Vec<u8>) -> bool;
    fn close_stream(&self);
}
