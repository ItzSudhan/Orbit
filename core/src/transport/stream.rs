//! Protocol over any reliable byte stream (TCP, BLE L2CAP): length-prefixed frames,
//! hello exchange, then encrypted session traffic.

use std::sync::{Arc, Mutex};
use std::time::Duration;

use tokio::io::{AsyncRead, AsyncReadExt, AsyncWrite, AsyncWriteExt};
use tokio::sync::mpsc;
use tokio_util::sync::CancellationToken;

use crate::crypto::{Cipher, KeyPair};
use crate::frame::{read_frame, write_frame, FRAME_ENCRYPTED, FRAME_HELLO, MAX_STREAM_FRAME};
use crate::handshake::{derive, hello_frame, parse_hello};
use crate::node::Inner;
use crate::types::{LogLevel, StreamSink, Transport};

const HELLO_TIMEOUT: Duration = Duration::from_secs(10);

pub struct LinkParams {
    pub transport: Transport,
    pub dialed_by_me: bool,
    pub dial_addr: Option<String>,
    /// Human-readable description for logs.
    pub label: String,
}

/// Run the full protocol over a stream until it closes or the node stops.
pub async fn run_stream_link<S>(node: Arc<Inner>, stream: S, params: LinkParams, cancel: CancellationToken)
where
    S: AsyncRead + AsyncWrite + Send + 'static,
{
    let label = params.label.clone();
    match run_inner(node.clone(), stream, params, cancel).await {
        Ok(()) => node.log(LogLevel::Debug, format!("link {label} closed")),
        Err(e) => node.log(LogLevel::Debug, format!("link {label} ended: {e}")),
    }
}

async fn run_inner<S>(
    node: Arc<Inner>,
    stream: S,
    params: LinkParams,
    cancel: CancellationToken,
) -> Result<(), String>
where
    S: AsyncRead + AsyncWrite + Send + 'static,
{
    let (mut rd, mut wr) = tokio::io::split(stream);
    let ephemeral = KeyPair::generate();
    let hello = hello_frame(node.identity(), &ephemeral, &node.hello_info());
    write_frame(&mut wr, &hello).await.map_err(|e| e.to_string())?;

    let first = tokio::select! {
        r = tokio::time::timeout(HELLO_TIMEOUT, read_frame(&mut rd)) => r
            .map_err(|_| "hello timeout".to_string())?
            .map_err(|e| e.to_string())?
            .ok_or("closed before hello")?,
        _ = cancel.cancelled() => return Ok(()),
    };
    let peer = parse_hello(&first).map_err(|e| e.to_string())?;
    let keys = derive(node.identity(), &ephemeral, &peer).map_err(|e| e.to_string())?;
    let (session, mut queues) = node.register_session(
        &peer,
        &keys.sas,
        params.transport,
        params.dialed_by_me,
        params.dial_addr.clone(),
        None,
    )?;
    let cipher = Arc::new(Cipher::new(&keys));

    let writer = {
        let cipher = cipher.clone();
        let closed = session.closed.clone();
        tokio::spawn(async move {
            loop {
                let pt = tokio::select! {
                    _ = closed.cancelled() => break,
                    m = queues.next() => match m { Some(m) => m, None => break },
                };
                let frame = cipher.seal(&pt);
                if frame.len() > MAX_STREAM_FRAME {
                    continue; // never kill the link over one oversized message
                }
                if write_frame(&mut wr, &frame).await.is_err() {
                    closed.cancel();
                    break;
                }
            }
            let _ = wr.shutdown().await;
        })
    };

    let result: Result<(), String> = loop {
        let frame = tokio::select! {
            _ = session.closed.cancelled() => break Ok(()),
            _ = cancel.cancelled() => break Ok(()),
            r = read_frame(&mut rd) => r,
        };
        match frame {
            Ok(Some(f)) => match f[0] {
                FRAME_ENCRYPTED => match cipher.open(&f) {
                    Ok(pt) => node.handle_plaintext(&session, pt).await,
                    Err(e) => break Err(format!("decrypt: {e}")),
                },
                FRAME_HELLO => break Err("unexpected hello on established link".into()),
                b => node.log(LogLevel::Debug, format!("ignoring frame type {b:#x}")),
            },
            Ok(None) => break Ok(()),
            Err(e) => break Err(e.to_string()),
        }
    };
    session.close();
    node.unregister_session(&session);
    let _ = writer.await;
    result
}

/// Push-style bridge for a platform-owned byte stream (BLE L2CAP).
///
/// Returned to the app by `OrbitNode::attach_stream`. The app pushes inbound bytes with
/// [`AttachedStream::push`] and reports end-of-stream with [`AttachedStream::close_stream`].
/// The core writes outbound bytes through the app's [`StreamSink`].
#[derive(uniffi::Object)]
pub struct AttachedStream {
    inbound: Mutex<Option<mpsc::UnboundedSender<Vec<u8>>>>,
    cancel: CancellationToken,
}

#[uniffi::export]
impl AttachedStream {
    /// Feed bytes read from the platform stream (any chunking). Non-blocking.
    pub fn push(&self, data: Vec<u8>) {
        if let Some(tx) = self.inbound.lock().unwrap().as_ref() {
            let _ = tx.send(data);
        }
    }

    /// The platform stream ended or failed. The core closes the link (and calls
    /// `sink.close_stream()`). Named `close_stream` to avoid clashing with the generated
    /// Kotlin `AutoCloseable.close()` (which frees the handle).
    pub fn close_stream(&self) {
        self.inbound.lock().unwrap().take();
        self.cancel.cancel();
    }

    pub fn is_open(&self) -> bool {
        !self.cancel.is_cancelled()
    }
}

/// Start the protocol over a platform stream. Returns the push handle.
pub fn attach(
    node: Arc<Inner>,
    sink: Arc<dyn StreamSink>,
    transport: Transport,
    parent: &CancellationToken,
) -> Arc<AttachedStream> {
    let cancel = parent.child_token();
    let (in_tx, mut in_rx) = mpsc::unbounded_channel::<Vec<u8>>();
    let handle = Arc::new(AttachedStream {
        inbound: Mutex::new(Some(in_tx)),
        cancel: cancel.clone(),
    });
    let (core_side, bridge_side) = tokio::io::duplex(1 << 20);
    let (mut bridge_rd, mut bridge_wr) = tokio::io::split(bridge_side);

    // Inbound: app → duplex.
    let c = cancel.clone();
    tokio::spawn(async move {
        loop {
            tokio::select! {
                _ = c.cancelled() => break,
                m = in_rx.recv() => match m {
                    Some(d) => if bridge_wr.write_all(&d).await.is_err() { break },
                    None => break,
                },
            }
        }
        let _ = bridge_wr.shutdown().await;
    });

    // Outbound: duplex → app sink (blocking calls on a worker thread, sequential).
    let c = cancel.clone();
    let sink2 = sink.clone();
    tokio::spawn(async move {
        let mut buf = vec![0u8; 64 * 1024];
        loop {
            let n = tokio::select! {
                _ = c.cancelled() => break,
                r = bridge_rd.read(&mut buf) => match r { Ok(0) | Err(_) => break, Ok(n) => n },
            };
            let data = buf[..n].to_vec();
            let s = sink2.clone();
            let ok = tokio::task::spawn_blocking(move || s.write(data)).await.unwrap_or(false);
            if !ok {
                break;
            }
        }
        c.cancel();
    });

    let label = format!("{transport:?} stream");
    let c = cancel.clone();
    tokio::spawn(async move {
        let params = LinkParams {
            transport,
            dialed_by_me: false,
            dial_addr: None,
            label,
        };
        run_stream_link(node, core_side, params, c.clone()).await;
        c.cancel();
        let _ = tokio::task::spawn_blocking(move || sink.close_stream()).await;
    });
    handle
}
