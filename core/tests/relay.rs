//! Relay transport against an in-test mock relay implementing PROTOCOL.md §7:
//! QR pairing through the pairing room, paired-room session, packets, a file, reconnect after
//! the relay drops every socket, and LAN-over-relay ranking.

mod common;

use std::collections::HashMap;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex};
use std::time::Duration;

use base64::Engine;
use common::*;
use futures_util::{SinkExt, StreamExt};
use orbit_core::pairing::QrPayload;
use orbit_core::*;
use tokio::sync::mpsc;
use tokio_tungstenite::tungstenite::handshake::server::{ErrorResponse, Request, Response};
use tokio_tungstenite::tungstenite::protocol::frame::coding::CloseCode;
use tokio_tungstenite::tungstenite::protocol::CloseFrame;
use tokio_tungstenite::tungstenite::Message;

type Tx = mpsc::UnboundedSender<Message>;
/// (deviceId, connection id, sender)
type Member = (String, u64, Tx);

#[derive(Default)]
struct MockRelay {
    rooms: Mutex<HashMap<String, Vec<Member>>>,
    next: AtomicU64,
    /// Every room id a client joined (for assertions).
    joined: Mutex<Vec<(String, String)>>,
    forwarded: AtomicU64,
}

fn hex32(s: &str) -> bool {
    s.len() == 32 && s.bytes().all(|c| c.is_ascii_digit() || (b'a'..=b'f').contains(&c))
}

impl MockRelay {
    fn broadcast_peers(&self, room: &str) {
        let rooms = self.rooms.lock().unwrap();
        if let Some(members) = rooms.get(room) {
            let peers: Vec<&str> = members.iter().map(|m| m.0.as_str()).collect();
            let msg = serde_json::json!({ "t": "peers", "peers": peers }).to_string();
            for m in members {
                let _ = m.2.send(Message::Text(msg.clone().into()));
            }
        }
    }

    /// Close every socket (simulates a relay restart / network blip).
    fn kick_all(&self) {
        let mut rooms = self.rooms.lock().unwrap();
        for (_, members) in rooms.drain() {
            for m in members {
                let _ = m.2.send(Message::Close(None));
            }
        }
    }

    async fn handle(self: Arc<Self>, stream: tokio::net::TcpStream) {
        let mut target = String::new();
        #[allow(clippy::result_large_err)]
        let cb = |req: &Request, resp: Response| -> Result<Response, ErrorResponse> {
            target = req.uri().to_string();
            Ok(resp)
        };
        let Ok(ws) = tokio_tungstenite::accept_hdr_async(stream, cb).await else { return };
        // /v1/room/<roomId>?device=<deviceId>
        let (path, query) = target.split_once('?').unwrap_or((&target, ""));
        let room = path.strip_prefix("/v1/room/").unwrap_or("").to_string();
        let device = query.strip_prefix("device=").unwrap_or("").to_string();
        let (mut sink, mut rx_ws) = ws.split();
        if !hex32(&room) || !hex32(&device) {
            let _ = sink.send(Message::Close(None)).await;
            return;
        }
        let conn = self.next.fetch_add(1, Ordering::Relaxed);
        let (tx, mut rx) = mpsc::unbounded_channel::<Message>();
        let full = {
            let mut rooms = self.rooms.lock().unwrap();
            let members = rooms.entry(room.clone()).or_default();
            if let Some(i) = members.iter().position(|m| m.0 == device) {
                let old = members.remove(i);
                let _ = old.2.send(Message::Close(None));
            }
            let full = members.len() >= 2;
            if !full {
                members.push((device.clone(), conn, tx.clone()));
                self.joined.lock().unwrap().push((room.clone(), device.clone()));
            }
            full
        };
        if full {
            let _ = sink
                .send(Message::Close(Some(CloseFrame { code: CloseCode::from(4009), reason: "room full".into() })))
                .await;
            return;
        }
        self.broadcast_peers(&room);
        let writer = tokio::spawn(async move {
            while let Some(m) = rx.recv().await {
                let close = matches!(m, Message::Close(_));
                if sink.send(m).await.is_err() || close {
                    break;
                }
            }
        });
        while let Some(Ok(m)) = rx_ws.next().await {
            match m {
                Message::Text(t) if t.as_str() == "ping" => {
                    let _ = tx.send(Message::Text("pong".into()));
                }
                Message::Binary(b) => {
                    assert!(b.len() <= 1024 * 1024, "client sent > 1 MiB message");
                    let rooms = self.rooms.lock().unwrap();
                    if let Some(members) = rooms.get(&room) {
                        for m in members.iter().filter(|m| m.1 != conn) {
                            let _ = m.2.send(Message::Binary(b.clone()));
                            self.forwarded.fetch_add(1, Ordering::Relaxed);
                        }
                    }
                }
                Message::Close(_) => break,
                _ => {}
            }
            if writer.is_finished() {
                break;
            }
        }
        let still_member = {
            let mut rooms = self.rooms.lock().unwrap();
            let mut found = false;
            if let Some(members) = rooms.get_mut(&room) {
                let before = members.len();
                members.retain(|m| m.1 != conn);
                found = members.len() != before;
            }
            found
        };
        if still_member {
            self.broadcast_peers(&room);
        }
        writer.abort();
    }
}

fn start_relay(rt: &tokio::runtime::Runtime) -> (Arc<MockRelay>, String) {
    let relay = Arc::new(MockRelay::default());
    let listener = rt.block_on(tokio::net::TcpListener::bind("127.0.0.1:0")).unwrap();
    let url = format!("ws://{}", listener.local_addr().unwrap());
    let r = relay.clone();
    rt.spawn(async move {
        loop {
            let Ok((s, _)) = listener.accept().await else { return };
            tokio::spawn(r.clone().handle(s));
        }
    });
    (relay, url)
}

#[test]
fn relay_qr_pairing_packets_files_reconnect() {
    let rt = tokio::runtime::Runtime::new().unwrap();
    let (relay, url) = start_relay(&rt);
    let mac = TestNode::new("Mac", Some(url.clone()));
    // The phone has no relay configured: it learns it from the QR / device.info.
    let phone = TestNode::new("Phone", None);
    mac.node.set_auto_dial(false);
    phone.node.set_auto_dial(false);

    let uri = mac.node.pairing_qr_uri().unwrap();
    assert_eq!(mac.node.pairing_qr_uri().unwrap(), uri, "stable until rotated");
    // Strip LAN addresses so the only path is the relay pairing room.
    let mut payload = QrPayload::parse(&uri).unwrap();
    assert_eq!(payload.id, mac.id());
    assert_eq!(payload.r.as_deref(), Some(url.as_str()));
    let token = payload.t.clone();
    assert_eq!(base64::engine::general_purpose::URL_SAFE_NO_PAD.decode(&token).unwrap().len(), 16);
    payload.a.clear();
    assert_eq!(phone.node.pair_from_qr(payload.to_uri()).unwrap(), mac.id());

    for (n, other) in [(&mac, &phone), (&phone, &mac)] {
        n.rec.wait("paired via QR", T, |e| match e {
            Ev::PairRes(r) if r.device_id == other.id() && r.outcome == PairOutcome::Paired => Some(()),
            _ => None,
        });
    }
    // Token rotated after use.
    let rotated = mac.rec.wait("qr rotated", T, |e| match e {
        Ev::Qr(Some(u)) => Some(u.clone()),
        _ => None,
    });
    assert_ne!(QrPayload::parse(&rotated).unwrap().t, token);
    // Pairing room joined by both, then the paired room.
    let pair_room = orbit_core::crypto::pairing_room_id(&QrPayload::parse(&uri).unwrap().static_key().unwrap());
    {
        let joined = relay.joined.lock().unwrap();
        assert!(joined.contains(&(pair_room.clone(), mac.id())));
        assert!(joined.contains(&(pair_room.clone(), phone.id())));
    }

    let d = phone.wait_device("paired relay session", &mac.id(), T, |d| {
        d.paired && d.connected && d.transports == vec![Transport::Relay]
    });
    assert_eq!(d.active_transport, Some(Transport::Relay));
    mac.wait_device("paired relay session", &phone.id(), T, |d| d.paired && d.connected);
    // Wait until the session in the paired room (not the pairing room) is the live one.
    let paired_room_seen = || {
        relay
            .joined
            .lock()
            .unwrap()
            .iter()
            .filter(|(r, _)| *r != pair_room)
            .count()
            >= 2
    };
    for _ in 0..500 {
        if paired_room_seen() {
            break;
        }
        std::thread::sleep(Duration::from_millis(20));
    }
    assert!(paired_room_seen(), "both devices should join the paired room");

    // Mac leaves the pairing room when the QR is hidden.
    mac.node.stop_pairing_qr();
    mac.rec.wait("qr hidden", T, |e| matches!(e, Ev::Qr(None)).then_some(()));

    // Packets both ways over the relay (retry: the paired-room handshake may still be settling).
    let deliver = |from: &TestNode, to: &TestNode, msg: &str| {
        for _ in 0..50 {
            let _ = from.node.send_ping(to.id(), Some(msg.into()));
            let got = to.rec.snapshot().iter().any(|e| matches!(e, Ev::Packet(id, t, b) if *id == from.id() && t == "ping" && b.contains(msg)));
            if got {
                return;
            }
            std::thread::sleep(Duration::from_millis(200));
        }
        panic!("ping {msg} not delivered over relay");
    };
    deliver(&phone, &mac, "hello-mac");
    deliver(&mac, &phone, "hello-phone");

    // A file over the relay (frames stay under the 1 MiB relay limit).
    let data = test_bytes(1_500_000, 3);
    transfer_and_verify(&phone, &mac, "photo.jpg", &data, Duration::from_secs(60));

    // Relay drops every socket → clients reconnect with backoff and handshake afresh.
    relay.kick_all();
    phone.wait_device("relay dropped", &mac.id(), T, |d| !d.connected);
    phone.wait_device("relay back", &mac.id(), Duration::from_secs(30), |d| d.connected);
    deliver(&mac, &phone, "after-reconnect");

    // Ranking: add a LAN link → it becomes the active transport.
    phone.node.connect_address(mac.addr()).unwrap();
    let d = phone.wait_device("lan + relay", &mac.id(), T, |d| d.transports == vec![Transport::Lan, Transport::Relay]);
    assert_eq!(d.active_transport, Some(Transport::Lan));
    deliver(&phone, &mac, "over-lan");
}
