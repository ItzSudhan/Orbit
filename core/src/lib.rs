//! Orbit core: the single implementation of the Orbit protocol (see `protocol/PROTOCOL.md`),
//! exposed to the macOS and Android apps through UniFFI. See `core/API.md`.

uniffi::setup_scaffolding!("orbit_core");

pub mod crypto;
pub mod discovery;
pub mod ffi;
pub mod frame;
pub mod handshake;
pub mod live;
pub mod node;
pub mod packet;
pub mod pairing;
pub mod session;
pub mod store;
pub mod transfer;
pub mod transport;
pub mod types;

pub use ffi::OrbitNode;
pub use transport::stream::AttachedStream;
pub use types::*;

/// Version of this core library.
#[uniffi::export]
pub fn orbit_core_version() -> String {
    env!("CARGO_PKG_VERSION").to_string()
}

/// Protocol version spoken by this core.
#[uniffi::export]
pub fn orbit_protocol_version() -> u32 {
    1
}
