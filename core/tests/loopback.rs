//! Two in-process nodes over loopback TCP: handshake, pairing, packets, file transfer,
//! unpair/re-pair and reconnect after restart. Plus a raw-protocol client checking §5 gating.

mod common;

use std::time::Duration;

use common::*;
use orbit_core::*;

#[test]
fn loopback_pair_packets_files_reconnect() {
    let a = TestNode::new("Alpha", None);
    let mut b = TestNode::new("Bravo", None);

    a.node.connect_address(b.addr()).unwrap();
    let db = a.wait_device("connected", &b.id(), T, |d| d.connected);
    assert_eq!(db.name, "Bravo");
    assert_eq!(db.active_transport, Some(Transport::Lan));
    assert!(!db.paired);
    b.wait_device("connected", &a.id(), T, |d| d.connected && d.app_version.as_deref() == Some("test"));

    // §5: unpaired → app packets refused.
    assert!(matches!(a.node.send_ping(b.id(), None), Err(OrbitError::NotPaired(_))));

    pair(&a, &b);

    // ping + clipboard both ways
    a.node.send_ping(b.id(), Some("hi".into())).unwrap();
    assert_eq!(wait_packet(&b, &a.id(), "ping")["message"], "hi");
    b.node.send_clipboard(a.id(), "copied text ✓".into()).unwrap();
    assert_eq!(wait_packet(&a, &b.id(), "clipboard")["text"], "copied text ✓");
    a.node.send_packet(b.id(), "share.url".into(), r#"{"url":"https://example.com"}"#.into()).unwrap();
    assert_eq!(wait_packet(&b, &a.id(), "share.url")["url"], "https://example.com");
    // battery updates DeviceInfo
    assert_eq!(b.node.send_battery(77, true).unwrap(), 1);
    a.wait_device("battery", &b.id(), T, |d| d.battery == Some(BatteryState { level: 77, charging: true }));
    // oversized packets are refused up front (and never kill the link)
    let huge = "x".repeat(2 * 1024 * 1024);
    assert!(matches!(a.node.send_clipboard(b.id(), huge), Err(OrbitError::InvalidArgument(_))));
    // core-managed types rejected
    assert!(matches!(
        a.node.send_packet(b.id(), "pair.accept".into(), "{}".into()),
        Err(OrbitError::InvalidArgument(_))
    ));

    // multi-MB file with hash verification, then name de-duplication
    let data = test_bytes(5 * 1024 * 1024 + 12345, 7);
    let p1 = transfer_and_verify(&a, &b, "big.bin", &data, Duration::from_secs(60));
    assert!(p1.ends_with("big.bin"));
    let small = test_bytes(1000, 9);
    let p2 = transfer_and_verify(&a, &b, "big.bin", &small, Duration::from_secs(30));
    assert!(p2.ends_with("big (1).bin"), "{p2}");
    // empty file
    let p3 = transfer_and_verify(&b, &a, "empty.txt", &[], Duration::from_secs(30));
    assert!(p3.ends_with("empty.txt"));
    // Progress events were emitted and no temp files remain.
    assert!(b.rec.snapshot().iter().any(|e| matches!(e, Ev::Transfer(t) if t.state == TransferState::InProgress)));
    let leftovers: Vec<_> = std::fs::read_dir(&b.downloads)
        .unwrap()
        .filter_map(|e| e.ok())
        .filter(|e| e.file_name().to_string_lossy().starts_with(".orbit-"))
        .collect();
    assert!(leftovers.is_empty());

    // Unpair from A → both sides forget, link stays up but gated.
    a.rec.clear();
    b.rec.clear();
    a.node.unpair(b.id()).unwrap();
    b.rec.wait("unpaired", T, |e| match e {
        Ev::PairRes(r) if r.outcome == PairOutcome::Unpaired => Some(()),
        _ => None,
    });
    b.wait_device("unpaired", &a.id(), T, |d| !d.paired);
    a.wait_device("unpaired", &b.id(), T, |d| !d.paired && d.connected);
    assert!(matches!(a.node.send_ping(b.id(), None), Err(OrbitError::NotPaired(_))));

    // Re-pair (B initiates this time).
    pair(&b, &a);
    b.node.send_ping(a.id(), Some("again".into())).unwrap();
    assert_eq!(wait_packet(&a, &b.id(), "ping")["message"], "again");

    // Restart B on the same port: A's dialer reconnects to the remembered address.
    let b_port = b.node.listen_port().unwrap();
    let b_id = b.id();
    let (b_data, b_dl) = (b.data.clone(), b.downloads.clone());
    b.node.stop();
    a.wait_device("disconnected", &b_id, T, |d| !d.connected && d.paired);
    let _keep_dir = b.dir.take();
    drop(b);
    let b2 = TestNode::with_dirs("Bravo", &b_data, &b_dl, Some(b_port), None);
    assert_eq!(b2.id(), b_id, "identity persisted");
    a.wait_device("reconnected", &b_id, Duration::from_secs(30), |d| d.connected && d.paired);
    b2.wait_device("reconnected", &a.id(), T, |d| d.connected && d.paired);
    a.node.send_ping(b_id.clone(), Some("back".into())).unwrap();
    assert_eq!(wait_packet(&b2, &a.id(), "ping")["message"], "back");
}

#[test]
fn reject_and_cancel_flows() {
    let a = TestNode::new("A", None);
    let b = TestNode::new("B", None);
    a.node.connect_address(b.addr()).unwrap();
    b.wait_device("connected", &a.id(), T, |d| d.connected);

    // Reject pairing.
    a.node.request_pairing(b.id()).unwrap();
    b.rec.wait("incoming", T, |e| matches!(e, Ev::PairReq(r) if r.incoming).then_some(()));
    b.node.reject_pairing(a.id()).unwrap();
    a.rec.wait("rejected", T, |e| match e {
        Ev::PairRes(r) if r.outcome == PairOutcome::Rejected => Some(()),
        _ => None,
    });
    assert!(!a.node.device(b.id()).unwrap().paired);

    pair(&a, &b);

    // v1.1 live frames: paired only, delivered on the frame listener.
    struct Frames(std::sync::Mutex<Vec<(String, u8, Vec<u8>)>>);
    impl FrameListener for Frames {
        fn on_frame(&self, d: String, c: u8, data: Vec<u8>) {
            self.0.lock().unwrap().push((d, c, data));
        }
    }
    let frames = std::sync::Arc::new(Frames(Default::default()));
    b.node.set_frame_listener(Some(frames.clone()));
    a.node.send_frame(b.id(), 1, vec![0, 2, 0, 1, 0xff, 0xd8]).unwrap();
    for _ in 0..250 {
        if !frames.0.lock().unwrap().is_empty() {
            break;
        }
        std::thread::sleep(Duration::from_millis(20));
    }
    assert_eq!(frames.0.lock().unwrap()[0], (a.id(), 1, vec![0, 2, 0, 1, 0xff, 0xd8]));

    // v1.1 offer options are carried to the receiver; the file still lands in downloads.
    let shot = a.data.parent().unwrap().join("shot.png");
    std::fs::write(&shot, b"png").unwrap();
    let tid = a.node
        .send_file_with_options(b.id(), shot.to_string_lossy().into(), Some("screenshot".into()), Some("/Users/x/Desktop".into()))
        .unwrap();
    let got = wait_transfer_final(&b, &tid, T);
    assert_eq!(got.state, TransferState::Completed);
    assert_eq!(got.purpose.as_deref(), Some("screenshot"));
    assert_eq!(got.target_dir.as_deref(), Some("/Users/x/Desktop"));
    assert!(got.path.unwrap().starts_with(&*b.downloads.to_string_lossy()));

    // Manual accept mode: offer stays pending, then reject.
    b.node.set_auto_accept_files(false);
    let src = a.data.parent().unwrap().join("x.txt");
    std::fs::write(&src, b"hello").unwrap();
    let tid = a.node.send_file(b.id(), src.to_string_lossy().into()).unwrap();
    b.rec.wait("offer", T, |e| matches!(e, Ev::Transfer(t) if t.id == tid && t.state == TransferState::Pending).then_some(()));
    b.node.reject_transfer(tid.clone()).unwrap();
    assert_eq!(wait_transfer_final(&a, &tid, T).state, TransferState::Rejected);

    // Accept manually.
    let tid = a.node.send_file(b.id(), src.to_string_lossy().into()).unwrap();
    b.rec.wait("offer", T, |e| matches!(e, Ev::Transfer(t) if t.id == tid && t.state == TransferState::Pending).then_some(()));
    b.node.accept_transfer(tid.clone()).unwrap();
    assert_eq!(wait_transfer_final(&a, &tid, T).state, TransferState::Completed);
    assert_eq!(std::fs::read(wait_transfer_final(&b, &tid, T).path.unwrap()).unwrap(), b"hello");

    // Cancel by receiver while pending.
    let tid = a.node.send_file(b.id(), src.to_string_lossy().into()).unwrap();
    b.rec.wait("offer", T, |e| matches!(e, Ev::Transfer(t) if t.id == tid && t.state == TransferState::Pending).then_some(()));
    b.node.cancel_transfer(tid.clone()).unwrap();
    assert_eq!(wait_transfer_final(&a, &tid, T).state, TransferState::Cancelled);
    assert_eq!(b.node.transfers().iter().find(|t| t.id == tid).unwrap().state, TransferState::Cancelled);
}

/// A hand-rolled peer speaking the raw protocol: unpaired sessions may only carry pair.* and
/// device.info (§5); everything else must be dropped.
#[test]
fn unpaired_session_is_gated() {
    use orbit_core::crypto::{Cipher, KeyPair};
    use orbit_core::frame::{packet_plaintext, read_frame, write_frame};
    use orbit_core::handshake::{derive, hello_frame, parse_hello, LocalHelloInfo};
    use orbit_core::packet::Packet;

    let b = TestNode::new("Gatekeeper", None);
    let rt = tokio::runtime::Runtime::new().unwrap();
    let addr = b.addr();
    let me = KeyPair::generate();
    let my_id = orbit_core::crypto::device_id(&me.public_bytes());
    rt.block_on(async {
        let mut s = tokio::net::TcpStream::connect(addr).await.unwrap();
        let eph = KeyPair::generate();
        let info = LocalHelloInfo { name: "Raw".into(), device_type: "phone".into(), platform: "android".into() };
        write_frame(&mut s, &hello_frame(&me, &eph, &info)).await.unwrap();
        let peer = parse_hello(&read_frame(&mut s).await.unwrap().unwrap()).unwrap();
        assert_eq!(peer.id, b.id());
        let keys = derive(&me, &eph, &peer).unwrap();
        let c = Cipher::new(&keys);
        // The node sends device.info first.
        let f = read_frame(&mut s).await.unwrap().unwrap();
        let pt = c.open(&f).unwrap();
        let p = Packet::parse(&pt[1..]).unwrap();
        assert_eq!(p.ty, "device.info");
        assert_eq!(p.body["name"], "Gatekeeper");
        // Unpaired: these must be dropped.
        for (ty, body) in [("ping", serde_json::json!({"message":"x"})), ("clipboard", serde_json::json!({"text":"y"}))] {
            let p = Packet::new(ty, body);
            write_frame(&mut s, &c.seal(&packet_plaintext(&p.to_json()))).await.unwrap();
        }
        // pair.request is allowed.
        let p = Packet::empty("pair.request");
        write_frame(&mut s, &c.seal(&packet_plaintext(&p.to_json()))).await.unwrap();
        let sas = b.rec.wait("pair request", T, |e| match e {
            Ev::PairReq(r) if r.incoming && r.device.id == my_id => Some(r.sas.clone()),
            _ => None,
        });
        assert_eq!(sas, keys.sas);
        // A tampered frame closes the link.
        let mut bad = c.seal(&packet_plaintext(&Packet::empty("ping").to_json()));
        bad[20] ^= 0xff;
        write_frame(&mut s, &bad).await.unwrap();
        let r = tokio::time::timeout(Duration::from_secs(5), read_frame(&mut s)).await.unwrap();
        assert!(matches!(r, Ok(None) | Err(_)), "link should be closed after a bad frame");
    });
    assert!(
        !b.rec.snapshot().iter().any(|e| matches!(e, Ev::Packet(..))),
        "unpaired packets must not reach the app"
    );
}
