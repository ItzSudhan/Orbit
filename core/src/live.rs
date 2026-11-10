//! Inbound live-frame delivery (PROTOCOL.md §6b).
//!
//! Frames are handed to the app's [`FrameListener`] on a dedicated thread (`orbit-frames`),
//! separate from `orbit-events`, through a latest-wins mailbox keyed by (device, channel): if
//! the app is slower than the stream, older undelivered frames are dropped, so a slow UI never
//! backs up packet events or the network reader.

use std::collections::HashMap;
use std::sync::{Arc, Condvar, Mutex};

use crate::types::FrameListener;

#[derive(Default)]
struct Inbox {
    pending: HashMap<(String, u8), Vec<u8>>,
    closed: bool,
}

#[derive(Default)]
pub struct FrameMailbox {
    inbox: Mutex<Inbox>,
    cv: Condvar,
    listener: Mutex<Option<Arc<dyn FrameListener>>>,
}

impl FrameMailbox {
    pub fn set_listener(&self, l: Option<Arc<dyn FrameListener>>) {
        *self.listener.lock().unwrap() = l;
    }

    pub fn has_listener(&self) -> bool {
        self.listener.lock().unwrap().is_some()
    }

    /// Store a frame (replacing an undelivered older one on the same device+channel).
    pub fn post(&self, device_id: &str, channel: u8, data: Vec<u8>) {
        if !self.has_listener() {
            return;
        }
        let mut inbox = self.inbox.lock().unwrap();
        if inbox.closed {
            return;
        }
        inbox.pending.insert((device_id.to_string(), channel), data);
        self.cv.notify_one();
    }

    pub fn close(&self) {
        self.inbox.lock().unwrap().closed = true;
        self.cv.notify_all();
    }

    /// Start the `orbit-frames` delivery thread.
    pub fn spawn(self: &Arc<Self>) {
        let mb = self.clone();
        std::thread::Builder::new()
            .name("orbit-frames".into())
            .spawn(move || loop {
                let batch = {
                    let mut inbox = mb.inbox.lock().unwrap();
                    while inbox.pending.is_empty() && !inbox.closed {
                        inbox = mb.cv.wait(inbox).unwrap();
                    }
                    if inbox.closed {
                        return;
                    }
                    std::mem::take(&mut inbox.pending)
                };
                let listener = mb.listener.lock().unwrap().clone();
                if let Some(l) = listener {
                    for ((device, channel), data) in batch {
                        l.on_frame(device, channel, data);
                    }
                }
            })
            .expect("spawn frame thread");
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::time::Duration;

    struct Slow(Mutex<Vec<(String, u8, Vec<u8>)>>);
    impl FrameListener for Slow {
        fn on_frame(&self, device_id: String, channel: u8, data: Vec<u8>) {
            std::thread::sleep(Duration::from_millis(50));
            self.0.lock().unwrap().push((device_id, channel, data));
        }
    }

    #[test]
    fn slow_listener_gets_latest_frames() {
        let mb = Arc::new(FrameMailbox::default());
        let l = Arc::new(Slow(Mutex::new(vec![])));
        mb.set_listener(Some(l.clone()));
        mb.spawn();
        for i in 0..20u8 {
            mb.post("dev", 1, vec![i]);
        }
        std::thread::sleep(Duration::from_millis(300));
        mb.close();
        let got = l.0.lock().unwrap().clone();
        assert!(!got.is_empty() && got.len() < 20, "frames should be coalesced: {}", got.len());
        assert_eq!(got.last().unwrap().2, vec![19], "latest frame delivered last");
    }
}
