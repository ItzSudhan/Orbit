#![allow(dead_code)]

use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use orbit_core::*;

#[derive(Debug, Clone)]
pub enum Ev {
    Added(DeviceInfo),
    Changed(DeviceInfo),
    Removed(String),
    PairReq(PairRequest),
    PairRes(PairResult),
    Packet(String, String, String),
    Transfer(TransferInfo),
    Qr(Option<String>),
    Log(LogLevel, String),
}

#[derive(Default)]
pub struct Recorder {
    pub name: String,
    pub events: Mutex<Vec<Ev>>,
}

impl Recorder {
    fn push(&self, e: Ev) {
        if std::env::var("ORBIT_TEST_LOG").is_ok() {
            eprintln!("[{}] {:?}", self.name, e);
        }
        self.events.lock().unwrap().push(e);
    }
    pub fn snapshot(&self) -> Vec<Ev> {
        self.events.lock().unwrap().clone()
    }
    pub fn clear(&self) {
        self.events.lock().unwrap().clear();
    }
    /// Wait for the first event matching `f` (checks already-recorded events too).
    pub fn wait<T>(&self, what: &str, timeout: Duration, f: impl Fn(&Ev) -> Option<T>) -> T {
        let deadline = Instant::now() + timeout;
        loop {
            if let Some(t) = self.events.lock().unwrap().iter().find_map(&f) {
                return t;
            }
            if Instant::now() > deadline {
                panic!("[{}] timed out waiting for {what}; events: {:#?}", self.name, self.snapshot());
            }
            std::thread::sleep(Duration::from_millis(20));
        }
    }
}

impl NodeListener for Recorder {
    fn on_device_added(&self, d: DeviceInfo) {
        self.push(Ev::Added(d))
    }
    fn on_device_changed(&self, d: DeviceInfo) {
        self.push(Ev::Changed(d))
    }
    fn on_device_removed(&self, id: String) {
        self.push(Ev::Removed(id))
    }
    fn on_pair_request(&self, r: PairRequest) {
        self.push(Ev::PairReq(r))
    }
    fn on_pair_result(&self, r: PairResult) {
        self.push(Ev::PairRes(r))
    }
    fn on_packet(&self, id: String, ty: String, body: String) {
        self.push(Ev::Packet(id, ty, body))
    }
    fn on_transfer(&self, t: TransferInfo) {
        self.push(Ev::Transfer(t))
    }
    fn on_pairing_qr_changed(&self, uri: Option<String>) {
        self.push(Ev::Qr(uri))
    }
    fn on_log(&self, level: LogLevel, message: String) {
        self.push(Ev::Log(level, message))
    }
}

pub struct TestNode {
    pub node: Arc<OrbitNode>,
    pub rec: Arc<Recorder>,
    pub data: std::path::PathBuf,
    pub downloads: std::path::PathBuf,
    pub dir: Option<tempfile::TempDir>,
}

pub fn config(name: &str, data: &std::path::Path, downloads: &std::path::Path, port: Option<u16>, relay: Option<String>) -> NodeConfig {
    NodeConfig {
        data_dir: data.to_string_lossy().into(),
        download_dir: downloads.to_string_lossy().into(),
        device_name: name.into(),
        device_type: DeviceType::Laptop,
        platform: Platform::Macos,
        app_version: "test".into(),
        relay_url: relay,
        capabilities: vec![],
        listen_port: Some(port.unwrap_or(0)),
        enable_discovery: false,
        auto_accept_files: true,
        verbose_logs: true,
    }
}

impl TestNode {
    pub fn new(name: &str, relay: Option<String>) -> Self {
        let dir = tempfile::tempdir().unwrap();
        let data = dir.path().join("data");
        let downloads = dir.path().join("downloads");
        let mut n = Self::with_dirs(name, &data, &downloads, None, relay);
        n.dir = Some(dir);
        n
    }

    pub fn with_dirs(name: &str, data: &std::path::Path, downloads: &std::path::Path, port: Option<u16>, relay: Option<String>) -> Self {
        let rec = Arc::new(Recorder { name: name.into(), ..Default::default() });
        let node = OrbitNode::new(config(name, data, downloads, port, relay), rec.clone()).unwrap();
        node.start().unwrap();
        Self { node, rec, data: data.into(), downloads: downloads.into(), dir: None }
    }

    pub fn id(&self) -> String {
        self.node.device_id()
    }

    pub fn addr(&self) -> String {
        format!("127.0.0.1:{}", self.node.listen_port().unwrap())
    }

    pub fn wait_device(&self, what: &str, id: &str, timeout: Duration, f: impl Fn(&DeviceInfo) -> bool) -> DeviceInfo {
        let deadline = Instant::now() + timeout;
        loop {
            if let Some(d) = self.node.device(id.to_string()) {
                if f(&d) {
                    return d;
                }
            }
            if Instant::now() > deadline {
                panic!(
                    "[{}] timed out waiting for device {id}: {what}; now {:?}\nevents: {:#?}",
                    self.rec.name,
                    self.node.device(id.to_string()),
                    self.rec.snapshot()
                );
            }
            std::thread::sleep(Duration::from_millis(20));
        }
    }
}

pub const T: Duration = Duration::from_secs(15);

/// Numeric-comparison pairing initiated by `a`, accepted by `b`. Asserts both SAS match.
pub fn pair(a: &TestNode, b: &TestNode) {
    a.rec.clear();
    b.rec.clear();
    a.node.request_pairing(b.id()).unwrap();
    let sas_b = b.rec.wait("incoming pair request", T, |e| match e {
        Ev::PairReq(r) if r.incoming && r.device.id == a.id() => Some(r.sas.clone()),
        _ => None,
    });
    let sas_a = a.rec.wait("outgoing pair request", T, |e| match e {
        Ev::PairReq(r) if !r.incoming && r.device.id == b.id() => Some(r.sas.clone()),
        _ => None,
    });
    assert_eq!(sas_a, sas_b, "SAS must match on both sides");
    assert_eq!(sas_a.len(), 6);
    b.node.accept_pairing(a.id()).unwrap();
    for (n, other) in [(a, b), (b, a)] {
        n.rec.wait("pair result", T, |e| match e {
            Ev::PairRes(r) if r.device_id == other.id() && r.outcome == PairOutcome::Paired => Some(()),
            _ => None,
        });
        n.wait_device("paired", &other.id(), T, |d| d.paired);
    }
}

pub fn wait_packet(n: &TestNode, from: &str, ty: &str) -> serde_json::Value {
    let body = n.rec.wait(&format!("packet {ty}"), T, |e| match e {
        Ev::Packet(id, t, b) if id == from && t == ty => Some(b.clone()),
        _ => None,
    });
    serde_json::from_str(&body).unwrap()
}

pub fn wait_transfer_final(n: &TestNode, id: &str, timeout: Duration) -> TransferInfo {
    n.rec.wait(&format!("transfer {id} final"), timeout, |e| match e {
        Ev::Transfer(t) if t.id == id && matches!(t.state, TransferState::Completed | TransferState::Failed | TransferState::Cancelled | TransferState::Rejected) => Some(t.clone()),
        _ => None,
    })
}

/// Deterministic pseudo-random bytes.
pub fn test_bytes(len: usize, seed: u64) -> Vec<u8> {
    let mut x = seed.wrapping_mul(6364136223846793005).wrapping_add(1442695040888963407);
    (0..len)
        .map(|_| {
            x ^= x << 13;
            x ^= x >> 7;
            x ^= x << 17;
            (x >> 24) as u8
        })
        .collect()
}

/// Send `data` as a file from `a` to `b` and verify the received bytes. Returns the path on b.
pub fn transfer_and_verify(a: &TestNode, b: &TestNode, name: &str, data: &[u8], timeout: Duration) -> String {
    let src_dir = a.data.parent().unwrap().join("outbox");
    std::fs::create_dir_all(&src_dir).unwrap();
    let src = src_dir.join(name);
    std::fs::write(&src, data).unwrap();
    let tid = a.node.send_file(b.id(), src.to_string_lossy().into()).unwrap();
    let sent = wait_transfer_final(a, &tid, timeout);
    let recv = wait_transfer_final(b, &tid, timeout);
    assert_eq!(sent.state, TransferState::Completed, "sender: {sent:?}");
    assert_eq!(recv.state, TransferState::Completed, "receiver: {recv:?}");
    assert_eq!(recv.size, data.len() as u64);
    let path = recv.path.clone().unwrap();
    let got = std::fs::read(&path).unwrap();
    assert!(got == data, "received bytes differ");
    path
}
