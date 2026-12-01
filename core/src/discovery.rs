//! LAN discovery (PROTOCOL.md §2): mDNS `_orbit._tcp.local.` and UDP broadcast announces.

use std::net::{IpAddr, Ipv4Addr, SocketAddr};
use std::sync::Arc;
use std::time::Duration;

use serde::{Deserialize, Serialize};
use tokio::net::UdpSocket;
use tokio::sync::Notify;
use tokio_util::sync::CancellationToken;

use crate::node::Inner;
use crate::types::LogLevel;

pub const UDP_PORT: u16 = 47821;
pub const MDNS_SERVICE: &str = "_orbit._tcp.local.";
/// Announce quickly for a short burst after start / network change, then back off so an idle
/// device doesn't keep waking the Wi-Fi radio.
const ANNOUNCE_FAST: Duration = Duration::from_secs(10);
const ANNOUNCE_SLOW: Duration = Duration::from_secs(60);
const ANNOUNCE_FAST_COUNT: u32 = 6;

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Announce {
    #[serde(rename = "type")]
    pub ty: String,
    pub v: u32,
    pub id: String,
    pub name: String,
    pub device_type: String,
    pub port: u16,
}

/// A device seen via discovery.
#[derive(Debug, Clone)]
pub struct Discovered {
    pub id: String,
    pub name: String,
    pub device_type: String,
    pub addresses: Vec<SocketAddr>,
}

/// IPv4 interface addresses usable by peers (non-loopback, non-link-local).
pub fn local_ipv4s() -> Vec<Ipv4Addr> {
    let mut out = Vec::new();
    if let Ok(ifs) = if_addrs::get_if_addrs() {
        for i in ifs {
            if let IpAddr::V4(v4) = i.ip() {
                if !v4.is_loopback() && !v4.is_link_local() && !v4.is_unspecified() && !out.contains(&v4) {
                    out.push(v4);
                }
            }
        }
    }
    out
}

fn broadcast_targets() -> Vec<SocketAddr> {
    let mut out = vec![SocketAddr::from((Ipv4Addr::BROADCAST, UDP_PORT))];
    if let Ok(ifs) = if_addrs::get_if_addrs() {
        for i in ifs {
            if let if_addrs::IfAddr::V4(v4) = &i.addr {
                if v4.ip.is_loopback() {
                    continue;
                }
                if let Some(b) = v4.broadcast {
                    let t = SocketAddr::from((b, UDP_PORT));
                    if !out.contains(&t) {
                        out.push(t);
                    }
                }
            }
        }
    }
    out
}

fn bind_udp() -> std::io::Result<UdpSocket> {
    let sock = socket2::Socket::new(socket2::Domain::IPV4, socket2::Type::DGRAM, Some(socket2::Protocol::UDP))?;
    sock.set_reuse_address(true)?;
    #[cfg(all(unix, not(target_os = "solaris"), not(target_os = "illumos")))]
    sock.set_reuse_port(true)?;
    sock.set_broadcast(true)?;
    sock.set_nonblocking(true)?;
    sock.bind(&SocketAddr::from((Ipv4Addr::UNSPECIFIED, UDP_PORT)).into())?;
    UdpSocket::from_std(sock.into())
}

/// UDP announce loop: broadcast on start, every 10 s, and whenever `kick` is notified;
/// unicast-reply to devices we have not seen before.
pub async fn run_udp(node: Arc<Inner>, port: u16, kick: Arc<Notify>, cancel: CancellationToken) {
    let sock = match bind_udp() {
        Ok(s) => Arc::new(s),
        Err(e) => {
            node.log(LogLevel::Warn, format!("UDP discovery disabled: {e}"));
            return;
        }
    };
    let make_announce = move |node: &Inner| {
        let (name, ty) = node.name_and_type();
        serde_json::to_vec(&Announce {
            ty: "announce".into(),
            v: 1,
            id: node.device_id().to_string(),
            name,
            device_type: ty,
            port,
        })
        .expect("serializes")
    };

    let sender = {
        let (node, sock, cancel, kick) = (node.clone(), sock.clone(), cancel.clone(), kick.clone());
        tokio::spawn(async move {
            let mut fast_left = ANNOUNCE_FAST_COUNT;
            loop {
                let msg = make_announce(&node);
                for t in broadcast_targets() {
                    let _ = sock.send_to(&msg, t).await;
                }
                tokio::select! {
                    _ = cancel.cancelled() => return,
                    _ = tokio::time::sleep(if fast_left > 0 { ANNOUNCE_FAST } else { ANNOUNCE_SLOW }) => {
                        fast_left = fast_left.saturating_sub(1);
                    }
                    _ = kick.notified() => fast_left = ANNOUNCE_FAST_COUNT,
                }
            }
        })
    };

    let mut buf = vec![0u8; 2048];
    loop {
        let (n, from) = tokio::select! {
            _ = cancel.cancelled() => break,
            r = sock.recv_from(&mut buf) => match r { Ok(x) => x, Err(_) => continue },
        };
        let Ok(a) = serde_json::from_slice::<Announce>(&buf[..n]) else { continue };
        if a.ty != "announce" || a.v != 1 || a.id == node.device_id() || a.id.len() != 32 {
            continue;
        }
        let addr = SocketAddr::new(from.ip(), a.port);
        let was_unknown = node.on_discovered(Discovered {
            id: a.id,
            name: a.name,
            device_type: a.device_type,
            addresses: vec![addr],
        });
        if was_unknown {
            let _ = sock.send_to(&make_announce(&node), SocketAddr::new(from.ip(), UDP_PORT)).await;
        }
    }
    sender.abort();
}

/// mDNS registration + browsing. Runs the blocking browse loop on its own thread.
pub struct Mdns {
    daemon: mdns_sd::ServiceDaemon,
    fullname: std::sync::Mutex<String>,
    port: u16,
}

impl Mdns {
    pub fn start(node: Arc<Inner>, port: u16, cancel: CancellationToken) -> Result<Arc<Self>, String> {
        let daemon = mdns_sd::ServiceDaemon::new().map_err(|e| e.to_string())?;
        let m = Arc::new(Self {
            daemon,
            fullname: std::sync::Mutex::new(String::new()),
            port,
        });
        m.register(&node)?;
        let rx = m.daemon.browse(MDNS_SERVICE).map_err(|e| e.to_string())?;
        let me = node.device_id().to_string();
        std::thread::Builder::new()
            .name("orbit-mdns".into())
            .spawn(move || {
                // Blocks without waking; the channel closes when the daemon shuts down.
                while let Ok(ev) = rx.recv() {
                    if cancel.is_cancelled() {
                        break;
                    }
                    if let mdns_sd::ServiceEvent::ServiceResolved(info) = ev {
                        let Some(id) = info.get_property_val_str("id").map(str::to_string) else { continue };
                        if id == me || id.len() != 32 {
                            continue;
                        }
                        let addresses: Vec<SocketAddr> = info
                            .get_addresses_v4()
                            .into_iter()
                            .filter(|ip| !ip.is_link_local())
                            .map(|ip| SocketAddr::from((ip, info.port)))
                            .collect();
                        if addresses.is_empty() {
                            continue;
                        }
                        node.on_discovered(Discovered {
                            id,
                            name: info.get_property_val_str("name").unwrap_or("").to_string(),
                            device_type: info.get_property_val_str("type").unwrap_or("").to_string(),
                            addresses,
                        });
                    }
                }
            })
            .map_err(|e| e.to_string())?;
        Ok(m)
    }

    /// (Re-)register our service; called on start and rename.
    pub fn register(&self, node: &Inner) -> Result<(), String> {
        let (name, ty) = node.name_and_type();
        let id = node.device_id();
        let props = [("id", id), ("name", name.as_str()), ("type", ty.as_str()), ("v", "1")];
        let host = format!("orbit-{}.local.", &id[..12]);
        let info = mdns_sd::ServiceInfo::new(MDNS_SERVICE, id, &host, "", self.port, &props[..])
            .map_err(|e| e.to_string())?
            .enable_addr_auto();
        let mut fullname = self.fullname.lock().unwrap();
        if !fullname.is_empty() {
            let _ = self.daemon.unregister(&fullname);
        }
        *fullname = info.get_fullname().to_string();
        self.daemon.register(info).map_err(|e| e.to_string())
    }

    pub fn shutdown(&self) {
        let fullname = self.fullname.lock().unwrap().clone();
        if !fullname.is_empty() {
            let _ = self.daemon.unregister(&fullname);
        }
        let _ = self.daemon.shutdown();
    }
}
