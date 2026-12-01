//! Relay transport (PROTOCOL.md §7): one WebSocket per room, peers control messages,
//! fresh handshake whenever the other device (re)appears, ping keepalive, reconnect with backoff.

use std::collections::HashSet;
use std::sync::{Arc, OnceLock};
use std::time::{Duration, Instant};

use futures_util::{SinkExt, StreamExt};
use tokio::sync::{mpsc, watch};
use tokio_tungstenite::tungstenite::protocol::WebSocketConfig;
use tokio_tungstenite::tungstenite::Message;
use tokio_tungstenite::Connector;
use tokio_util::sync::CancellationToken;

use crate::crypto::{Cipher, KeyPair};
use crate::frame::{FRAME_ENCRYPTED, FRAME_HELLO, MAX_RELAY_MESSAGE};
use crate::handshake::{derive, hello_frame, parse_hello};
use crate::node::Inner;
use crate::session::SessionHandle;
use crate::types::{LogLevel, Transport};

const PING_INTERVAL: Duration = Duration::from_secs(50);
const RX_TIMEOUT: Duration = Duration::from_secs(130);
const CONNECT_TIMEOUT: Duration = Duration::from_secs(15);
const MAX_BACKOFF: Duration = Duration::from_secs(60);
pub const CLOSE_ROOM_FULL: u16 = 4009;

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum RoomKind {
    /// Room shared with one paired device.
    Paired { peer: String },
    /// Our own pairing room while the QR is shown (any device may join).
    PairingHost,
    /// The pairing room of a device whose QR we scanned.
    PairingGuest { peer: String },
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct RoomSpec {
    pub base_url: String,
    pub room_id: String,
    pub kind: RoomKind,
}

impl RoomSpec {
    pub fn key(&self) -> String {
        format!("{}|{}", self.base_url, self.room_id)
    }
    fn expected_peer(&self) -> Option<&str> {
        match &self.kind {
            RoomKind::Paired { peer } | RoomKind::PairingGuest { peer } => Some(peer),
            RoomKind::PairingHost => None,
        }
    }
}

/// Normalize a relay base URL: http(s) → ws(s), strip trailing slashes.
pub fn normalize_base(url: &str) -> Result<String, String> {
    let u = url.trim().trim_end_matches('/');
    let u = if let Some(r) = u.strip_prefix("https://") {
        format!("wss://{r}")
    } else if let Some(r) = u.strip_prefix("http://") {
        format!("ws://{r}")
    } else {
        u.to_string()
    };
    if !(u.starts_with("wss://") || u.starts_with("ws://")) {
        return Err(format!("relay URL must be ws://, wss://, http:// or https://: {url}"));
    }
    url::Url::parse(&u).map_err(|e| format!("bad relay URL {url}: {e}"))?;
    Ok(u)
}

pub fn room_url(base: &str, room_id: &str, device_id: &str) -> String {
    format!("{base}/v1/room/{room_id}?device={device_id}")
}

fn tls_config() -> Arc<rustls::ClientConfig> {
    static CFG: OnceLock<Arc<rustls::ClientConfig>> = OnceLock::new();
    CFG.get_or_init(|| {
        let mut roots = rustls::RootCertStore::empty();
        roots.extend(webpki_roots::TLS_SERVER_ROOTS.iter().cloned());
        let cfg = rustls::ClientConfig::builder_with_provider(Arc::new(
            rustls::crypto::ring::default_provider(),
        ))
        .with_safe_default_protocol_versions()
        .expect("ring supports default TLS versions")
        .with_root_certificates(roots)
        .with_no_client_auth();
        Arc::new(cfg)
    })
    .clone()
}

enum Exit {
    Cancelled,
    NetChanged,
    Lost(String),
}

pub async fn run_room(
    node: Arc<Inner>,
    spec: RoomSpec,
    cancel: CancellationToken,
    mut net: watch::Receiver<u64>,
) {
    let url = room_url(&spec.base_url, &spec.room_id, node.device_id());
    let mut backoff = Duration::from_secs(1);
    loop {
        if cancel.is_cancelled() {
            return;
        }
        let ws_cfg = WebSocketConfig::default()
            .max_message_size(Some(MAX_RELAY_MESSAGE + 1024))
            .max_frame_size(Some(MAX_RELAY_MESSAGE + 1024));
        let connector = if url.starts_with("wss://") {
            Connector::Rustls(tls_config())
        } else {
            Connector::Plain
        };
        let connect = tokio_tungstenite::connect_async_tls_with_config(
            url.as_str(),
            Some(ws_cfg),
            true,
            Some(connector),
        );
        let res = tokio::select! {
            _ = cancel.cancelled() => return,
            r = tokio::time::timeout(CONNECT_TIMEOUT, connect) => r,
        };
        let mut immediate = false;
        match res {
            Ok(Ok((ws, _resp))) => {
                backoff = Duration::from_secs(1);
                node.log(LogLevel::Debug, format!("relay connected: room {} ({:?})", spec.room_id, spec.kind));
                match run_connected(&node, &spec, ws, &cancel, &mut net).await {
                    Exit::Cancelled => return,
                    Exit::NetChanged => immediate = true,
                    Exit::Lost(why) => node.log(LogLevel::Debug, format!("relay room {} lost: {why}", spec.room_id)),
                }
            }
            Ok(Err(e)) => node.log(LogLevel::Debug, format!("relay connect {} failed: {e}", spec.base_url)),
            Err(_) => node.log(LogLevel::Debug, format!("relay connect {} timed out", spec.base_url)),
        }
        if immediate {
            continue;
        }
        let jitter = Duration::from_millis(u64::from(crate::crypto::random_bytes::<1>()[0]) * 4);
        tokio::select! {
            _ = cancel.cancelled() => return,
            _ = tokio::time::sleep(backoff + jitter) => {}
            _ = net.changed() => { backoff = Duration::from_secs(1); continue; }
        }
        backoff = (backoff * 2).min(MAX_BACKOFF);
    }
}

struct Current {
    session: SessionHandle,
    cipher: Arc<Cipher>,
}

async fn run_connected<S>(
    node: &Arc<Inner>,
    spec: &RoomSpec,
    ws: tokio_tungstenite::WebSocketStream<S>,
    cancel: &CancellationToken,
    net: &mut watch::Receiver<u64>,
) -> Exit
where
    S: tokio::io::AsyncRead + tokio::io::AsyncWrite + Unpin + Send + 'static,
{
    let (mut sink, mut stream) = ws.split();
    let (out_tx, mut out_rx) = mpsc::channel::<Message>(16);
    let conn_cancel = cancel.child_token();
    let writer_cancel = conn_cancel.clone();
    let writer = tokio::spawn(async move {
        loop {
            let m = tokio::select! {
                _ = writer_cancel.cancelled() => break,
                m = out_rx.recv() => match m { Some(m) => m, None => break },
            };
            if sink.send(m).await.is_err() {
                writer_cancel.cancel();
                break;
            }
        }
        let _ = sink.close().await;
    });

    let me = node.device_id().to_string();
    let expected = spec.expected_peer().map(str::to_string);
    let mut peers: HashSet<String> = HashSet::new();
    let mut pending: Option<KeyPair> = None;
    let mut current: Option<Current> = None;
    let mut last_rx = Instant::now();
    let mut ping = tokio::time::interval_at(tokio::time::Instant::now() + PING_INTERVAL, PING_INTERVAL);

    let send_hello = |eph: &KeyPair| {
        let f = hello_frame(node.identity(), eph, &node.hello_info());
        let tx = out_tx.clone();
        async move { tx.send(Message::Binary(f.into())).await.is_ok() }
    };
    let drop_current = |current: &mut Option<Current>| {
        if let Some(c) = current.take() {
            c.session.close();
            node.unregister_session(&c.session);
        }
    };

    let exit = loop {
        let msg = tokio::select! {
            _ = conn_cancel.cancelled() => {
                break if cancel.is_cancelled() { Exit::Cancelled } else { Exit::Lost("socket writer failed".into()) };
            }
            _ = net.changed() => break Exit::NetChanged,
            _ = ping.tick() => {
                if last_rx.elapsed() > RX_TIMEOUT {
                    break Exit::Lost("keepalive timeout".into());
                }
                let _ = out_tx.try_send(Message::Text("ping".into()));
                continue;
            }
            m = stream.next() => m,
        };
        let msg = match msg {
            None => break Exit::Lost("closed".into()),
            Some(Err(e)) => break Exit::Lost(e.to_string()),
            Some(Ok(m)) => m,
        };
        last_rx = Instant::now();
        match msg {
            Message::Text(t) => {
                let t = t.as_str();
                if t == "pong" {
                    continue;
                }
                let Ok(v) = serde_json::from_str::<serde_json::Value>(t) else { continue };
                if v.get("t").and_then(|x| x.as_str()) != Some("peers") {
                    continue;
                }
                let now: HashSet<String> = v
                    .get("peers")
                    .and_then(|p| p.as_array())
                    .map(|a| {
                        a.iter()
                            .filter_map(|x| x.as_str())
                            .filter(|x| *x != me)
                            .map(str::to_string)
                            .collect()
                    })
                    .unwrap_or_default();
                // Current session's peer left → drop it.
                if let Some(c) = &current {
                    if !now.contains(&c.session.peer_id) {
                        drop_current(&mut current);
                    }
                }
                let appeared: Vec<String> = now.difference(&peers).cloned().collect();
                peers = now;
                for p in appeared {
                    if expected.as_deref().is_some_and(|e| e != p) {
                        continue;
                    }
                    // New peer appeared: fresh handshake, discard any old relay session.
                    drop_current(&mut current);
                    let eph = KeyPair::generate();
                    if !send_hello(&eph).await {
                        break;
                    }
                    pending = Some(eph);
                }
            }
            Message::Binary(b) => {
                if b.is_empty() {
                    continue;
                }
                match b[0] {
                    FRAME_HELLO => {
                        let peer = match parse_hello(&b) {
                            Ok(p) => p,
                            Err(e) => {
                                node.log(LogLevel::Debug, format!("relay: bad hello: {e}"));
                                continue;
                            }
                        };
                        if peer.id == me || expected.as_deref().is_some_and(|e| e != peer.id) {
                            continue;
                        }
                        let eph = match pending.take() {
                            Some(e) => e,
                            None => {
                                let e = KeyPair::generate();
                                if !send_hello(&e).await {
                                    break Exit::Lost("send failed".into());
                                }
                                e
                            }
                        };
                        let keys = match derive(node.identity(), &eph, &peer) {
                            Ok(k) => k,
                            Err(e) => {
                                node.log(LogLevel::Warn, format!("relay handshake failed: {e}"));
                                continue;
                            }
                        };
                        drop_current(&mut current);
                        let (session, mut queues) = match node.register_session(
                            &peer,
                            &keys.sas,
                            Transport::Relay,
                            false,
                            None,
                            Some(spec.room_id.clone()),
                        ) {
                            Ok(x) => x,
                            Err(e) => {
                                node.log(LogLevel::Debug, format!("relay session rejected: {e}"));
                                continue;
                            }
                        };
                        let cipher = Arc::new(Cipher::new(&keys));
                        let (c2, tx, closed, n2) =
                            (cipher.clone(), out_tx.clone(), session.closed.clone(), node.clone());
                        tokio::spawn(async move {
                            loop {
                                let pt = tokio::select! {
                                    _ = closed.cancelled() => break,
                                    m = queues.next() => match m { Some(m) => m, None => break },
                                };
                                let frame = c2.seal(&pt);
                                if frame.len() > MAX_RELAY_MESSAGE {
                                    n2.log(LogLevel::Warn, format!("dropping {} byte frame: exceeds relay limit", frame.len()));
                                    continue;
                                }
                                if tx.send(Message::Binary(frame.into())).await.is_err() {
                                    closed.cancel();
                                    break;
                                }
                            }
                        });
                        current = Some(Current { session, cipher });
                    }
                    FRAME_ENCRYPTED => {
                        let Some(c) = &current else { continue };
                        match c.cipher.open(&b) {
                            Ok(pt) => {
                                let s = c.session.clone();
                                node.handle_plaintext(&s, pt).await;
                            }
                            // Likely a stale frame from a previous handshake; ignore.
                            Err(_) => node.log(LogLevel::Debug, "relay: undecryptable frame ignored".into()),
                        }
                    }
                    _ => {}
                }
            }
            Message::Close(frame) => {
                let code = frame.as_ref().map(|f| u16::from(f.code));
                if code == Some(CLOSE_ROOM_FULL) {
                    node.log(LogLevel::Warn, format!("relay room {} is full (4009)", spec.room_id));
                }
                break Exit::Lost(format!("closed by relay ({code:?})"));
            }
            _ => {}
        }
        if current.as_ref().is_some_and(|c| !c.session.is_open()) {
            drop_current(&mut current);
        }
    };
    drop_current(&mut current);
    conn_cancel.cancel();
    let _ = writer.await;
    exit
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn urls() {
        assert_eq!(normalize_base("https://r.example.dev/").unwrap(), "wss://r.example.dev");
        assert_eq!(normalize_base("ws://127.0.0.1:9000").unwrap(), "ws://127.0.0.1:9000");
        assert!(normalize_base("ftp://x").is_err());
        assert_eq!(
            room_url("wss://r", &"a".repeat(32), &"b".repeat(32)),
            format!("wss://r/v1/room/{}?device={}", "a".repeat(32), "b".repeat(32))
        );
    }
}
