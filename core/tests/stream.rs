//! `attach_stream` (BLE L2CAP stand-in): two nodes joined by an in-memory byte pipe through the
//! push-style API, pairing over it, then LAN (through a killable TCP proxy) taking priority and
//! failing back over to the attached stream.

mod common;

use std::sync::{Arc, Mutex};
use std::time::Duration;

use common::*;
use orbit_core::*;

/// The "platform" side: whatever the core writes is pushed into the other node's stream.
#[derive(Default)]
struct Pipe {
    target: Mutex<Option<Arc<AttachedStream>>>,
    buffered: Mutex<Vec<Vec<u8>>>,
}

impl Pipe {
    fn connect(&self, t: Arc<AttachedStream>) {
        for chunk in self.buffered.lock().unwrap().drain(..) {
            t.push(chunk);
        }
        *self.target.lock().unwrap() = Some(t);
    }
}

impl StreamSink for Pipe {
    fn write(&self, data: Vec<u8>) -> bool {
        match self.target.lock().unwrap().as_ref() {
            Some(t) => {
                // Deliver in odd-sized pieces to exercise reassembly.
                for piece in data.chunks(1000) {
                    t.push(piece.to_vec());
                }
                t.is_open()
            }
            None => {
                self.buffered.lock().unwrap().push(data);
                true
            }
        }
    }
    fn close_stream(&self) {
        if let Some(t) = self.target.lock().unwrap().take() {
            t.close_stream();
        }
    }
}

fn start_proxy(rt: &tokio::runtime::Runtime, to: String) -> (String, tokio::task::JoinHandle<()>) {
    let listener = rt.block_on(tokio::net::TcpListener::bind("127.0.0.1:0")).unwrap();
    let addr = listener.local_addr().unwrap().to_string();
    let h = rt.spawn(async move {
        let mut conns = tokio::task::JoinSet::new();
        loop {
            let Ok((mut inbound, _)) = listener.accept().await else { return };
            let to = to.clone();
            conns.spawn(async move {
                if let Ok(mut out) = tokio::net::TcpStream::connect(to).await {
                    let _ = tokio::io::copy_bidirectional(&mut inbound, &mut out).await;
                }
            });
        }
    });
    (addr, h)
}

#[test]
fn attached_stream_pairing_ranking_failover() {
    let a = TestNode::new("Mac", None);
    let b = TestNode::new("Phone", None);
    a.node.set_auto_dial(false);
    b.node.set_auto_dial(false);
    let pa = Arc::new(Pipe::default());
    let pb = Arc::new(Pipe::default());
    let ha = a.node.attach_stream(pa.clone(), Transport::Bluetooth).unwrap();
    let hb = b.node.attach_stream(pb.clone(), Transport::Bluetooth).unwrap();
    pa.connect(hb.clone());
    pb.connect(ha.clone());

    let d = a.wait_device("bluetooth session", &b.id(), T, |d| d.connected);
    assert_eq!(d.transports, vec![Transport::Bluetooth]);
    pair(&a, &b);
    b.node.send_clipboard(a.id(), "via ble".into()).unwrap();
    assert_eq!(wait_packet(&a, &b.id(), "clipboard")["text"], "via ble");
    transfer_and_verify(&a, &b, "ble.bin", &test_bytes(700_000, 5), Duration::from_secs(60));

    // LAN via a proxy outranks Bluetooth.
    let rt = tokio::runtime::Runtime::new().unwrap();
    let (proxy, proxy_task) = start_proxy(&rt, b.addr());
    a.node.connect_address(proxy).unwrap();
    let d = a.wait_device("lan + bt", &b.id(), T, |d| d.transports == vec![Transport::Lan, Transport::Bluetooth]);
    assert_eq!(d.active_transport, Some(Transport::Lan));

    // Kill the LAN link: traffic fails over to Bluetooth.
    proxy_task.abort();
    drop(rt); // drops the proxied sockets
    a.wait_device("lan gone", &b.id(), T, |d| d.transports.first() == Some(&Transport::Bluetooth) || d.transports.is_empty());
    a.rec.clear();
    b.node.send_ping(a.id(), Some("failover".into())).unwrap();
    assert_eq!(wait_packet(&a, &b.id(), "ping")["message"], "failover");

    // Platform reports the BLE stream closed → that link goes away on both sides.
    ha.close_stream();
    a.wait_device("bt gone", &b.id(), T, |d| !d.transports.contains(&Transport::Bluetooth));
    b.wait_device("bt gone", &a.id(), T, |d| !d.transports.contains(&Transport::Bluetooth));
    assert!(!ha.is_open());
}
