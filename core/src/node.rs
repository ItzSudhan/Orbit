//! The node: owns identity, stores, live sessions, pairing state, relay rooms, discovery and
//! the dialer. Transports call into [`Inner`] to register sessions and deliver plaintext.

use std::collections::{HashMap, HashSet};
use std::path::PathBuf;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex, RwLock};
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};

use base64::engine::general_purpose::STANDARD as B64;
use base64::Engine;
use serde_json::{json, Value};
use tokio::sync::{watch, Notify};
use tokio_util::sync::CancellationToken;

use crate::crypto::{pairing_room_id, paired_room_id, KeyPair};
use crate::discovery::{self, Discovered, Mdns};
use crate::frame::{live_frame_plaintext, parse_live_frame, MAX_LIVE_FRAME_PAYLOAD, PLAIN_CHUNK, PLAIN_LIVE_FRAME, PLAIN_PACKET};
use crate::handshake::{LocalHelloInfo, PeerHello};
use crate::packet::{allowed_unpaired, core_managed, types, DeviceInfoBody, Packet, ALL_CAPABILITIES};
use crate::pairing::{new_token, token_eq, QrPayload};
use crate::session::{new_session, NewSession, SessionHandle, SessionQueues};
use crate::store::{PairedDevice, PairedStore};
use crate::transfer::Transfer;
use crate::transport::relay::{normalize_base, run_room, RoomKind, RoomSpec};
use crate::transport::tcp;
use crate::types::*;

const DIAL_INTERVAL: Duration = Duration::from_secs(15);
const DIAL_BACKOFF_START: Duration = Duration::from_secs(5);
const DIAL_BACKOFF_MAX: Duration = Duration::from_secs(60);
const DISCOVERY_TTL: Duration = Duration::from_secs(90);
const QR_GUEST_TIMEOUT: Duration = Duration::from_secs(90);
const SIMULTANEOUS_WINDOW: Duration = Duration::from_secs(5);
/// Largest packet JSON accepted from the app (fits a relay message with framing overhead).
pub const MAX_PACKET_JSON: usize = crate::frame::MAX_RELAY_MESSAGE - 64;

pub fn now_ms() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as u64)
        .unwrap_or(0)
}

/// Events delivered to the app's listener on the event thread.
pub enum Event {
    DeviceAdded(DeviceInfo),
    DeviceChanged(DeviceInfo),
    DeviceRemoved(String),
    PairRequest(PairRequest),
    PairResult(PairResult),
    Packet { device_id: String, ty: String, body: String },
    Transfer(TransferInfo),
    QrChanged(Option<String>),
    Log(LogLevel, String),
}

pub struct Settings {
    pub name: String,
    pub device_type: DeviceType,
    pub platform: Platform,
    pub app_version: String,
    pub capabilities: Vec<String>,
    pub relay_url: Option<String>,
    pub download_dir: PathBuf,
    pub auto_accept_files: bool,
    pub listen_port: Option<u16>,
    pub enable_discovery: bool,
    pub verbose: bool,
    /// Background dialing of known addresses (dial loop). Rust-only switch used by tests.
    pub auto_dial: bool,
}

#[derive(Default)]
pub struct PeerState {
    pub name: String,
    pub device_type: String,
    pub platform: String,
    pub app_version: Option<String>,
    pub capabilities: Vec<String>,
    pub addresses: Vec<String>,
    pub relay: Option<String>,
    pub battery: Option<BatteryState>,
    pub last_seen_ms: Option<u64>,
    pub discovered_at: Option<Instant>,
    pub sessions: Vec<SessionHandle>,
    pub identity_mismatch: bool,
}

impl PeerState {
    fn remember_address(&mut self, a: &str) {
        if !self.addresses.iter().any(|x| x == a) {
            self.addresses.insert(0, a.to_string());
            self.addresses.truncate(crate::store::MAX_REMEMBERED_ADDRESSES);
        }
    }
    fn live(&self) -> impl Iterator<Item = &SessionHandle> {
        self.sessions.iter().filter(|s| s.is_open())
    }
    fn has_live(&self, t: Transport) -> bool {
        self.live().any(|s| s.transport == t)
    }
}

struct PendingPair {
    session_id: u64,
}

struct QrGuest {
    token: String,
    relay: Option<String>,
    key: [u8; 32],
    deadline: Instant,
}

#[derive(Default)]
pub struct State {
    pub peers: HashMap<String, PeerState>,
    announced: HashSet<String>,
    pending_out: HashMap<String, PendingPair>,
    pending_in: HashMap<String, PendingPair>,
    qr_host_token: Option<String>,
    qr_guest: HashMap<String, QrGuest>,
    rooms: HashMap<String, CancellationToken>,
    pub transfers: HashMap<uuid::Uuid, Transfer>,
    dialing: HashSet<String>,
    dial_backoff: HashMap<String, (Instant, Duration)>,
}

pub struct Running {
    pub cancel: CancellationToken,
    pub port: u16,
    mdns: Option<Arc<Mdns>>,
    announce_kick: Arc<Notify>,
    dial_kick: Arc<Notify>,
}

pub struct Inner {
    identity: KeyPair,
    device_id: String,
    pub settings: RwLock<Settings>,
    pub store: Mutex<PairedStore>,
    pub state: Mutex<State>,
    events: Mutex<Option<std::sync::mpsc::Sender<Event>>>,
    next_id: AtomicU64,
    pub running: Mutex<Option<Running>>,
    net_tx: watch::Sender<u64>,
    pub rt: tokio::runtime::Handle,
    pub frames: Arc<crate::live::FrameMailbox>,
}

impl Inner {
    pub fn new(
        identity: KeyPair,
        settings: Settings,
        store: PairedStore,
        events: std::sync::mpsc::Sender<Event>,
        rt: tokio::runtime::Handle,
    ) -> Arc<Self> {
        let device_id = crate::crypto::device_id(&identity.public_bytes());
        let (net_tx, _) = watch::channel(0u64);
        Arc::new(Self {
            identity,
            device_id,
            settings: RwLock::new(settings),
            store: Mutex::new(store),
            state: Mutex::new(State::default()),
            events: Mutex::new(Some(events)),
            next_id: AtomicU64::new(1),
            running: Mutex::new(None),
            net_tx,
            rt,
            frames: Arc::new(crate::live::FrameMailbox::default()),
        })
    }

    // ---------------------------------------------------------------- basics

    pub fn identity(&self) -> &KeyPair {
        &self.identity
    }

    pub fn device_id(&self) -> &str {
        &self.device_id
    }

    pub fn static_key_b64(&self) -> String {
        B64.encode(self.identity.public_bytes())
    }

    pub fn hello_info(&self) -> LocalHelloInfo {
        let s = self.settings.read().unwrap();
        LocalHelloInfo {
            name: s.name.clone(),
            device_type: s.device_type.as_str().into(),
            platform: s.platform.as_str().into(),
        }
    }

    pub fn name_and_type(&self) -> (String, String) {
        let s = self.settings.read().unwrap();
        (s.name.clone(), s.device_type.as_str().to_string())
    }

    pub fn emit(&self, ev: Event) {
        if let Some(tx) = self.events.lock().unwrap().as_ref() {
            let _ = tx.send(ev);
        }
    }

    pub fn close_events(&self) {
        self.events.lock().unwrap().take();
    }

    pub fn log(&self, level: LogLevel, msg: String) {
        if level == LogLevel::Debug && !self.settings.read().unwrap().verbose {
            return;
        }
        self.emit(Event::Log(level, msg));
    }

    pub fn is_paired(&self, id: &str) -> bool {
        self.store.lock().unwrap().contains(id)
    }

    pub fn running_cancel(&self) -> Option<CancellationToken> {
        self.running.lock().unwrap().as_ref().map(|r| r.cancel.clone())
    }

    pub fn port(&self) -> Option<u16> {
        self.running.lock().unwrap().as_ref().map(|r| r.port)
    }

    pub fn local_addresses(&self) -> Vec<String> {
        match self.port() {
            Some(p) => discovery::local_ipv4s().into_iter().map(|ip| format!("{ip}:{p}")).collect(),
            None => vec![],
        }
    }

    fn device_info_packet(&self) -> Packet {
        let s = self.settings.read().unwrap();
        let caps = if s.capabilities.is_empty() {
            ALL_CAPABILITIES.iter().map(|c| c.to_string()).collect()
        } else {
            s.capabilities.clone()
        };
        let body = DeviceInfoBody {
            name: s.name.clone(),
            device_type: s.device_type.as_str().into(),
            platform: s.platform.as_str().into(),
            app_version: s.app_version.clone(),
            capabilities: caps,
            addresses: vec![],
            relay: s.relay_url.clone(),
        };
        drop(s);
        let body = DeviceInfoBody {
            addresses: self.local_addresses(),
            ..body
        };
        Packet::new(types::DEVICE_INFO, serde_json::to_value(body).expect("serializes"))
    }

    // ---------------------------------------------------------------- device views

    fn build_info(&self, id: &str, st: &State, pd: Option<&PairedDevice>) -> Option<DeviceInfo> {
        let ps = st.peers.get(id);
        if ps.is_none() && pd.is_none() {
            return None;
        }
        let pick = |a: Option<&str>, b: Option<&str>| {
            a.filter(|x| !x.is_empty()).or(b).unwrap_or("").to_string()
        };
        let name = pick(ps.map(|p| p.name.as_str()), pd.map(|p| p.name.as_str()));
        let dtype = pick(ps.map(|p| p.device_type.as_str()), pd.map(|p| p.device_type.as_str()));
        let platform = pick(ps.map(|p| p.platform.as_str()), pd.map(|p| p.platform.as_str()));
        let mut live: Vec<&SessionHandle> = ps.map(|p| p.live().collect()).unwrap_or_default();
        live.sort_by(|a, b| {
            b.transport
                .rank()
                .cmp(&a.transport.rank())
                .then(b.established.cmp(&a.established))
        });
        let mut transports: Vec<Transport> = Vec::new();
        for s in &live {
            if !transports.contains(&s.transport) {
                transports.push(s.transport);
            }
        }
        let mut addresses: Vec<String> = Vec::new();
        for a in ps
            .map(|p| p.addresses.iter())
            .into_iter()
            .flatten()
            .chain(pd.map(|p| p.addresses.iter()).into_iter().flatten())
        {
            if !addresses.contains(a) {
                addresses.push(a.clone());
            }
        }
        let last_seen = ps
            .and_then(|p| p.last_seen_ms)
            .or(pd.map(|p| p.last_seen_ms).filter(|t| *t > 0));
        Some(DeviceInfo {
            id: id.to_string(),
            name,
            device_type: DeviceType::parse(&dtype),
            platform: Platform::parse(&platform),
            paired: pd.is_some(),
            connected: !live.is_empty(),
            active_transport: transports.first().copied(),
            transports,
            addresses,
            battery: ps.and_then(|p| p.battery.clone()),
            last_seen_ms: last_seen,
            app_version: ps.and_then(|p| p.app_version.clone()),
            capabilities: ps.map(|p| p.capabilities.clone()).unwrap_or_default(),
            identity_mismatch: ps.is_some_and(|p| p.identity_mismatch),
        })
    }

    pub fn device_info(&self, id: &str) -> Option<DeviceInfo> {
        let st = self.state.lock().unwrap();
        let store = self.store.lock().unwrap();
        self.build_info(id, &st, store.get(id))
    }

    pub fn devices(&self) -> Vec<DeviceInfo> {
        let st = self.state.lock().unwrap();
        let store = self.store.lock().unwrap();
        let mut ids: Vec<&String> = st.peers.keys().collect();
        for pd in store.all() {
            if !st.peers.contains_key(&pd.id) {
                ids.push(&pd.id);
            }
        }
        let mut out: Vec<DeviceInfo> = ids
            .into_iter()
            .filter_map(|id| self.build_info(id, &st, store.get(id)))
            .collect();
        out.sort_by(|a, b| b.paired.cmp(&a.paired).then(a.name.cmp(&b.name)));
        out
    }

    /// Emit added/changed for a device (or removed if it no longer exists).
    pub fn emit_device(&self, id: &str) {
        let ev = {
            let mut st = self.state.lock().unwrap();
            let store = self.store.lock().unwrap();
            match self.build_info(id, &st, store.get(id)) {
                Some(info) => {
                    if st.announced.insert(id.to_string()) {
                        Event::DeviceAdded(info)
                    } else {
                        Event::DeviceChanged(info)
                    }
                }
                None => {
                    if st.announced.remove(id) {
                        Event::DeviceRemoved(id.to_string())
                    } else {
                        return;
                    }
                }
            }
        };
        self.emit(ev);
    }

    pub fn best_session(&self, id: &str) -> Option<SessionHandle> {
        let st = self.state.lock().unwrap();
        st.peers.get(id).and_then(|p| {
            p.live()
                .max_by(|a, b| {
                    a.transport
                        .rank()
                        .cmp(&b.transport.rank())
                        .then(a.established.cmp(&b.established))
                })
                .cloned()
        })
    }

    fn session_by_id(&self, peer: &str, sid: u64) -> Option<SessionHandle> {
        let st = self.state.lock().unwrap();
        st.peers
            .get(peer)
            .and_then(|p| p.live().find(|s| s.id == sid).cloned())
    }

    /// Wait up to `timeout` for any live session with `id`.
    pub async fn wait_best_session(&self, id: &str, timeout: Duration, cancel: &CancellationToken) -> Option<SessionHandle> {
        let deadline = Instant::now() + timeout;
        loop {
            if let Some(s) = self.best_session(id) {
                return Some(s);
            }
            if Instant::now() >= deadline || cancel.is_cancelled() {
                return None;
            }
            tokio::select! {
                _ = cancel.cancelled() => return None,
                _ = tokio::time::sleep(Duration::from_millis(150)) => {}
            }
        }
    }

    // ---------------------------------------------------------------- sessions

    /// Called by a transport after a successful hello exchange.
    pub fn register_session(
        self: &Arc<Self>,
        peer: &PeerHello,
        sas: &str,
        transport: Transport,
        dialed_by_me: bool,
        dial_addr: Option<String>,
        room: Option<String>,
    ) -> Result<(SessionHandle, SessionQueues), String> {
        if peer.id == self.device_id {
            return Err("connected to self".into());
        }
        let parent = self.running_cancel().ok_or("node stopped")?;
        // Identity-mismatch rule (§4).
        let paired_key = self.store.lock().unwrap().get(&peer.id).map(|p| p.static_key_bytes());
        if let Some(k) = paired_key {
            if k != Some(peer.static_key) {
                self.state.lock().unwrap().peers.entry(peer.id.clone()).or_default().identity_mismatch = true;
                self.log(LogLevel::Error, format!("identity mismatch for paired device {}: link closed", peer.id));
                self.emit_device(&peer.id);
                return Err("identity mismatch".into());
            }
        }
        let paired = paired_key.is_some();
        let (session, queues) = new_session(
            NewSession {
                id: self.next_id.fetch_add(1, Ordering::Relaxed),
                peer_id: peer.id.clone(),
                peer_static: peer.static_key,
                transport,
                dialed_by_me,
                sas: sas.to_string(),
                room: room.clone(),
                dial_addr: dial_addr.clone(),
            },
            &parent,
        );
        let mut to_close = Vec::new();
        let qr_token;
        {
            let mut st = self.state.lock().unwrap();
            let lower_is_me = self.device_id.as_str() < peer.id.as_str();
            let ps = st.peers.entry(peer.id.clone()).or_default();
            // Duplicate links: one live session per peer per transport.
            for e in ps.sessions.iter().filter(|s| s.is_open() && s.transport == transport) {
                let same_link_class = match transport {
                    Transport::Relay => e.room == room,
                    _ => true,
                };
                if !same_link_class {
                    continue;
                }
                if transport == Transport::Lan
                    && e.dialed_by_me != dialed_by_me
                    && e.established.elapsed() < SIMULTANEOUS_WINDOW
                {
                    // Simultaneous links: keep the one dialed by the lower deviceId.
                    if e.dialed_by_me == lower_is_me {
                        return Err("duplicate LAN link (keeping the one dialed by the lower id)".into());
                    }
                }
                to_close.push(e.clone());
            }
            let close_ids: HashSet<u64> = to_close.iter().map(|s| s.id).collect();
            ps.sessions.retain(|s| s.is_open() && !close_ids.contains(&s.id));
            ps.sessions.push(session.clone());
            ps.name = peer.name.clone();
            ps.device_type = peer.device_type.clone();
            ps.platform = peer.platform.clone();
            ps.last_seen_ms = Some(now_ms());
            ps.identity_mismatch = false;
            if let Some(a) = &dial_addr {
                ps.remember_address(a);
            }
            st.dial_backoff.remove(&peer.id);
            qr_token = match st.qr_guest.get(&peer.id) {
                Some(g) if g.key == peer.static_key && !st.pending_out.contains_key(&peer.id) => {
                    Some(g.token.clone())
                }
                _ => None,
            };
            if qr_token.is_some() {
                st.pending_out.insert(peer.id.clone(), PendingPair { session_id: session.id });
            }
        }
        for s in to_close {
            s.close();
        }
        if paired {
            let mut store = self.store.lock().unwrap();
            if let Some(pd) = store.get_mut(&peer.id) {
                pd.last_seen_ms = now_ms();
                let mut changed = pd.name != peer.name;
                pd.name = peer.name.clone();
                if let Some(a) = &dial_addr {
                    changed |= pd.remember_address(a);
                }
                if changed {
                    let _ = store.save();
                }
            }
        }
        session.send_packet(&self.device_info_packet());
        if let Some(token) = qr_token {
            session.send_packet(&Packet::new(types::PAIR_REQUEST, json!({ "token": token })));
            if let Some(d) = self.device_info(&peer.id) {
                self.emit(Event::PairRequest(PairRequest { device: d, sas: sas.to_string(), incoming: false }));
            }
        }
        self.log(
            LogLevel::Info,
            format!(
                "session up: {} ({}) via {:?}{} sas={}",
                peer.name,
                peer.id,
                transport,
                if paired { " [paired]" } else { "" },
                sas
            ),
        );
        self.emit_device(&peer.id);
        Ok((session, queues))
    }

    pub fn unregister_session(self: &Arc<Self>, s: &SessionHandle) {
        let mut failed_pair = false;
        let removed_peer;
        {
            let mut st = self.state.lock().unwrap();
            let Some(ps) = st.peers.get_mut(&s.peer_id) else { return };
            if !ps.sessions.iter().any(|x| x.id == s.id) {
                return;
            }
            ps.sessions.retain(|x| x.id != s.id && x.is_open());
            let no_sessions = ps.sessions.is_empty();
            let discovered_recently = ps.discovered_at.is_some_and(|t| t.elapsed() < DISCOVERY_TTL);
            let st = &mut *st;
            for map in [&mut st.pending_out, &mut st.pending_in] {
                if map.get(&s.peer_id).is_some_and(|p| p.session_id == s.id) {
                    map.remove(&s.peer_id);
                    failed_pair = true;
                }
            }
            removed_peer = no_sessions
                && !discovered_recently
                && !st.qr_guest.contains_key(&s.peer_id)
                && !self.store.lock().unwrap().contains(&s.peer_id);
            if removed_peer {
                st.peers.remove(&s.peer_id);
            }
        }
        self.log(LogLevel::Info, format!("session down: {} via {:?}", s.peer_id, s.transport));
        if failed_pair {
            self.emit_pair_result(&s.peer_id, PairOutcome::Failed, Some("disconnected".into()));
        }
        self.emit_device(&s.peer_id);
    }

    // ---------------------------------------------------------------- inbound

    pub async fn handle_plaintext(self: &Arc<Self>, s: &SessionHandle, pt: Vec<u8>) {
        if pt.is_empty() {
            return;
        }
        if let Some(ps) = self.state.lock().unwrap().peers.get_mut(&s.peer_id) {
            ps.last_seen_ms = Some(now_ms());
        }
        match pt[0] {
            PLAIN_PACKET => {
                let Some(p) = Packet::parse(&pt[1..]) else {
                    self.log(LogLevel::Debug, "dropping malformed packet".into());
                    return;
                };
                self.handle_packet(s, p).await;
            }
            PLAIN_CHUNK if self.is_paired(&s.peer_id) => self.on_chunk(s, &pt[1..]).await,
            PLAIN_LIVE_FRAME if self.is_paired(&s.peer_id) => {
                if let Some((channel, payload)) = parse_live_frame(&pt[1..]) {
                    self.frames.post(&s.peer_id, channel, payload.to_vec());
                }
            }
            _ => {}
        }
    }

    async fn handle_packet(self: &Arc<Self>, s: &SessionHandle, p: Packet) {
        let paired = self.is_paired(&s.peer_id);
        if !paired && !allowed_unpaired(&p.ty) {
            self.log(LogLevel::Debug, format!("dropping {} from unpaired {}", p.ty, s.peer_id));
            return;
        }
        match p.ty.as_str() {
            types::DEVICE_INFO => self.on_device_info(s, &p),
            types::PAIR_REQUEST => self.on_pair_request(s, p.str_field("token").map(str::to_string)),
            types::PAIR_ACCEPT => self.on_pair_accept(s),
            types::PAIR_REJECT => self.on_pair_reject(s),
            types::UNPAIR => self.on_unpair(s),
            t if t.starts_with("file.") => self.on_file_packet(s, &p).await,
            t => {
                if t == types::BATTERY {
                    let level = p.body.get("level").and_then(Value::as_f64).map(|l| l.clamp(0.0, 100.0).round() as u64);
                    let charging = p.body.get("charging").and_then(Value::as_bool).unwrap_or(false);
                    if let Some(level) = level {
                        if let Some(ps) = self.state.lock().unwrap().peers.get_mut(&s.peer_id) {
                            ps.battery = Some(BatteryState { level: level.min(100) as u8, charging });
                        }
                        self.emit_device(&s.peer_id);
                    }
                }
                self.emit(Event::Packet {
                    device_id: s.peer_id.clone(),
                    ty: p.ty.clone(),
                    body: p.body.to_string(),
                });
            }
        }
    }

    fn on_device_info(self: &Arc<Self>, s: &SessionHandle, p: &Packet) {
        let Ok(info) = serde_json::from_value::<DeviceInfoBody>(p.body.clone()) else { return };
        let relay = info.relay.as_deref().and_then(|r| normalize_base(r).ok());
        {
            let mut st = self.state.lock().unwrap();
            let Some(ps) = st.peers.get_mut(&s.peer_id) else { return };
            if !info.name.is_empty() {
                ps.name = info.name.clone();
            }
            if !info.device_type.is_empty() {
                ps.device_type = info.device_type.clone();
            }
            if !info.platform.is_empty() {
                ps.platform = info.platform.clone();
            }
            ps.app_version = Some(info.app_version.clone()).filter(|v| !v.is_empty());
            ps.capabilities = info.capabilities.clone();
            for a in info.addresses.iter().rev() {
                if a.parse::<std::net::SocketAddr>().is_ok() {
                    ps.remember_address(a);
                }
            }
            ps.relay = relay.clone();
        }
        let mut relay_changed = false;
        {
            let mut store = self.store.lock().unwrap();
            if let Some(pd) = store.get_mut(&s.peer_id) {
                if !info.name.is_empty() {
                    pd.name = info.name.clone();
                }
                if !info.device_type.is_empty() {
                    pd.device_type = info.device_type.clone();
                }
                if !info.platform.is_empty() {
                    pd.platform = info.platform.clone();
                }
                for a in info.addresses.iter().rev() {
                    if a.parse::<std::net::SocketAddr>().is_ok() {
                        pd.remember_address(a);
                    }
                }
                relay_changed = pd.relay != relay;
                pd.relay = relay;
                let _ = store.save();
            }
        }
        if relay_changed {
            self.reconcile_rooms();
        }
        self.emit_device(&s.peer_id);
    }

    // ---------------------------------------------------------------- pairing

    fn emit_pair_result(&self, id: &str, outcome: PairOutcome, message: Option<String>) {
        let name = self.device_info(id).map(|d| d.name).unwrap_or_default();
        self.emit(Event::PairResult(PairResult {
            device_id: id.to_string(),
            device_name: name,
            outcome,
            message,
        }));
    }

    fn on_pair_request(self: &Arc<Self>, s: &SessionHandle, token: Option<String>) {
        if self.is_paired(&s.peer_id) {
            // Peer lost its pairing but we still trust this key: confirm.
            s.send_packet(&Packet::empty(types::PAIR_ACCEPT));
            self.log(LogLevel::Info, format!("re-confirmed pairing with {}", s.peer_id));
            return;
        }
        if let Some(t) = &token {
            let host = self.state.lock().unwrap().qr_host_token.clone();
            match host {
                Some(h) if token_eq(&h, t) => {
                    s.send_packet(&Packet::empty(types::PAIR_ACCEPT));
                    self.complete_pairing(s);
                    // Rotate the token so the QR on screen is single-use.
                    let uri = {
                        let mut st = self.state.lock().unwrap();
                        st.qr_host_token = Some(new_token());
                        drop(st);
                        self.current_qr_uri()
                    };
                    self.emit(Event::QrChanged(uri));
                    return;
                }
                _ => self.log(
                    LogLevel::Warn,
                    format!("pairing token from {} does not match the QR on screen; asking the user", s.peer_id),
                ),
            }
        }
        self.state
            .lock()
            .unwrap()
            .pending_in
            .insert(s.peer_id.clone(), PendingPair { session_id: s.id });
        if let Some(d) = self.device_info(&s.peer_id) {
            self.emit(Event::PairRequest(PairRequest { device: d, sas: s.sas.clone(), incoming: true }));
        }
    }

    fn on_pair_accept(self: &Arc<Self>, s: &SessionHandle) {
        let ours = {
            let st = self.state.lock().unwrap();
            st.pending_out.get(&s.peer_id).is_some_and(|p| p.session_id == s.id)
        };
        if ours {
            self.complete_pairing(s);
        } else {
            self.log(LogLevel::Debug, format!("ignoring unsolicited pair.accept from {}", s.peer_id));
        }
    }

    fn on_pair_reject(self: &Arc<Self>, s: &SessionHandle) {
        let had = {
            let mut st = self.state.lock().unwrap();
            let a = st.pending_out.remove(&s.peer_id).is_some();
            let b = st.pending_in.remove(&s.peer_id).is_some();
            let c = st.qr_guest.remove(&s.peer_id).is_some();
            a || b || c
        };
        if had {
            self.reconcile_rooms();
            self.emit_pair_result(&s.peer_id, PairOutcome::Rejected, None);
        }
    }

    fn on_unpair(self: &Arc<Self>, s: &SessionHandle) {
        let removed = self.store.lock().unwrap().remove(&s.peer_id).ok().flatten();
        if removed.is_some() {
            self.after_unpair(&s.peer_id, "unpaired by the other device");
        }
    }

    fn after_unpair(self: &Arc<Self>, id: &str, why: &str) {
        self.cancel_transfers_for(id, "unpaired");
        self.reconcile_rooms();
        // Relay sessions only exist inside paired rooms; close them.
        {
            let st = self.state.lock().unwrap();
            if let Some(ps) = st.peers.get(id) {
                for s in ps.sessions.iter().filter(|s| s.transport == Transport::Relay) {
                    s.close();
                }
            }
        }
        self.emit_pair_result(id, PairOutcome::Unpaired, Some(why.to_string()));
        self.emit_device(id);
    }

    /// Store the peer as paired (after `pair.accept` was sent or received on `s`).
    fn complete_pairing(self: &Arc<Self>, s: &SessionHandle) {
        let (name, dtype, platform, mut addresses, relay) = {
            let mut st = self.state.lock().unwrap();
            st.pending_out.remove(&s.peer_id);
            st.pending_in.remove(&s.peer_id);
            st.qr_guest.remove(&s.peer_id);
            match st.peers.get(&s.peer_id) {
                Some(p) => (
                    p.name.clone(),
                    p.device_type.clone(),
                    p.platform.clone(),
                    p.addresses.clone(),
                    p.relay.clone(),
                ),
                None => return,
            }
        };
        if let Some(a) = &s.dial_addr {
            addresses.retain(|x| x != a);
            addresses.insert(0, a.clone());
        }
        addresses.truncate(crate::store::MAX_REMEMBERED_ADDRESSES);
        let pd = PairedDevice {
            id: s.peer_id.clone(),
            name,
            device_type: dtype,
            platform,
            static_key: B64.encode(s.peer_static),
            addresses,
            relay,
            paired_at_ms: now_ms(),
            last_seen_ms: now_ms(),
        };
        if let Err(e) = self.store.lock().unwrap().upsert(pd) {
            self.log(LogLevel::Error, format!("failed to save pairing: {e}"));
        }
        self.log(LogLevel::Info, format!("paired with {}", s.peer_id));
        self.emit_pair_result(&s.peer_id, PairOutcome::Paired, None);
        self.emit_device(&s.peer_id);
        self.reconcile_rooms();
    }

    pub fn request_pairing(self: &Arc<Self>, id: &str) -> Result<(), OrbitError> {
        let cancel = self.running_cancel().ok_or(OrbitError::NotStarted)?;
        if self.is_paired(id) {
            return Err(OrbitError::InvalidArgument(format!("{id} is already paired")));
        }
        if self.device_info(id).is_none() {
            return Err(OrbitError::NotFound(id.to_string()));
        }
        let node = self.clone();
        let id = id.to_string();
        self.rt.spawn(async move {
            if node.best_session(&id).is_none() {
                node.dial_peer_now(&id);
            }
            let Some(s) = node.wait_best_session(&id, Duration::from_secs(10), &cancel).await else {
                node.emit_pair_result(&id, PairOutcome::Failed, Some("device not reachable".into()));
                return;
            };
            node.state
                .lock()
                .unwrap()
                .pending_out
                .insert(id.clone(), PendingPair { session_id: s.id });
            s.send_packet(&Packet::empty(types::PAIR_REQUEST));
            if let Some(d) = node.device_info(&id) {
                node.emit(Event::PairRequest(PairRequest { device: d, sas: s.sas.clone(), incoming: false }));
            }
        });
        Ok(())
    }

    pub fn accept_pairing(self: &Arc<Self>, id: &str) -> Result<(), OrbitError> {
        let p = self
            .state
            .lock()
            .unwrap()
            .pending_in
            .remove(id)
            .ok_or_else(|| OrbitError::NotFound(format!("no pending pair request from {id}")))?;
        let s = self
            .session_by_id(id, p.session_id)
            .ok_or_else(|| OrbitError::NotConnected(id.to_string()))?;
        s.send_packet(&Packet::empty(types::PAIR_ACCEPT));
        self.complete_pairing(&s);
        Ok(())
    }

    pub fn reject_pairing(self: &Arc<Self>, id: &str) -> Result<(), OrbitError> {
        let p = self
            .state
            .lock()
            .unwrap()
            .pending_in
            .remove(id)
            .ok_or_else(|| OrbitError::NotFound(format!("no pending pair request from {id}")))?;
        if let Some(s) = self.session_by_id(id, p.session_id) {
            s.send_packet(&Packet::empty(types::PAIR_REJECT));
        }
        self.emit_pair_result(id, PairOutcome::Rejected, None);
        Ok(())
    }

    pub fn unpair(self: &Arc<Self>, id: &str) -> Result<(), OrbitError> {
        if !self.is_paired(id) {
            return Err(OrbitError::NotPaired(id.to_string()));
        }
        let sessions: Vec<SessionHandle> = self
            .state
            .lock()
            .unwrap()
            .peers
            .get(id)
            .map(|p| p.live().cloned().collect())
            .unwrap_or_default();
        for s in &sessions {
            s.send_packet(&Packet::empty(types::UNPAIR));
        }
        self.store.lock().unwrap().remove(id)?;
        // Give the unpair packet a moment to flush before relay links are closed.
        let node = self.clone();
        let id = id.to_string();
        self.rt.spawn(async move {
            tokio::time::sleep(Duration::from_millis(300)).await;
            node.after_unpair(&id, "unpaired");
        });
        Ok(())
    }

    // ---------------------------------------------------------------- QR pairing

    fn current_qr_uri(&self) -> Option<String> {
        let token = self.state.lock().unwrap().qr_host_token.clone()?;
        let s = self.settings.read().unwrap();
        let p = QrPayload {
            id: self.device_id.clone(),
            name: s.name.clone(),
            k: self.static_key_b64(),
            a: vec![],
            r: s.relay_url.clone(),
            t: token,
        };
        drop(s);
        Some(QrPayload { a: self.local_addresses(), ..p }.to_uri())
    }

    pub fn pairing_qr_uri(self: &Arc<Self>) -> Result<String, OrbitError> {
        if self.port().is_none() {
            return Err(OrbitError::NotStarted);
        }
        let activated = {
            let mut st = self.state.lock().unwrap();
            if st.qr_host_token.is_none() {
                st.qr_host_token = Some(new_token());
                true
            } else {
                false
            }
        };
        if activated {
            self.reconcile_rooms();
        }
        self.current_qr_uri().ok_or(OrbitError::Internal("no QR".into()))
    }

    pub fn rotate_pairing_qr(self: &Arc<Self>) -> Result<String, OrbitError> {
        if self.port().is_none() {
            return Err(OrbitError::NotStarted);
        }
        self.state.lock().unwrap().qr_host_token = Some(new_token());
        self.reconcile_rooms();
        let uri = self.current_qr_uri().ok_or(OrbitError::Internal("no QR".into()))?;
        self.emit(Event::QrChanged(Some(uri.clone())));
        Ok(uri)
    }

    pub fn stop_pairing_qr(self: &Arc<Self>) {
        let was = self.state.lock().unwrap().qr_host_token.take().is_some();
        if was {
            self.reconcile_rooms();
            self.emit(Event::QrChanged(None));
        }
    }

    pub fn pair_from_qr(self: &Arc<Self>, uri: &str) -> Result<String, OrbitError> {
        if self.port().is_none() {
            return Err(OrbitError::NotStarted);
        }
        let p = QrPayload::parse(uri).map_err(|e| OrbitError::InvalidQr(e.to_string()))?;
        if p.id == self.device_id {
            return Err(OrbitError::InvalidQr("this is our own QR code".into()));
        }
        let key = p.static_key().ok_or(OrbitError::InvalidQr("bad key".into()))?;
        let relay = p.r.as_deref().and_then(|r| normalize_base(r).ok());
        if self.is_paired(&p.id) {
            // Already paired: just make sure we connect.
            self.dial_peer_now(&p.id);
            return Ok(p.id);
        }
        let existing = {
            let mut st = self.state.lock().unwrap();
            st.qr_guest.insert(
                p.id.clone(),
                QrGuest {
                    token: p.t.clone(),
                    relay: relay.clone(),
                    key,
                    deadline: Instant::now() + QR_GUEST_TIMEOUT,
                },
            );
            let ps = st.peers.entry(p.id.clone()).or_default();
            if ps.name.is_empty() {
                ps.name = p.name.clone();
            }
            ps.relay = relay;
            for a in p.a.iter().rev() {
                ps.remember_address(a);
            }
            st.dial_backoff.remove(&p.id);
            st.peers.get(&p.id).and_then(|ps| {
                ps.live()
                    .filter(|s| s.peer_static == key)
                    .max_by_key(|s| s.transport.rank())
                    .cloned()
            })
        };
        self.emit_device(&p.id);
        if let Some(s) = existing {
            self.state
                .lock()
                .unwrap()
                .pending_out
                .insert(p.id.clone(), PendingPair { session_id: s.id });
            s.send_packet(&Packet::new(types::PAIR_REQUEST, json!({ "token": p.t })));
        } else {
            self.dial_addresses(&p.id, p.a.clone());
        }
        self.reconcile_rooms();
        Ok(p.id)
    }

    // ---------------------------------------------------------------- relay rooms

    pub fn reconcile_rooms(self: &Arc<Self>) {
        let Some(cancel) = self.running_cancel() else { return };
        let own_relay = self.settings.read().unwrap().relay_url.clone();
        let mut desired: Vec<RoomSpec> = Vec::new();
        {
            let store = self.store.lock().unwrap();
            for pd in store.all() {
                let url = own_relay.clone().or_else(|| pd.relay.clone());
                let (Some(url), Some(k)) = (url, pd.static_key_bytes()) else { continue };
                if let Ok(room) = paired_room_id(&self.identity, &k) {
                    desired.push(RoomSpec {
                        base_url: url,
                        room_id: room,
                        kind: RoomKind::Paired { peer: pd.id.clone() },
                    });
                }
            }
        }
        let mut st = self.state.lock().unwrap();
        if let (Some(_), Some(url)) = (&st.qr_host_token, &own_relay) {
            desired.push(RoomSpec {
                base_url: url.clone(),
                room_id: pairing_room_id(&self.identity.public_bytes()),
                kind: RoomKind::PairingHost,
            });
        }
        for (peer, g) in &st.qr_guest {
            if let Some(url) = &g.relay {
                desired.push(RoomSpec {
                    base_url: url.clone(),
                    room_id: pairing_room_id(&g.key),
                    kind: RoomKind::PairingGuest { peer: peer.clone() },
                });
            }
        }
        let keys: HashSet<String> = desired.iter().map(RoomSpec::key).collect();
        st.rooms.retain(|k, tok| {
            let keep = keys.contains(k);
            if !keep {
                tok.cancel();
            }
            keep
        });
        for spec in desired {
            let key = spec.key();
            if st.rooms.contains_key(&key) {
                continue;
            }
            let tok = cancel.child_token();
            st.rooms.insert(key, tok.clone());
            let node = self.clone();
            let net = self.net_tx.subscribe();
            self.rt.spawn(run_room(node, spec, tok, net));
        }
    }

    // ---------------------------------------------------------------- discovery & dialing

    /// Record a discovered device. Returns true if it was previously unknown.
    pub fn on_discovered(self: &Arc<Self>, d: Discovered) -> bool {
        let (unknown, dial_now) = {
            let mut st = self.state.lock().unwrap();
            let unknown = !st.peers.contains_key(&d.id);
            let ps = st.peers.entry(d.id.clone()).or_default();
            let fresh = ps.discovered_at.is_none_or(|t| t.elapsed() > DISCOVERY_TTL);
            ps.discovered_at = Some(Instant::now());
            ps.last_seen_ms = Some(now_ms());
            if ps.name.is_empty() || ps.live().next().is_none() {
                if !d.name.is_empty() {
                    ps.name = d.name.clone();
                }
                if !d.device_type.is_empty() {
                    ps.device_type = d.device_type.clone();
                }
            }
            for a in &d.addresses {
                ps.remember_address(&a.to_string());
            }
            let no_lan = !ps.has_live(Transport::Lan);
            (unknown || fresh, no_lan && self.device_id.as_str() < d.id.as_str())
        };
        if unknown {
            self.emit_device(&d.id);
        }
        if dial_now {
            self.dial_addresses(&d.id, d.addresses.iter().map(|a| a.to_string()).collect());
        }
        unknown
    }

    fn dial_peer_now(self: &Arc<Self>, id: &str) {
        let addrs = self
            .device_info(id)
            .map(|d| d.addresses)
            .unwrap_or_default();
        self.dial_addresses(id, addrs);
    }

    /// Connect to the first reachable address of `peer` (all tried in parallel).
    pub fn dial_addresses(self: &Arc<Self>, peer: &str, addrs: Vec<String>) {
        let Some(cancel) = self.running_cancel() else { return };
        if addrs.is_empty() {
            return;
        }
        if !self.state.lock().unwrap().dialing.insert(peer.to_string()) {
            return;
        }
        let node = self.clone();
        let peer = peer.to_string();
        self.rt.spawn(async move {
            let mut set = tokio::task::JoinSet::new();
            for a in addrs {
                set.spawn(async move {
                    let r = tokio::time::timeout(
                        Duration::from_secs(4),
                        tokio::net::TcpStream::connect(a.clone()),
                    )
                    .await;
                    match r {
                        Ok(Ok(s)) => Ok((a, s)),
                        _ => Err(()),
                    }
                });
            }
            let mut connected = None;
            loop {
                tokio::select! {
                    _ = cancel.cancelled() => break,
                    r = set.join_next() => match r {
                        Some(Ok(Ok(x))) => { connected = Some(x); break }
                        Some(_) => continue,
                        None => break,
                    },
                }
            }
            set.abort_all();
            node.state.lock().unwrap().dialing.remove(&peer);
            if let Some((addr, stream)) = connected {
                node.spawn_tcp_link(stream, addr, cancel);
            }
        });
    }

    fn spawn_tcp_link(self: &Arc<Self>, stream: tokio::net::TcpStream, addr: String, cancel: CancellationToken) {
        tcp::configure(&stream);
        let params = crate::transport::stream::LinkParams {
            transport: Transport::Lan,
            dialed_by_me: true,
            dial_addr: Some(addr.clone()),
            label: format!("tcp->{addr}"),
        };
        self.rt
            .spawn(crate::transport::stream::run_stream_link(self.clone(), stream, params, cancel));
    }

    pub fn connect_address(self: &Arc<Self>, addr: &str) -> Result<(), OrbitError> {
        let cancel = self.running_cancel().ok_or(OrbitError::NotStarted)?;
        let addr = addr.trim().to_string();
        if !addr.contains(':') {
            return Err(OrbitError::InvalidArgument("expected host:port".into()));
        }
        let node = self.clone();
        self.rt.spawn(async move {
            match tokio::time::timeout(Duration::from_secs(5), tokio::net::TcpStream::connect(addr.clone())).await {
                Ok(Ok(s)) => node.spawn_tcp_link(s, addr, cancel),
                Ok(Err(e)) => node.log(LogLevel::Warn, format!("connect {addr} failed: {e}")),
                Err(_) => node.log(LogLevel::Warn, format!("connect {addr} timed out")),
            }
        });
        Ok(())
    }

    fn dial_pass(self: &Arc<Self>) {
        if !self.settings.read().unwrap().auto_dial {
            return;
        }
        let paired: Vec<(String, Vec<String>)> = self
            .store
            .lock()
            .unwrap()
            .all()
            .map(|p| (p.id.clone(), p.addresses.clone()))
            .collect();
        let mut todo: Vec<(String, Vec<String>)> = Vec::new();
        {
            let mut st = self.state.lock().unwrap();
            let now = Instant::now();
            let mut cands: Vec<(String, Vec<String>)> = Vec::new();
            for (id, addrs) in paired {
                let mut all = addrs;
                if let Some(ps) = st.peers.get(&id) {
                    if ps.has_live(Transport::Lan) {
                        continue;
                    }
                    for a in &ps.addresses {
                        if !all.contains(a) {
                            all.push(a.clone());
                        }
                    }
                }
                cands.push((id, all));
            }
            for (id, ps) in &st.peers {
                if cands.iter().any(|(c, _)| c == id) || ps.has_live(Transport::Lan) {
                    continue;
                }
                let guest = st.qr_guest.contains_key(id);
                let discovered = ps.discovered_at.filter(|t| t.elapsed() < DISCOVERY_TTL);
                let due = guest
                    || discovered.is_some_and(|t| {
                        self.device_id.as_str() < id.as_str() || t.elapsed() > Duration::from_secs(6)
                    });
                if due && !self.store.lock().unwrap().contains(id) {
                    cands.push((id.clone(), ps.addresses.clone()));
                }
            }
            for (id, addrs) in cands {
                if addrs.is_empty() || st.dialing.contains(&id) {
                    continue;
                }
                let entry = st.dial_backoff.entry(id.clone()).or_insert((now, DIAL_BACKOFF_START));
                if entry.0 > now {
                    continue;
                }
                entry.0 = now + entry.1;
                entry.1 = (entry.1 * 2).min(DIAL_BACKOFF_MAX);
                todo.push((id, addrs));
            }
        }
        for (id, addrs) in todo {
            self.dial_addresses(&id, addrs);
        }
    }

    async fn dial_loop(self: Arc<Self>, kick: Arc<Notify>, cancel: CancellationToken) {
        loop {
            self.dial_pass();
            tokio::select! {
                _ = cancel.cancelled() => return,
                _ = tokio::time::sleep(DIAL_INTERVAL) => {}
                _ = kick.notified() => {}
            }
        }
    }

    async fn sweep_loop(self: Arc<Self>, cancel: CancellationToken) {
        loop {
            tokio::select! {
                _ = cancel.cancelled() => return,
                _ = tokio::time::sleep(Duration::from_secs(20)) => {}
            }
            // Stale discovered devices.
            let mut gone = Vec::new();
            let mut guest_expired = Vec::new();
            {
                let mut st = self.state.lock().unwrap();
                let now = Instant::now();
                st.qr_guest.retain(|id, g| {
                    let keep = g.deadline > now;
                    if !keep {
                        guest_expired.push(id.clone());
                    }
                    keep
                });
                let store = self.store.lock().unwrap();
                let guests: HashSet<String> = st.qr_guest.keys().cloned().collect();
                st.peers.retain(|id, ps| {
                    let keep = store.contains(id)
                        || guests.contains(id)
                        || ps.live().next().is_some()
                        || ps.discovered_at.is_some_and(|t| t.elapsed() < DISCOVERY_TTL);
                    if !keep {
                        gone.push(id.clone());
                    }
                    keep
                });
            }
            for id in guest_expired {
                self.state.lock().unwrap().pending_out.remove(&id);
                self.emit_pair_result(&id, PairOutcome::Failed, Some("timed out waiting for the device".into()));
                self.reconcile_rooms();
                self.emit_device(&id);
            }
            for id in gone {
                self.emit_device(&id);
            }
            self.sweep_transfers();
        }
    }

    pub fn network_changed(self: &Arc<Self>) {
        self.net_tx.send_modify(|v| *v += 1);
        self.state.lock().unwrap().dial_backoff.clear();
        let r = self.running.lock().unwrap();
        if let Some(r) = r.as_ref() {
            r.announce_kick.notify_one();
            r.dial_kick.notify_one();
            if let Some(m) = &r.mdns {
                let _ = m.register(self);
            }
        }
        drop(r);
        self.broadcast_device_info();
    }

    fn broadcast_device_info(&self) {
        let p = self.device_info_packet();
        let st = self.state.lock().unwrap();
        for ps in st.peers.values() {
            for s in ps.live() {
                s.send_packet(&p);
            }
        }
    }

    pub fn rename(self: &Arc<Self>, name: &str) {
        self.settings.write().unwrap().name = name.to_string();
        self.broadcast_device_info();
        let r = self.running.lock().unwrap();
        if let Some(r) = r.as_ref() {
            r.announce_kick.notify_one();
            if let Some(m) = &r.mdns {
                let _ = m.register(self);
            }
        }
    }

    pub fn set_relay_url(self: &Arc<Self>, url: Option<String>) -> Result<(), OrbitError> {
        let url = match url.filter(|u| !u.trim().is_empty()) {
            Some(u) => Some(normalize_base(&u).map_err(OrbitError::InvalidArgument)?),
            None => None,
        };
        self.settings.write().unwrap().relay_url = url;
        self.broadcast_device_info();
        self.reconcile_rooms();
        Ok(())
    }

    // ---------------------------------------------------------------- packets out

    pub fn send_packet(&self, id: &str, ty: &str, body: Value) -> Result<(), OrbitError> {
        if !body.is_object() {
            return Err(OrbitError::InvalidArgument("body must be a JSON object".into()));
        }
        if core_managed(ty) || ty.is_empty() {
            return Err(OrbitError::InvalidArgument(format!(
                "packet type {ty:?} is managed by the core; use the dedicated method"
            )));
        }
        if !self.is_paired(id) {
            return Err(OrbitError::NotPaired(id.to_string()));
        }
        let s = self.best_session(id).ok_or_else(|| OrbitError::NotConnected(id.to_string()))?;
        let packet = Packet::new(ty, body);
        // Must fit one relay message (1 MiB) after the 1+12+16+1 bytes of framing overhead.
        if packet.to_json().len() > MAX_PACKET_JSON {
            return Err(OrbitError::InvalidArgument(format!(
                "packet too large (max {MAX_PACKET_JSON} bytes of JSON)"
            )));
        }
        if s.send_packet(&packet) {
            Ok(())
        } else {
            Err(OrbitError::NotConnected(id.to_string()))
        }
    }

    /// Queue a live frame (latest-wins per channel on the best live session).
    pub fn send_frame(&self, id: &str, channel: u8, data: &[u8]) -> Result<(), OrbitError> {
        if data.len() > MAX_LIVE_FRAME_PAYLOAD {
            return Err(OrbitError::InvalidArgument(format!(
                "frame too large (max {MAX_LIVE_FRAME_PAYLOAD} bytes)"
            )));
        }
        if !self.is_paired(id) {
            return Err(OrbitError::NotPaired(id.to_string()));
        }
        let s = self.best_session(id).ok_or_else(|| OrbitError::NotConnected(id.to_string()))?;
        if s.send_live_frame(channel, live_frame_plaintext(channel, data)) {
            Ok(())
        } else {
            Err(OrbitError::NotConnected(id.to_string()))
        }
    }

    pub fn broadcast_packet(&self, ty: &str, body: Value) -> Result<u32, OrbitError> {
        let ids: Vec<String> = self.store.lock().unwrap().all().map(|p| p.id.clone()).collect();
        let mut n = 0;
        for id in ids {
            if self.send_packet(&id, ty, body.clone()).is_ok() {
                n += 1;
            }
        }
        Ok(n)
    }

    // ---------------------------------------------------------------- lifecycle

    pub fn start(self: &Arc<Self>) -> Result<(), OrbitError> {
        let mut running = self.running.lock().unwrap();
        if running.is_some() {
            return Ok(());
        }
        let (port_pref, discovery_on) = {
            let s = self.settings.read().unwrap();
            (s.listen_port, s.enable_discovery)
        };
        let std_listener = tcp::bind(port_pref)?;
        let port = std_listener.local_addr()?.port();
        let cancel = CancellationToken::new();
        let listener = {
            let _g = self.rt.enter();
            tokio::net::TcpListener::from_std(std_listener)?
        };
        self.rt.spawn(tcp::accept_loop(self.clone(), listener, cancel.clone()));
        let announce_kick = Arc::new(Notify::new());
        let dial_kick = Arc::new(Notify::new());
        let mut mdns = None;
        if discovery_on {
            match Mdns::start(self.clone(), port, cancel.clone()) {
                Ok(m) => mdns = Some(m),
                Err(e) => self.log(LogLevel::Warn, format!("mDNS unavailable: {e}")),
            }
            self.rt
                .spawn(discovery::run_udp(self.clone(), port, announce_kick.clone(), cancel.clone()));
        }
        self.rt.spawn(self.clone().dial_loop(dial_kick.clone(), cancel.clone()));
        self.rt.spawn(self.clone().sweep_loop(cancel.clone()));
        *running = Some(Running {
            cancel,
            port,
            mdns,
            announce_kick,
            dial_kick,
        });
        drop(running);
        self.log(LogLevel::Info, format!("orbit node {} listening on TCP port {port}", self.device_id));
        let ids: Vec<String> = self.store.lock().unwrap().all().map(|p| p.id.clone()).collect();
        for id in ids {
            self.emit_device(&id);
        }
        self.reconcile_rooms();
        Ok(())
    }

    pub fn stop(self: &Arc<Self>) {
        let Some(r) = self.running.lock().unwrap().take() else { return };
        r.cancel.cancel();
        if let Some(m) = &r.mdns {
            m.shutdown();
        }
        let ids: Vec<String> = {
            let mut st = self.state.lock().unwrap();
            st.rooms.clear();
            st.qr_host_token = None;
            st.qr_guest.clear();
            st.pending_in.clear();
            st.pending_out.clear();
            st.dialing.clear();
            st.dial_backoff.clear();
            for ps in st.peers.values_mut() {
                ps.sessions.clear();
            }
            st.peers.keys().cloned().collect()
        };
        self.fail_active_transfers("node stopped");
        for id in ids {
            self.emit_device(&id);
        }
        self.log(LogLevel::Info, "orbit node stopped".into());
    }
}
