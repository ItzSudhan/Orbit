//! File transfer (PROTOCOL.md §6 "File transfer").
//!
//! Sender: `file.offer` → (peer `file.accept`) → 256 KiB `0x02` chunks on the best live session
//! → `file.complete {sha256}` on the same session (bulk queue keeps it ordered after the chunks)
//! → wait for `file.received`. If that session dies mid-transfer the sender fails over to the
//! next best live session and restarts from offset 0 (receivers write at the given offsets, so
//! a restart is idempotent).
//!
//! Receiver: writes into a hidden temp file in the download dir, hashes incrementally, verifies
//! on `file.complete`, then renames to a de-duplicated final name.

use std::path::{Path, PathBuf};
use std::sync::Arc;
use std::time::{Duration, Instant};

use serde_json::json;
use sha2::{Digest, Sha256};
use tokio::io::{AsyncReadExt, AsyncSeekExt, AsyncWriteExt};
use tokio::sync::mpsc;
use tokio_util::sync::CancellationToken;
use uuid::Uuid;

use crate::frame::{chunk_plaintext, packet_plaintext, parse_chunk, CHUNK_SIZE};
use crate::node::{Event, Inner};
use crate::packet::{types, Packet};
use crate::session::SessionHandle;
use crate::types::*;

const PROGRESS_INTERVAL: Duration = Duration::from_millis(250);
const IDLE_TIMEOUT: Duration = Duration::from_secs(120);
const CONFIRM_TIMEOUT: Duration = Duration::from_secs(120);
const FAILOVER_WAIT: Duration = Duration::from_secs(30);
const MAX_FAILOVERS: u32 = 5;
const KEEP_FINISHED: usize = 200;

pub struct IncomingFile {
    file: Option<tokio::fs::File>,
    temp: PathBuf,
    hasher: Sha256,
    next_offset: u64,
    /// Current write position of `file`.
    cursor: u64,
    received: u64,
    out_of_order: bool,
}

pub struct Transfer {
    pub info: TransferInfo,
    pub peer_id: String,
    pub cancel: CancellationToken,
    pub source: Option<PathBuf>,
    pub incoming: Option<Arc<tokio::sync::Mutex<IncomingFile>>>,
    pub received_tx: Option<mpsc::UnboundedSender<bool>>,
    pub last_emit: Instant,
    pub last_activity: Instant,
    pub finished_at: Option<Instant>,
}

/// Strip any path components and unsafe characters from a peer-supplied file name.
pub fn sanitize_name(name: &str) -> String {
    let base = name.rsplit(['/', '\\']).next().unwrap_or("");
    let cleaned: String = base
        .chars()
        .map(|c| if c.is_control() || c == ':' { '_' } else { c })
        .collect();
    let cleaned = cleaned.trim().trim_start_matches('.').to_string();
    if cleaned.is_empty() {
        "file".into()
    } else {
        cleaned.chars().take(200).collect()
    }
}

/// `name.ext`, `name (1).ext`, `name (2).ext`, … — first that does not exist.
pub fn dedupe_path(dir: &Path, name: &str) -> PathBuf {
    let candidate = dir.join(name);
    if !candidate.exists() {
        return candidate;
    }
    let (stem, ext) = match name.rfind('.') {
        Some(i) if i > 0 => (&name[..i], &name[i..]),
        _ => (name, ""),
    };
    for n in 1.. {
        let p = dir.join(format!("{stem} ({n}){ext}"));
        if !p.exists() {
            return p;
        }
    }
    unreachable!()
}

async fn hash_file(path: &Path) -> std::io::Result<String> {
    let mut f = tokio::fs::File::open(path).await?;
    let mut h = Sha256::new();
    let mut buf = vec![0u8; CHUNK_SIZE];
    loop {
        let n = f.read(&mut buf).await?;
        if n == 0 {
            break;
        }
        h.update(&buf[..n]);
    }
    Ok(hex::encode(h.finalize()))
}

async fn read_full(f: &mut tokio::fs::File, buf: &mut [u8]) -> std::io::Result<usize> {
    let mut n = 0;
    while n < buf.len() {
        let r = f.read(&mut buf[n..]).await?;
        if r == 0 {
            break;
        }
        n += r;
    }
    Ok(n)
}

fn tid_of(p: &Packet) -> Option<Uuid> {
    p.str_field("transferId").and_then(|s| Uuid::parse_str(s).ok())
}

impl Inner {
    pub fn transfers(&self) -> Vec<TransferInfo> {
        let st = self.state.lock().unwrap();
        let mut v: Vec<TransferInfo> = st.transfers.values().map(|t| t.info.clone()).collect();
        v.sort_by(|a, b| a.id.cmp(&b.id));
        v
    }

    /// Mutate a transfer and emit its info (throttled unless `force` or the state changed).
    fn update_transfer(&self, id: &Uuid, force: bool, f: impl FnOnce(&mut Transfer)) -> Option<TransferInfo> {
        let info = {
            let mut st = self.state.lock().unwrap();
            let t = st.transfers.get_mut(id)?;
            let before = t.info.state;
            f(t);
            let changed = t.info.state != before;
            if changed && t.info.state.is_final() {
                t.finished_at = Some(Instant::now());
                t.cancel.cancel();
                t.received_tx = None;
            }
            if !(force || changed || t.last_emit.elapsed() >= PROGRESS_INTERVAL) {
                return None;
            }
            t.last_emit = Instant::now();
            t.info.clone()
        };
        self.emit(Event::Transfer(info.clone()));
        Some(info)
    }

    fn finish(&self, id: &Uuid, state: TransferState, error: Option<String>) {
        let incoming = {
            let st = self.state.lock().unwrap();
            match st.transfers.get(id) {
                Some(t) if !t.info.state.is_final() => t.incoming.clone(),
                _ => return,
            }
        };
        self.update_transfer(id, true, |t| {
            t.info.state = state;
            t.info.error = error;
        });
        if state != TransferState::Completed {
            if let Some(inc) = incoming {
                self.rt.spawn(async move {
                    let mut f = inc.lock().await;
                    f.file.take();
                    let _ = tokio::fs::remove_file(&f.temp).await;
                });
            }
        }
    }

    fn send_on_best(&self, peer: &str, p: Packet) -> bool {
        self.best_session(peer).is_some_and(|s| s.send_packet(&p))
    }

    // ------------------------------------------------------------ outgoing

    pub fn send_file(self: &Arc<Self>, peer: &str, path: &str) -> Result<String, OrbitError> {
        self.send_file_with_options(peer, path, None, None)
    }

    pub fn send_file_with_options(
        self: &Arc<Self>,
        peer: &str,
        path: &str,
        purpose: Option<String>,
        target_dir: Option<String>,
    ) -> Result<String, OrbitError> {
        let purpose = purpose.filter(|p| !p.is_empty());
        let target_dir = target_dir.filter(|p| !p.is_empty());
        if self.running_cancel().is_none() {
            return Err(OrbitError::NotStarted);
        }
        if !self.is_paired(peer) {
            return Err(OrbitError::NotPaired(peer.to_string()));
        }
        let path = PathBuf::from(path);
        let meta = std::fs::metadata(&path)?;
        if !meta.is_file() {
            return Err(OrbitError::InvalidArgument(format!("{} is not a file", path.display())));
        }
        let session = self
            .best_session(peer)
            .ok_or_else(|| OrbitError::NotConnected(peer.to_string()))?;
        let name = path
            .file_name()
            .map(|n| n.to_string_lossy().to_string())
            .unwrap_or_else(|| "file".into());
        let mime = mime_guess::from_path(&path).first_or_octet_stream().to_string();
        let id = Uuid::new_v4();
        let info = TransferInfo {
            id: id.to_string(),
            device_id: peer.to_string(),
            direction: TransferDirection::Outgoing,
            name: name.clone(),
            size: meta.len(),
            mime: mime.clone(),
            bytes_transferred: 0,
            state: TransferState::Pending,
            path: Some(path.to_string_lossy().to_string()),
            error: None,
            purpose: purpose.clone(),
            target_dir: target_dir.clone(),
        };
        let cancel = self.running_cancel().unwrap().child_token();
        self.state.lock().unwrap().transfers.insert(
            id,
            Transfer {
                info: info.clone(),
                peer_id: peer.to_string(),
                cancel,
                source: Some(path),
                incoming: None,
                received_tx: None,
                last_emit: Instant::now(),
                last_activity: Instant::now(),
                finished_at: None,
            },
        );
        self.prune_transfers();
        self.emit(Event::Transfer(info));
        let mut offer = json!({ "transferId": id.to_string(), "name": name, "size": meta.len(), "mime": mime });
        if let Some(p) = &purpose {
            offer["purpose"] = json!(p);
        }
        if let Some(t) = &target_dir {
            offer["targetDir"] = json!(t);
        }
        session.send_packet(&Packet::new(types::FILE_OFFER, offer));
        Ok(id.to_string())
    }

    fn start_sender(self: &Arc<Self>, id: Uuid) {
        let (rx, cancel, path, size, peer) = {
            let mut st = self.state.lock().unwrap();
            let Some(t) = st.transfers.get_mut(&id) else { return };
            if t.info.state != TransferState::Pending {
                return;
            }
            let (tx, rx) = mpsc::unbounded_channel();
            t.received_tx = Some(tx);
            t.info.state = TransferState::InProgress;
            (rx, t.cancel.clone(), t.source.clone().unwrap(), t.info.size, t.peer_id.clone())
        };
        self.update_transfer(&id, true, |_| {});
        let node = self.clone();
        self.rt.spawn(async move {
            let r = node.run_sender(id, &peer, &path, size, &cancel, rx).await;
            match r {
                Ok(true) => node.finish(&id, TransferState::Completed, None),
                Ok(false) => node.finish(&id, TransferState::Failed, Some("receiver reported a checksum mismatch".into())),
                Err(Some(e)) => {
                    node.send_on_best(&peer, Packet::new(types::FILE_CANCEL, json!({ "transferId": id.to_string() })));
                    node.finish(&id, TransferState::Failed, Some(e));
                }
                Err(None) => {} // cancelled; state already set
            }
        });
    }

    /// Ok(ok flag from file.received) | Err(Some(error)) | Err(None) if cancelled.
    async fn run_sender(
        &self,
        id: Uuid,
        peer: &str,
        path: &Path,
        size: u64,
        cancel: &CancellationToken,
        mut received: mpsc::UnboundedReceiver<bool>,
    ) -> Result<bool, Option<String>> {
        let mut failovers = 0;
        let mut buf = vec![0u8; CHUNK_SIZE];
        'attempt: loop {
            let Some(session) = self.wait_best_session(peer, FAILOVER_WAIT, cancel).await else {
                return Err(if cancel.is_cancelled() { None } else { Some("device disconnected".into()) });
            };
            let mut f = tokio::fs::File::open(path).await.map_err(|e| Some(e.to_string()))?;
            let mut hasher = Sha256::new();
            let mut offset: u64 = 0;
            loop {
                let n = read_full(&mut f, &mut buf).await.map_err(|e| Some(e.to_string()))?;
                if n == 0 {
                    break;
                }
                hasher.update(&buf[..n]);
                let pt = chunk_plaintext(&id, offset, &buf[..n]);
                let sent = tokio::select! {
                    _ = cancel.cancelled() => return Err(None),
                    r = session.send_bulk(pt) => r,
                };
                if sent.is_err() {
                    failovers += 1;
                    if failovers > MAX_FAILOVERS {
                        return Err(Some("link lost too many times".into()));
                    }
                    self.log(LogLevel::Info, format!("transfer {id}: link lost, restarting on next best link"));
                    continue 'attempt;
                }
                offset += n as u64;
                self.update_transfer(&id, false, |t| {
                    t.info.bytes_transferred = offset;
                    t.last_activity = Instant::now();
                });
            }
            if offset != size {
                return Err(Some("file changed while sending".into()));
            }
            let sha = hex::encode(hasher.finalize());
            let complete = Packet::new(types::FILE_COMPLETE, json!({ "transferId": id.to_string(), "sha256": sha }));
            if session.send_bulk(packet_plaintext(&complete.to_json())).await.is_err() {
                failovers += 1;
                continue 'attempt;
            }
            self.update_transfer(&id, true, |t| t.info.bytes_transferred = offset);
            tokio::select! {
                _ = cancel.cancelled() => return Err(None),
                ok = received.recv() => return ok.ok_or(None),
                _ = session.closed.cancelled() => {
                    failovers += 1;
                    if failovers > MAX_FAILOVERS {
                        return Err(Some("link lost too many times".into()));
                    }
                    continue 'attempt;
                }
                _ = tokio::time::sleep(CONFIRM_TIMEOUT) => return Err(Some("timed out waiting for confirmation".into())),
            }
        }
    }

    // ------------------------------------------------------------ incoming

    pub async fn on_file_packet(self: &Arc<Self>, s: &SessionHandle, p: &Packet) {
        let Some(id) = tid_of(p) else { return };
        let owned_by_peer = |st: &crate::node::State| {
            st.transfers.get(&id).map(|t| t.peer_id == s.peer_id)
        };
        let known = owned_by_peer(&self.state.lock().unwrap());
        match p.ty.as_str() {
            types::FILE_OFFER => {
                if known.is_some() {
                    return;
                }
                self.on_offer(s, id, p);
            }
            _ if known != Some(true) => {}
            types::FILE_ACCEPT => self.start_sender(id),
            types::FILE_REJECT => {
                let reason = p.str_field("reason").map(str::to_string);
                self.finish(&id, TransferState::Rejected, reason);
            }
            types::FILE_RECEIVED => {
                let ok = p.body.get("ok").and_then(|v| v.as_bool()).unwrap_or(false);
                let tx = self.state.lock().unwrap().transfers.get(&id).and_then(|t| t.received_tx.clone());
                if let Some(tx) = tx {
                    let _ = tx.send(ok);
                }
            }
            types::FILE_CANCEL => self.finish(&id, TransferState::Cancelled, Some("cancelled by the other device".into())),
            types::FILE_COMPLETE => {
                let sha = p.str_field("sha256").unwrap_or("").to_lowercase();
                self.on_complete(s, id, sha).await;
            }
            _ => {}
        }
    }

    fn on_offer(self: &Arc<Self>, s: &SessionHandle, id: Uuid, p: &Packet) {
        let name = sanitize_name(p.str_field("name").unwrap_or("file"));
        let size = p.body.get("size").and_then(|v| v.as_u64()).unwrap_or(0);
        let mime = p.str_field("mime").unwrap_or("application/octet-stream").to_string();
        // Advisory, peer-supplied strings: exposed to the app, never used as a path by the core.
        let bounded = |k: &str, max: usize| {
            p.str_field(k).filter(|v| !v.is_empty() && v.len() <= max).map(str::to_string)
        };
        let purpose = bounded("purpose", 64);
        let target_dir = bounded("targetDir", 4096);
        let (dir, auto) = {
            let st = self.settings.read().unwrap();
            (st.download_dir.clone(), st.auto_accept_files)
        };
        let Some(cancel) = self.running_cancel() else { return };
        let info = TransferInfo {
            id: id.to_string(),
            device_id: s.peer_id.clone(),
            direction: TransferDirection::Incoming,
            name: name.clone(),
            size,
            mime,
            bytes_transferred: 0,
            state: TransferState::Pending,
            path: None,
            error: None,
            purpose,
            target_dir,
        };
        let temp = dir.join(format!(".orbit-{id}.part"));
        self.state.lock().unwrap().transfers.insert(
            id,
            Transfer {
                info: info.clone(),
                peer_id: s.peer_id.clone(),
                cancel: cancel.child_token(),
                source: None,
                incoming: Some(Arc::new(tokio::sync::Mutex::new(IncomingFile {
                    file: None,
                    temp,
                    hasher: Sha256::new(),
                    next_offset: 0,
                    cursor: 0,
                    received: 0,
                    out_of_order: false,
                }))),
                received_tx: None,
                last_emit: Instant::now(),
                last_activity: Instant::now(),
                finished_at: None,
            },
        );
        self.prune_transfers();
        self.emit(Event::Transfer(info));
        if auto {
            if let Err(e) = self.accept_transfer(&id.to_string()) {
                self.log(LogLevel::Warn, format!("auto-accept failed: {e}"));
            }
        }
    }

    pub fn accept_transfer(self: &Arc<Self>, id: &str) -> Result<(), OrbitError> {
        let uid = Uuid::parse_str(id).map_err(|_| OrbitError::InvalidArgument("bad transfer id".into()))?;
        let (peer, inc) = {
            let st = self.state.lock().unwrap();
            let t = st.transfers.get(&uid).ok_or_else(|| OrbitError::NotFound(id.to_string()))?;
            if t.info.direction != TransferDirection::Incoming || t.info.state != TransferState::Pending {
                return Err(OrbitError::InvalidArgument("transfer is not awaiting acceptance".into()));
            }
            (t.peer_id.clone(), t.incoming.clone().unwrap())
        };
        let dir = self.settings.read().unwrap().download_dir.clone();
        std::fs::create_dir_all(&dir)?;
        let temp = inc.try_lock().map(|f| f.temp.clone()).map_err(|_| OrbitError::Internal("busy".into()))?;
        let file = std::fs::OpenOptions::new()
            .create(true)
            .write(true)
            .read(true)
            .truncate(true)
            .open(&temp)?;
        inc.try_lock().unwrap().file = Some(tokio::fs::File::from_std(file));
        self.update_transfer(&uid, true, |t| {
            t.info.state = TransferState::InProgress;
            t.last_activity = Instant::now();
        });
        if !self.send_on_best(&peer, Packet::new(types::FILE_ACCEPT, json!({ "transferId": id }))) {
            self.finish(&uid, TransferState::Failed, Some("device disconnected".into()));
            return Err(OrbitError::NotConnected(peer));
        }
        Ok(())
    }

    pub fn reject_transfer(self: &Arc<Self>, id: &str) -> Result<(), OrbitError> {
        let uid = Uuid::parse_str(id).map_err(|_| OrbitError::InvalidArgument("bad transfer id".into()))?;
        let peer = {
            let st = self.state.lock().unwrap();
            let t = st.transfers.get(&uid).ok_or_else(|| OrbitError::NotFound(id.to_string()))?;
            if t.info.direction != TransferDirection::Incoming || t.info.state != TransferState::Pending {
                return Err(OrbitError::InvalidArgument("transfer is not awaiting acceptance".into()));
            }
            t.peer_id.clone()
        };
        self.send_on_best(&peer, Packet::new(types::FILE_REJECT, json!({ "transferId": id, "reason": "declined" })));
        self.finish(&uid, TransferState::Rejected, Some("declined".into()));
        Ok(())
    }

    pub fn cancel_transfer(self: &Arc<Self>, id: &str) -> Result<(), OrbitError> {
        let uid = Uuid::parse_str(id).map_err(|_| OrbitError::InvalidArgument("bad transfer id".into()))?;
        let peer = {
            let st = self.state.lock().unwrap();
            let t = st.transfers.get(&uid).ok_or_else(|| OrbitError::NotFound(id.to_string()))?;
            if t.info.state.is_final() {
                return Ok(());
            }
            t.peer_id.clone()
        };
        self.send_on_best(&peer, Packet::new(types::FILE_CANCEL, json!({ "transferId": id })));
        self.finish(&uid, TransferState::Cancelled, None);
        Ok(())
    }

    pub async fn on_chunk(self: &Arc<Self>, s: &SessionHandle, body: &[u8]) {
        let Some((id, offset, data)) = parse_chunk(body) else { return };
        let (inc, size) = {
            let st = self.state.lock().unwrap();
            match st.transfers.get(&id) {
                Some(t) if t.peer_id == s.peer_id && t.info.state == TransferState::InProgress => {
                    (t.incoming.clone(), t.info.size)
                }
                _ => return,
            }
        };
        let Some(inc) = inc else { return };
        if offset.saturating_add(data.len() as u64) > size {
            self.fail_incoming(&id, "chunk beyond declared size");
            return;
        }
        let res: std::io::Result<u64> = async {
            let mut g = inc.lock().await;
            let f = &mut *g;
            if offset == 0 && f.next_offset != 0 {
                // Sender restarted (link failover).
                f.hasher = Sha256::new();
                f.next_offset = 0;
                f.received = 0;
                f.out_of_order = false;
            }
            let Some(file) = f.file.as_mut() else { return Ok(f.received) };
            if offset != f.next_offset {
                f.out_of_order = true;
            }
            if offset != f.cursor {
                file.seek(std::io::SeekFrom::Start(offset)).await?;
            }
            file.write_all(data).await?;
            f.cursor = offset + data.len() as u64;
            if !f.out_of_order {
                f.hasher.update(data);
            }
            f.next_offset = offset + data.len() as u64;
            f.received = f.received.max(f.next_offset);
            Ok(f.received)
        }
        .await;
        match res {
            Ok(received) => {
                self.update_transfer(&id, false, |t| {
                    t.info.bytes_transferred = received;
                    t.last_activity = Instant::now();
                });
            }
            Err(e) => self.fail_incoming(&id, &format!("write failed: {e}")),
        }
    }

    fn fail_incoming(self: &Arc<Self>, id: &Uuid, why: &str) {
        let peer = self.state.lock().unwrap().transfers.get(id).map(|t| t.peer_id.clone());
        if let Some(peer) = peer {
            self.send_on_best(&peer, Packet::new(types::FILE_CANCEL, json!({ "transferId": id.to_string() })));
        }
        self.finish(id, TransferState::Failed, Some(why.to_string()));
    }

    async fn on_complete(self: &Arc<Self>, s: &SessionHandle, id: Uuid, sha: String) {
        let (inc, size, state, name) = {
            let st = self.state.lock().unwrap();
            let Some(t) = st.transfers.get(&id) else { return };
            (t.incoming.clone(), t.info.size, t.info.state, t.info.name.clone())
        };
        let reply = |ok: bool| {
            s.send_packet(&Packet::new(types::FILE_RECEIVED, json!({ "transferId": id.to_string(), "ok": ok })));
        };
        if state == TransferState::Completed {
            reply(true); // duplicate complete after a failover: confirm again
            return;
        }
        if state != TransferState::InProgress {
            return;
        }
        let Some(inc) = inc else { return };
        let dir = self.settings.read().unwrap().download_dir.clone();
        let result: Result<PathBuf, String> = async {
            let mut g = inc.lock().await;
            let mut file = g.file.take().ok_or("file not open")?;
            file.flush().await.map_err(|e| e.to_string())?;
            file.sync_all().await.map_err(|e| e.to_string())?;
            drop(file);
            if g.received != size {
                return Err(format!("incomplete: {} of {size} bytes", g.received));
            }
            let actual = if g.out_of_order {
                hash_file(&g.temp).await.map_err(|e| e.to_string())?
            } else {
                hex::encode(std::mem::take(&mut g.hasher).finalize())
            };
            if actual != sha {
                return Err("checksum mismatch".into());
            }
            let dest = dedupe_path(&dir, &name);
            tokio::fs::rename(&g.temp, &dest).await.map_err(|e| e.to_string())?;
            Ok(dest)
        }
        .await;
        match result {
            Ok(dest) => {
                reply(true);
                self.update_transfer(&id, true, |t| {
                    t.info.bytes_transferred = size;
                    t.info.path = Some(dest.to_string_lossy().to_string());
                });
                self.finish(&id, TransferState::Completed, None);
            }
            Err(e) => {
                reply(false);
                self.finish(&id, TransferState::Failed, Some(e));
            }
        }
    }

    // ------------------------------------------------------------ housekeeping

    pub fn cancel_transfers_for(self: &Arc<Self>, peer: &str, why: &str) {
        let ids: Vec<Uuid> = self
            .state
            .lock()
            .unwrap()
            .transfers
            .iter()
            .filter(|(_, t)| t.peer_id == peer && !t.info.state.is_final())
            .map(|(k, _)| *k)
            .collect();
        for id in ids {
            self.finish(&id, TransferState::Cancelled, Some(why.to_string()));
        }
    }

    pub fn fail_active_transfers(self: &Arc<Self>, why: &str) {
        let ids: Vec<Uuid> = self
            .state
            .lock()
            .unwrap()
            .transfers
            .iter()
            .filter(|(_, t)| !t.info.state.is_final())
            .map(|(k, _)| *k)
            .collect();
        for id in ids {
            self.finish(&id, TransferState::Failed, Some(why.to_string()));
        }
    }

    pub fn sweep_transfers(self: &Arc<Self>) {
        let stale: Vec<(Uuid, &'static str)> = {
            let st = self.state.lock().unwrap();
            st.transfers
                .iter()
                .filter_map(|(id, t)| {
                    if t.info.state.is_final() {
                        return None;
                    }
                    let connected = st.peers.get(&t.peer_id).is_some_and(|p| p.sessions.iter().any(|s| s.is_open()));
                    let idle = t.last_activity.elapsed() > IDLE_TIMEOUT;
                    let incoming_stalled = t.info.direction == TransferDirection::Incoming
                        && t.info.state == TransferState::InProgress
                        && idle;
                    if !connected && t.last_activity.elapsed() > FAILOVER_WAIT * 2 {
                        Some((*id, "device disconnected"))
                    } else if incoming_stalled {
                        Some((*id, "timed out"))
                    } else {
                        None
                    }
                })
                .collect()
        };
        for (id, why) in stale {
            self.fail_incoming(&id, why);
        }
    }

    fn prune_transfers(&self) {
        let mut st = self.state.lock().unwrap();
        let mut finished: Vec<(Instant, Uuid)> = st
            .transfers
            .iter()
            .filter_map(|(id, t)| t.finished_at.map(|f| (f, *id)))
            .collect();
        if finished.len() <= KEEP_FINISHED {
            return;
        }
        finished.sort();
        let excess = finished.len() - KEEP_FINISHED;
        for (_, id) in finished.into_iter().take(excess) {
            st.transfers.remove(&id);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn names() {
        assert_eq!(sanitize_name("../../etc/passwd"), "passwd");
        assert_eq!(sanitize_name("C:\\x\\a.txt"), "a.txt");
        assert_eq!(sanitize_name(".."), "file");
        assert_eq!(sanitize_name(".hidden"), "hidden");
        assert_eq!(sanitize_name("a\nb"), "a_b");
    }

    #[test]
    fn dedupe() {
        let d = tempfile::tempdir().unwrap();
        assert_eq!(dedupe_path(d.path(), "a.txt"), d.path().join("a.txt"));
        std::fs::write(d.path().join("a.txt"), b"").unwrap();
        assert_eq!(dedupe_path(d.path(), "a.txt"), d.path().join("a (1).txt"));
        std::fs::write(d.path().join("a (1).txt"), b"").unwrap();
        assert_eq!(dedupe_path(d.path(), "a.txt"), d.path().join("a (2).txt"));
        std::fs::write(d.path().join("noext"), b"").unwrap();
        assert_eq!(dedupe_path(d.path(), "noext"), d.path().join("noext (1)"));
    }
}
