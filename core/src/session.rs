//! An established, encrypted session with a peer over one link.
//!
//! Each session has two outbound queues of *plaintext* (type byte + payload): a control queue
//! for packets (unbounded, always drained first) and a bounded bulk queue for file chunks and
//! anything that must stay ordered with them (e.g. `file.complete`). The transport writer
//! encrypts and writes.

use std::collections::BTreeMap;
use std::sync::{Arc, Mutex};
use std::time::Instant;

use tokio::sync::{mpsc, Notify};
use tokio_util::sync::CancellationToken;

use crate::frame::packet_plaintext;
use crate::packet::Packet;
use crate::types::Transport;

const BULK_QUEUE: usize = 8;

/// The session ended before the data could be queued.
#[derive(Debug, Clone, Copy, PartialEq, Eq, thiserror::Error)]
#[error("session closed")]
pub struct SessionClosed;

/// Latest-wins slots for live frames (§6b): at most one unsent frame per channel.
#[derive(Default)]
pub struct FrameSlots {
    slots: Mutex<BTreeMap<u8, Vec<u8>>>,
    notify: Notify,
}

impl FrameSlots {
    /// Store `plaintext` for `channel`, replacing (dropping) any unsent older frame.
    /// Returns true if an older frame was dropped.
    pub fn put(&self, channel: u8, plaintext: Vec<u8>) -> bool {
        let replaced = self.slots.lock().unwrap().insert(channel, plaintext).is_some();
        self.notify.notify_one();
        replaced
    }

    fn take(&self) -> Option<Vec<u8>> {
        self.slots.lock().unwrap().pop_first().map(|(_, v)| v)
    }
}

pub struct SessionInner {
    pub id: u64,
    pub peer_id: String,
    pub peer_static: [u8; 32],
    pub transport: Transport,
    pub dialed_by_me: bool,
    pub sas: String,
    /// Relay room id for relay sessions.
    pub room: Option<String>,
    /// Address we dialed, for LAN sessions we initiated.
    pub dial_addr: Option<String>,
    pub established: Instant,
    ctrl: mpsc::UnboundedSender<Vec<u8>>,
    bulk: mpsc::Sender<Vec<u8>>,
    frames: Arc<FrameSlots>,
    pub closed: CancellationToken,
}

#[derive(Clone)]
pub struct SessionHandle(pub Arc<SessionInner>);

impl std::ops::Deref for SessionHandle {
    type Target = SessionInner;
    fn deref(&self) -> &SessionInner {
        &self.0
    }
}

pub struct SessionQueues {
    ctrl: mpsc::UnboundedReceiver<Vec<u8>>,
    bulk: mpsc::Receiver<Vec<u8>>,
    frames: Arc<FrameSlots>,
    bulk_closed: bool,
    /// Alternates live frames and bulk data when both are ready, so neither starves.
    frame_turn: bool,
}

impl SessionQueues {
    /// Next plaintext to send. Packets (control) always first; then live frames and bulk
    /// (file chunks) alternate. `None` once the session's senders are gone.
    pub async fn next(&mut self) -> Option<Vec<u8>> {
        loop {
            match self.ctrl.try_recv() {
                Ok(m) => return Some(m),
                Err(mpsc::error::TryRecvError::Disconnected) => return None,
                Err(mpsc::error::TryRecvError::Empty) => {}
            }
            if self.frame_turn {
                if let Some(f) = self.frames.take() {
                    self.frame_turn = false;
                    return Some(f);
                }
            }
            if !self.bulk_closed {
                match self.bulk.try_recv() {
                    Ok(m) => {
                        self.frame_turn = true;
                        return Some(m);
                    }
                    Err(mpsc::error::TryRecvError::Disconnected) => self.bulk_closed = true,
                    Err(mpsc::error::TryRecvError::Empty) => {}
                }
            }
            if let Some(f) = self.frames.take() {
                self.frame_turn = false;
                return Some(f);
            }
            tokio::select! {
                biased;
                m = self.ctrl.recv() => return m,
                _ = self.frames.notify.notified() => continue,
                m = self.bulk.recv(), if !self.bulk_closed => match m {
                    Some(m) => { self.frame_turn = true; return Some(m) }
                    None => { self.bulk_closed = true; continue }
                },
            }
        }
    }
}

pub struct NewSession {
    pub id: u64,
    pub peer_id: String,
    pub peer_static: [u8; 32],
    pub transport: Transport,
    pub dialed_by_me: bool,
    pub sas: String,
    pub room: Option<String>,
    pub dial_addr: Option<String>,
}

pub fn new_session(n: NewSession, parent: &CancellationToken) -> (SessionHandle, SessionQueues) {
    let (ctrl_tx, ctrl_rx) = mpsc::unbounded_channel();
    let (bulk_tx, bulk_rx) = mpsc::channel(BULK_QUEUE);
    let frames = Arc::new(FrameSlots::default());
    let inner = SessionInner {
        id: n.id,
        peer_id: n.peer_id,
        peer_static: n.peer_static,
        transport: n.transport,
        dialed_by_me: n.dialed_by_me,
        sas: n.sas,
        room: n.room,
        dial_addr: n.dial_addr,
        established: Instant::now(),
        ctrl: ctrl_tx,
        bulk: bulk_tx,
        frames: frames.clone(),
        closed: parent.child_token(),
    };
    (
        SessionHandle(Arc::new(inner)),
        SessionQueues {
            ctrl: ctrl_rx,
            bulk: bulk_rx,
            frames,
            bulk_closed: false,
            frame_turn: false,
        },
    )
}

impl SessionInner {
    pub fn is_open(&self) -> bool {
        !self.closed.is_cancelled()
    }

    /// Queue a packet on the control queue. Returns false if the session is gone.
    pub fn send_packet(&self, p: &Packet) -> bool {
        self.is_open() && self.ctrl.send(packet_plaintext(&p.to_json())).is_ok()
    }

    /// Queue bulk plaintext (waits for room in the queue). Err if the session is gone.
    pub async fn send_bulk(&self, plaintext: Vec<u8>) -> Result<(), SessionClosed> {
        if !self.is_open() {
            return Err(SessionClosed);
        }
        tokio::select! {
            r = self.bulk.send(plaintext) => r.map_err(|_| SessionClosed),
            _ = self.closed.cancelled() => Err(SessionClosed),
        }
    }

    /// Queue a live frame plaintext (latest-wins per channel). Returns false if the session is
    /// gone.
    pub fn send_live_frame(&self, channel: u8, plaintext: Vec<u8>) -> bool {
        if !self.is_open() {
            return false;
        }
        self.frames.put(channel, plaintext);
        true
    }

    pub fn close(&self) {
        self.closed.cancel();
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn session() -> (SessionHandle, SessionQueues) {
        new_session(
            NewSession {
                id: 1,
                peer_id: "p".into(),
                peer_static: [0; 32],
                transport: Transport::Lan,
                dialed_by_me: true,
                sas: "000000".into(),
                room: None,
                dial_addr: None,
            },
            &CancellationToken::new(),
        )
    }

    #[tokio::test]
    async fn live_frames_latest_wins_and_never_starve_packets() {
        let (s, mut q) = session();
        // Three frames on channel 1 before the writer runs: only the last survives.
        for i in 0..3u8 {
            assert!(s.send_live_frame(1, vec![0x03, 1, i]));
        }
        s.send_live_frame(2, vec![0x03, 2, 9]);
        s.send_packet(&Packet::empty("ping"));
        // Packet first, then one frame per channel (latest on channel 1).
        assert_eq!(q.next().await.unwrap()[0], crate::frame::PLAIN_PACKET);
        assert_eq!(q.next().await.unwrap(), vec![0x03, 1, 2]);
        assert_eq!(q.next().await.unwrap(), vec![0x03, 2, 9]);
    }

    #[tokio::test]
    async fn frames_and_bulk_alternate() {
        let (s, mut q) = session();
        for i in 0..3u8 {
            s.send_bulk(vec![0x02, i]).await.unwrap();
        }
        s.send_live_frame(1, vec![0x03, 1, 0]);
        let a = q.next().await.unwrap();
        let b = q.next().await.unwrap();
        // One bulk item and the frame within the first two sends (frame not stuck behind bulk).
        assert!([a[0], b[0]].contains(&0x03) && [a[0], b[0]].contains(&0x02));
        // A frame queued later still wakes a waiting writer.
        let (s2, mut q2) = session();
        let w = tokio::spawn(async move { q2.next().await });
        tokio::task::yield_now().await;
        s2.send_live_frame(1, vec![0x03, 1, 7]);
        assert_eq!(w.await.unwrap().unwrap(), vec![0x03, 1, 7]);
    }
}
