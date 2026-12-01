//! orbit-cli: a headless Orbit peer built on orbit-core, for testing the apps without the
//! other device.
//!
//! `orbit-cli run` starts an interactive node (events printed, commands read from stdin).
//! The other subcommands are one-shot: start a node with the same data dir, wait for the
//! target device to connect, do the thing, wait for the outcome, exit.
//! Do not run two instances on the same `--data-dir` at once (they would share an identity).

use std::io::{BufRead, Write};
use std::path::PathBuf;
use std::sync::mpsc;
use std::sync::{Arc, Mutex, OnceLock, Weak};
use std::time::{Duration, Instant};

use clap::{Args, Parser, Subcommand};
use orbit_core::*;

#[derive(Parser)]
#[command(name = "orbit-cli", version, about = "Headless Orbit peer for testing")]
struct Cli {
    #[command(flatten)]
    opts: Opts,
    #[command(subcommand)]
    cmd: Cmd,
}

#[derive(Args, Clone)]
struct Opts {
    /// Device name shown to peers.
    #[arg(long, global = true, default_value = "Orbit CLI")]
    name: String,
    /// State directory (identity + paired devices). Default: ~/.orbit-cli/<name>.
    #[arg(long, global = true)]
    data_dir: Option<PathBuf>,
    /// Where received files go. Default: <data-dir>/downloads.
    #[arg(long, global = true)]
    download_dir: Option<PathBuf>,
    /// Relay base URL (wss://… or ws://…).
    #[arg(long, global = true)]
    relay: Option<String>,
    /// TCP port (default 47820 with fallback; 0 = any).
    #[arg(long, global = true)]
    port: Option<u16>,
    /// desktop | laptop | phone | tablet
    #[arg(long = "type", global = true, default_value = "laptop")]
    device_type: String,
    /// Report this platform (macos | android | other). Default: macos on macOS, else other.
    #[arg(long, global = true)]
    platform: Option<String>,
    /// Disable mDNS/UDP discovery.
    #[arg(long, global = true)]
    no_discovery: bool,
    /// Automatically accept incoming pair requests.
    #[arg(long, global = true)]
    auto_accept: bool,
    /// Ask before accepting files (default: auto-accept from paired devices).
    #[arg(long, global = true)]
    manual_files: bool,
    /// Don't dial known addresses in the background (testing aid: e.g. force the relay path).
    #[arg(long, global = true)]
    no_autodial: bool,
    /// Show debug logs.
    #[arg(long, short, global = true)]
    verbose: bool,
    /// One-shot commands: seconds to wait for the device to connect / the outcome.
    #[arg(long, global = true, default_value_t = 15)]
    wait: u64,
}

#[derive(Subcommand)]
enum Cmd {
    /// Run a node: listen, print events, read commands from stdin (type `help`).
    Run,
    /// Print this node's device id.
    Id,
    /// List known devices (waits a few seconds for discovery).
    Devices,
    /// Pair with a device (id, id prefix, name, or ip:port).
    Pair { target: String },
    /// Unpair a device.
    Unpair { device: String },
    /// Send a ping.
    Ping { device: String, message: Option<String> },
    /// Send clipboard text.
    Clip { device: String, text: String },
    /// Send one or more files.
    Send { device: String, files: Vec<PathBuf> },
    /// Send a raw packet: `packet <device> <type> '<json body>'`.
    Packet { device: String, packet_type: String, body: String },
    /// Print the pairing URI and wait for a device to pair (Ctrl-C to stop).
    Qr,
    /// Pair using an `orbit://pair?d=…` URI.
    PairQr { uri: String },
    /// Connect to ip:port and show the device.
    Connect { address: String },
}

// ------------------------------------------------------------------ listener

struct Printer {
    node: OnceLock<Weak<OrbitNode>>,
    auto_accept: bool,
    manual_files: bool,
    verbose: bool,
    tx: Mutex<mpsc::Sender<Note>>,
}

/// Notable events forwarded to one-shot commands.
#[allow(dead_code)]
enum Note {
    Pair(PairResult),
    Transfer(TransferInfo),
    Device(DeviceInfo),
}

fn short(id: &str) -> &str {
    &id[..id.len().min(8)]
}

fn fmt_device(d: &DeviceInfo) -> String {
    let via = d
        .transports
        .iter()
        .map(|t| format!("{t:?}").to_lowercase())
        .collect::<Vec<_>>()
        .join("+");
    let mut s = format!(
        "{} [{}] {:?}/{:?} {}{}",
        d.name,
        d.id,
        d.device_type,
        d.platform,
        if d.paired { "paired" } else { "unpaired" },
        if d.connected { format!(", connected via {via}") } else { ", offline".into() },
    );
    if let Some(b) = &d.battery {
        s += &format!(", battery {}%{}", b.level, if b.charging { "+" } else { "" });
    }
    if d.identity_mismatch {
        s += ", IDENTITY MISMATCH";
    }
    s
}

impl Printer {
    fn node(&self) -> Option<Arc<OrbitNode>> {
        self.node.get().and_then(Weak::upgrade)
    }
    fn note(&self, n: Note) {
        let _ = self.tx.lock().unwrap().send(n);
    }
}

impl NodeListener for Printer {
    fn on_device_added(&self, d: DeviceInfo) {
        println!("[device+] {}", fmt_device(&d));
        self.note(Note::Device(d));
    }
    fn on_device_changed(&self, d: DeviceInfo) {
        if self.verbose {
            println!("[device~] {}", fmt_device(&d));
        }
        self.note(Note::Device(d));
    }
    fn on_device_removed(&self, id: String) {
        println!("[device-] {id}");
    }
    fn on_pair_request(&self, r: PairRequest) {
        if r.incoming {
            println!(
                "[pair?] {} ({}) wants to pair. Code: {}  → `accept {}` or `reject {}`",
                r.device.name,
                r.device.id,
                r.sas,
                short(&r.device.id),
                short(&r.device.id)
            );
            if self.auto_accept {
                if let Some(n) = self.node() {
                    println!("[pair] auto-accepting {}", r.device.name);
                    if let Err(e) = n.accept_pairing(r.device.id.clone()) {
                        println!("[pair] accept failed: {e}");
                    }
                }
            }
        } else {
            println!("[pair] requested pairing with {} — confirm code {} on that device", r.device.name, r.sas);
        }
    }
    fn on_pair_result(&self, r: PairResult) {
        println!(
            "[pair] {} ({}): {:?}{}",
            r.device_name,
            r.device_id,
            r.outcome,
            r.message.as_deref().map(|m| format!(" — {m}")).unwrap_or_default()
        );
        self.note(Note::Pair(r));
    }
    fn on_packet(&self, id: String, ty: String, body: String) {
        println!("[packet] {} {ty} {body}", short(&id));
    }
    fn on_transfer(&self, t: TransferInfo) {
        let pct = (t.bytes_transferred * 100).checked_div(t.size).unwrap_or(100);
        let dir = match t.direction {
            TransferDirection::Incoming => "<-",
            TransferDirection::Outgoing => "->",
        };
        match t.state {
            TransferState::InProgress if !self.verbose && !pct.is_multiple_of(25) => {}
            _ => println!(
                "[file] {dir} {} {} {:?} {pct}% ({}/{} bytes){}{}",
                short(&t.id),
                t.name,
                t.state,
                t.bytes_transferred,
                t.size,
                t.path.as_deref().filter(|_| t.state == TransferState::Completed).map(|p| format!(" → {p}")).unwrap_or_default(),
                t.error.as_deref().map(|e| format!(" error: {e}")).unwrap_or_default(),
            ),
        }
        if self.manual_files && t.state == TransferState::Pending && t.direction == TransferDirection::Incoming {
            println!("[file] offer {} — `accept-file {}` or `reject-file {}`", t.id, short(&t.id), short(&t.id));
        }
        self.note(Note::Transfer(t));
    }
    fn on_pairing_qr_changed(&self, uri: Option<String>) {
        match uri {
            Some(u) => println!("[qr] new pairing URI:\n{u}"),
            None => println!("[qr] pairing QR hidden"),
        }
    }
    fn on_log(&self, level: LogLevel, message: String) {
        if level <= LogLevel::Warn || self.verbose {
            eprintln!("[{}] {message}", format!("{level:?}").to_lowercase());
        } else if level == LogLevel::Info && message.starts_with("orbit node") {
            println!("[info] {message}");
        }
    }
}

// ------------------------------------------------------------------ setup

fn slug(s: &str) -> String {
    let s: String = s
        .chars()
        .map(|c| if c.is_ascii_alphanumeric() { c.to_ascii_lowercase() } else { '-' })
        .collect();
    let s = s.trim_matches('-').to_string();
    if s.is_empty() { "default".into() } else { s }
}

fn build(opts: &Opts) -> Result<(Arc<OrbitNode>, mpsc::Receiver<Note>), String> {
    let data_dir = opts.data_dir.clone().unwrap_or_else(|| {
        let home = std::env::var_os("HOME").map(PathBuf::from).unwrap_or_else(|| PathBuf::from("."));
        home.join(".orbit-cli").join(slug(&opts.name))
    });
    let download_dir = opts.download_dir.clone().unwrap_or_else(|| data_dir.join("downloads"));
    let device_type = match opts.device_type.as_str() {
        "desktop" => DeviceType::Desktop,
        "laptop" => DeviceType::Laptop,
        "phone" => DeviceType::Phone,
        "tablet" => DeviceType::Tablet,
        other => return Err(format!("unknown --type {other}")),
    };
    let platform = match opts.platform.as_deref() {
        Some("macos") => Platform::Macos,
        Some("android") => Platform::Android,
        Some("windows") => Platform::Windows,
        Some(_) => Platform::Other,
        None if cfg!(target_os = "macos") => Platform::Macos,
        None => Platform::Other,
    };
    let (tx, rx) = mpsc::channel();
    let printer = Arc::new(Printer {
        node: OnceLock::new(),
        auto_accept: opts.auto_accept,
        manual_files: opts.manual_files,
        verbose: opts.verbose,
        tx: Mutex::new(tx),
    });
    let config = NodeConfig {
        data_dir: data_dir.to_string_lossy().into(),
        download_dir: download_dir.to_string_lossy().into(),
        device_name: opts.name.clone(),
        device_type,
        platform,
        app_version: format!("orbit-cli {}", env!("CARGO_PKG_VERSION")),
        relay_url: opts.relay.clone(),
        capabilities: vec![],
        listen_port: opts.port,
        enable_discovery: !opts.no_discovery,
        auto_accept_files: !opts.manual_files,
        verbose_logs: opts.verbose,
    };
    let node = OrbitNode::new(config, printer.clone()).map_err(|e| e.to_string())?;
    let _ = printer.node.set(Arc::downgrade(&node));
    if opts.no_autodial {
        node.set_auto_dial(false);
    }
    Ok((node, rx))
}

/// Resolve a device by id, id prefix, or (case-insensitive) name.
fn resolve(node: &OrbitNode, q: &str) -> Result<String, String> {
    let devs = node.devices();
    if let Some(d) = devs.iter().find(|d| d.id == q) {
        return Ok(d.id.clone());
    }
    let m: Vec<&DeviceInfo> = devs
        .iter()
        .filter(|d| d.id.starts_with(q) || d.name.eq_ignore_ascii_case(q))
        .collect();
    match m.len() {
        1 => Ok(m[0].id.clone()),
        0 => Err(format!("no device matches {q:?} (try `devices`)")),
        _ => Err(format!("{q:?} is ambiguous: {}", m.iter().map(|d| d.id.as_str()).collect::<Vec<_>>().join(", "))),
    }
}

fn wait_until<T>(timeout: Duration, mut f: impl FnMut() -> Option<T>) -> Option<T> {
    let deadline = Instant::now() + timeout;
    loop {
        if let Some(t) = f() {
            return Some(t);
        }
        if Instant::now() > deadline {
            return None;
        }
        std::thread::sleep(Duration::from_millis(100));
    }
}

/// Wait until `q` resolves to a connected device.
fn wait_connected(node: &OrbitNode, q: &str, timeout: Duration) -> Result<String, String> {
    wait_until(timeout, || {
        resolve(node, q)
            .ok()
            .filter(|id| node.device(id.clone()).is_some_and(|d| d.connected))
    })
    .ok_or_else(|| format!("{q} did not connect within {}s", timeout.as_secs()))
}

fn wait_pair_result(rx: &mpsc::Receiver<Note>, timeout: Duration) -> Result<(), String> {
    let deadline = Instant::now() + timeout;
    while let Some(left) = deadline.checked_duration_since(Instant::now()) {
        match rx.recv_timeout(left) {
            Ok(Note::Pair(r)) => {
                return if r.outcome == PairOutcome::Paired {
                    Ok(())
                } else {
                    Err(format!("pairing {:?}", r.outcome))
                }
            }
            Ok(_) => continue,
            Err(_) => break,
        }
    }
    Err("timed out waiting for the pairing result".into())
}

fn is_addr(s: &str) -> bool {
    s.contains(':') && s.rsplit(':').next().is_some_and(|p| p.parse::<u16>().is_ok())
}

fn pair_target(node: &OrbitNode, target: &str, timeout: Duration) -> Result<String, String> {
    if is_addr(target) {
        node.connect_address(target.to_string()).map_err(|e| e.to_string())?;
        let id = wait_until(timeout, || {
            node.devices()
                .into_iter()
                .find(|d| d.connected && d.addresses.iter().any(|a| a == target))
                .map(|d| d.id)
        })
        .ok_or("could not connect")?;
        node.request_pairing(id.clone()).map_err(|e| e.to_string())?;
        Ok(id)
    } else {
        let id = resolve(node, target)?;
        node.request_pairing(id.clone()).map_err(|e| e.to_string())?;
        Ok(id)
    }
}

// ------------------------------------------------------------------ interactive

const HELP: &str = "\
commands:
  devices                         list devices
  pair <dev|ip:port>              request pairing (numeric comparison)
  accept <dev> | reject <dev>     answer a pair request
  unpair <dev>
  ping <dev> [message]
  clip <dev> <text>               send clipboard text
  url <dev> <url>                 share.url
  text <dev> <text>               share.text
  send <dev> <path> [path…]       send files
  packet <dev> <type> <json>      raw packet
  battery <0-100> [charging]      broadcast battery state
  transfers                       list transfers
  accept-file <id> | reject-file <id> | cancel <id>
  qr | qr-rotate | qr-stop        show / rotate / hide the pairing URI
  pair-qr <uri>                   pair from a scanned URI
  connect <ip:port>
  rename <name>
  relay <url|off>
  net                             network-changed hint
  id                              show our id, port and addresses
  quit";

fn resolve_transfer(node: &OrbitNode, q: &str) -> Result<String, String> {
    let m: Vec<String> = node.transfers().into_iter().map(|t| t.id).filter(|id| id.starts_with(q)).collect();
    match m.len() {
        1 => Ok(m[0].clone()),
        0 => Err(format!("no transfer {q}")),
        _ => Err(format!("{q} is ambiguous")),
    }
}

fn exec(node: &Arc<OrbitNode>, line: &str) -> Result<bool, String> {
    let line = line.trim();
    if line.is_empty() {
        return Ok(true);
    }
    let (cmd, rest) = line.split_once(char::is_whitespace).unwrap_or((line, ""));
    let rest = rest.trim();
    let mut two = rest.splitn(2, char::is_whitespace);
    let a1 = two.next().unwrap_or("").trim();
    let a2 = two.next().unwrap_or("").trim();
    let need = |s: &str, what: &str| if s.is_empty() { Err(format!("usage: {cmd} {what}")) } else { Ok(()) };
    let e = |r: Result<(), OrbitError>| r.map_err(|e| e.to_string());
    match cmd {
        "help" | "?" => println!("{HELP}"),
        "quit" | "exit" | "q" => return Ok(false),
        "id" => println!(
            "{} \"{}\" port {:?} addresses {:?}",
            node.device_id(),
            node.device_name(),
            node.listen_port(),
            node.local_addresses()
        ),
        "devices" | "ls" => {
            let d = node.devices();
            if d.is_empty() {
                println!("(no devices)");
            }
            for d in d {
                println!("  {}", fmt_device(&d));
                if !d.addresses.is_empty() {
                    println!("      addresses: {}", d.addresses.join(", "));
                }
            }
        }
        "pair" => {
            need(a1, "<dev|ip:port>")?;
            let n = node.clone();
            let t = a1.to_string();
            std::thread::spawn(move || {
                if let Err(e) = pair_target(&n, &t, Duration::from_secs(10)) {
                    println!("[pair] {e}");
                }
            });
        }
        "accept" => e(node.accept_pairing(resolve(node, a1)?))?,
        "reject" => e(node.reject_pairing(resolve(node, a1)?))?,
        "unpair" => e(node.unpair(resolve(node, a1)?))?,
        "ping" => e(node.send_ping(resolve(node, a1)?, Some(a2.to_string()).filter(|s| !s.is_empty())))?,
        "clip" => {
            need(a2, "<dev> <text>")?;
            e(node.send_clipboard(resolve(node, a1)?, a2.to_string()))?
        }
        "url" => {
            need(a2, "<dev> <url>")?;
            e(node.share_url(resolve(node, a1)?, a2.to_string()))?
        }
        "text" => {
            need(a2, "<dev> <text>")?;
            e(node.share_text(resolve(node, a1)?, a2.to_string()))?
        }
        "send" => {
            need(a2, "<dev> <path>…")?;
            let id = resolve(node, a1)?;
            for p in a2.split_whitespace() {
                let tid = node.send_file(id.clone(), p.to_string()).map_err(|e| e.to_string())?;
                println!("[file] offered {p} as {}", short(&tid));
            }
        }
        "packet" => {
            let mut it = rest.splitn(3, char::is_whitespace);
            let (d, ty, body) = (it.next().unwrap_or(""), it.next().unwrap_or(""), it.next().unwrap_or("{}"));
            need(ty, "<dev> <type> <json>")?;
            e(node.send_packet(resolve(node, d)?, ty.to_string(), body.to_string()))?
        }
        "battery" => {
            let level: u8 = a1.parse().map_err(|_| "usage: battery <0-100> [charging]")?;
            let n = node.send_battery(level, a2.starts_with('c') || a2 == "true").map_err(|e| e.to_string())?;
            println!("sent to {n} device(s)");
        }
        "transfers" => {
            for t in node.transfers() {
                println!("  {} {:?} {:?} {} {}/{} {}", t.id, t.direction, t.state, t.name, t.bytes_transferred, t.size, t.path.unwrap_or_default());
            }
        }
        "accept-file" => e(node.accept_transfer(resolve_transfer(node, a1)?))?,
        "reject-file" => e(node.reject_transfer(resolve_transfer(node, a1)?))?,
        "cancel" => e(node.cancel_transfer(resolve_transfer(node, a1)?))?,
        "qr" => println!("{}", node.pairing_qr_uri().map_err(|e| e.to_string())?),
        "qr-rotate" => println!("{}", node.rotate_pairing_qr().map_err(|e| e.to_string())?),
        "qr-stop" => node.stop_pairing_qr(),
        "pair-qr" => {
            need(a1, "<uri>")?;
            let id = node.pair_from_qr(a1.to_string()).map_err(|e| e.to_string())?;
            println!("[pair] pairing with {id} via QR…");
        }
        "connect" => {
            need(a1, "<ip:port>")?;
            e(node.connect_address(a1.to_string()))?
        }
        "rename" => {
            need(rest, "<name>")?;
            e(node.rename_self(rest.to_string()))?
        }
        "relay" => {
            need(a1, "<url|off>")?;
            e(node.set_relay_url(if a1 == "off" { None } else { Some(a1.to_string()) }))?
        }
        "net" => node.network_changed(),
        other => return Err(format!("unknown command {other:?} (type `help`)")),
    }
    Ok(true)
}

fn run_interactive(node: Arc<OrbitNode>) {
    println!(
        "orbit-cli: {} \"{}\" on port {} — type `help`",
        node.device_id(),
        node.device_name(),
        node.listen_port().unwrap_or(0)
    );
    let stdin = std::io::stdin();
    let mut lines = stdin.lock().lines();
    loop {
        print!("> ");
        let _ = std::io::stdout().flush();
        let Some(Ok(line)) = lines.next() else {
            // stdin closed (e.g. running in the background): keep serving until killed.
            loop {
                std::thread::sleep(Duration::from_secs(3600));
            }
        };
        match exec(&node, &line) {
            Ok(true) => {}
            Ok(false) => break,
            Err(e) => println!("error: {e}"),
        }
    }
    node.stop();
}

// ------------------------------------------------------------------ main

fn main() {
    let cli = Cli::parse();
    if let Err(e) = real_main(cli) {
        eprintln!("error: {e}");
        std::process::exit(1);
    }
}

fn real_main(cli: Cli) -> Result<(), String> {
    let opts = cli.opts;
    let (node, rx) = build(&opts)?;
    let wait = Duration::from_secs(opts.wait);
    if let Cmd::Id = cli.cmd {
        println!("{}", node.device_id());
        return Ok(());
    }
    node.start().map_err(|e| e.to_string())?;
    let flush = || std::thread::sleep(Duration::from_millis(500));
    match cli.cmd {
        Cmd::Run => run_interactive(node),
        Cmd::Id => unreachable!(),
        Cmd::Devices => {
            std::thread::sleep(Duration::from_secs(opts.wait.min(4)));
            exec(&node, "devices")?;
        }
        Cmd::Pair { target } => {
            if !is_addr(&target) {
                wait_connected(&node, &target, wait)?;
            }
            let id = pair_target(&node, &target, wait)?;
            println!("waiting for {id} to accept…");
            wait_pair_result(&rx, Duration::from_secs(opts.wait.max(60)))?;
        }
        Cmd::Unpair { device } => {
            let _ = wait_connected(&node, &device, Duration::from_secs(opts.wait.min(5)));
            node.unpair(resolve(&node, &device)?).map_err(|e| e.to_string())?;
            flush();
        }
        Cmd::Ping { device, message } => {
            let id = wait_connected(&node, &device, wait)?;
            node.send_ping(id, message).map_err(|e| e.to_string())?;
            flush();
        }
        Cmd::Clip { device, text } => {
            let id = wait_connected(&node, &device, wait)?;
            node.send_clipboard(id, text).map_err(|e| e.to_string())?;
            flush();
        }
        Cmd::Packet { device, packet_type, body } => {
            let id = wait_connected(&node, &device, wait)?;
            node.send_packet(id, packet_type, body).map_err(|e| e.to_string())?;
            flush();
        }
        Cmd::Send { device, files } => {
            let id = wait_connected(&node, &device, wait)?;
            let mut pending = Vec::new();
            for f in &files {
                pending.push(node.send_file(id.clone(), f.to_string_lossy().into()).map_err(|e| e.to_string())?);
            }
            let mut failed = false;
            while !pending.is_empty() {
                match rx.recv_timeout(Duration::from_secs(opts.wait.max(120))) {
                    Ok(Note::Transfer(t)) if pending.contains(&t.id) && t.state.is_final() => {
                        failed |= t.state != TransferState::Completed;
                        pending.retain(|p| *p != t.id);
                    }
                    Ok(_) => {}
                    Err(_) => return Err("timed out".into()),
                }
            }
            if failed {
                return Err("some transfers failed".into());
            }
        }
        Cmd::Qr => {
            println!("{}", node.pairing_qr_uri().map_err(|e| e.to_string())?);
            println!("waiting for a device to pair (Ctrl-C to stop)…");
            run_interactive(node);
        }
        Cmd::PairQr { uri } => {
            node.pair_from_qr(uri).map_err(|e| e.to_string())?;
            wait_pair_result(&rx, Duration::from_secs(opts.wait.max(90)))?;
        }
        Cmd::Connect { address } => {
            node.connect_address(address.clone()).map_err(|e| e.to_string())?;
            let d = wait_until(wait, || {
                node.devices().into_iter().find(|d| d.connected && d.addresses.contains(&address))
            })
            .ok_or("could not connect")?;
            println!("{}", fmt_device(&d));
        }
    }
    Ok(())
}
