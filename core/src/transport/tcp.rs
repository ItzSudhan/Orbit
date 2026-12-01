//! LAN TCP transport (also used for Tailscale addresses): listener and dialer.

use std::net::SocketAddr;
use std::sync::Arc;
use std::time::Duration;

use socket2::{SockRef, TcpKeepalive};
use tokio::net::{TcpListener, TcpStream};
use tokio_util::sync::CancellationToken;

use super::stream::{run_stream_link, LinkParams};
use crate::node::Inner;
use crate::types::{LogLevel, Transport};

pub const DEFAULT_PORT: u16 = 47820;
const CONNECT_TIMEOUT: Duration = Duration::from_secs(4);

/// Bind the listener: preferred port, falling back to an OS-assigned port if busy.
pub fn bind(preferred: Option<u16>) -> std::io::Result<std::net::TcpListener> {
    let try_bind = |port: u16| -> std::io::Result<std::net::TcpListener> {
        let sock = socket2::Socket::new(socket2::Domain::IPV4, socket2::Type::STREAM, None)?;
        sock.set_reuse_address(true)?;
        sock.bind(&SocketAddr::from(([0, 0, 0, 0], port)).into())?;
        sock.listen(64)?;
        sock.set_nonblocking(true)?;
        Ok(sock.into())
    };
    match preferred {
        Some(0) => try_bind(0),
        Some(p) => try_bind(p).or_else(|_| try_bind(0)),
        None => try_bind(DEFAULT_PORT).or_else(|_| try_bind(0)),
    }
}

pub fn configure(stream: &TcpStream) {
    let _ = stream.set_nodelay(true);
    let ka = TcpKeepalive::new()
        .with_time(Duration::from_secs(45))
        .with_interval(Duration::from_secs(10));
    #[cfg(any(target_os = "linux", target_os = "android", target_vendor = "apple"))]
    let ka = ka.with_retries(3);
    let _ = SockRef::from(stream).set_tcp_keepalive(&ka);
}

pub async fn accept_loop(node: Arc<Inner>, listener: TcpListener, cancel: CancellationToken) {
    loop {
        let (stream, peer) = tokio::select! {
            _ = cancel.cancelled() => return,
            r = listener.accept() => match r {
                Ok(x) => x,
                Err(e) => {
                    node.log(LogLevel::Warn, format!("accept failed: {e}"));
                    tokio::time::sleep(Duration::from_millis(200)).await;
                    continue;
                }
            },
        };
        configure(&stream);
        let node2 = node.clone();
        let c = cancel.clone();
        tokio::spawn(async move {
            let params = LinkParams {
                transport: Transport::Lan,
                dialed_by_me: false,
                dial_addr: None,
                label: format!("tcp<-{peer}"),
            };
            run_stream_link(node2, stream, params, c).await;
        });
    }
}

/// Dial `addr` ("ip:port" or "host:port") and run the link. Returns once the connect attempt
/// finished (the link keeps running in its own task). `Ok` means TCP connected.
pub async fn dial(node: Arc<Inner>, addr: String, cancel: CancellationToken) -> std::io::Result<()> {
    let stream = tokio::time::timeout(CONNECT_TIMEOUT, TcpStream::connect(addr.as_str()))
        .await
        .map_err(|_| std::io::Error::new(std::io::ErrorKind::TimedOut, "connect timeout"))??;
    configure(&stream);
    let params = LinkParams {
        transport: Transport::Lan,
        dialed_by_me: true,
        dial_addr: Some(addr.clone()),
        label: format!("tcp->{addr}"),
    };
    tokio::spawn(run_stream_link(node, stream, params, cancel));
    Ok(())
}
