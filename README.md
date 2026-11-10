# Orbit

Orbit links a Mac and an Android phone, KDE Connect-style: clipboard sync, notifications,
battery, ping, find-my-phone, sharing, file transfer, media control, remote input, commands and
telephony. Every link (LAN TCP, Tailscale, Bluetooth LE, or a Cloudflare relay) carries the same
end-to-end encrypted frames.

One Rust core implements all protocol, crypto, discovery, transports and file transfer. The
native apps (SwiftUI on macOS, Kotlin/Jetpack Compose on Android) use it only through UniFFI
bindings.

## Layout

| Path | What |
|---|---|
| `protocol/` | Wire spec `PROTOCOL.md` and `test-vectors.json` (made by `gen-vectors.mjs`) |
| `core/` | `orbit-core` Rust crate (lib + staticlib + cdylib, UniFFI). API reference: [`core/API.md`](core/API.md) |
| `cli/` | `orbit-cli`, a headless peer for testing the apps without the other device |
| `uniffi-bindgen/` | The pinned UniFFI bindings generator used by the build scripts |
| `scripts/` | `build-apple.sh`, `build-android.sh` |
| `relay/` | Cloudflare Worker + Durable Object relay (PROTOCOL.md §7) |
| `mac/` | macOS app. `mac/OrbitCore/` is the generated Swift package |
| `android/` | Android app. Native libs and Kotlin bindings are generated into `android/app/src/main/` |

## Core (`core/`)

Modules: `crypto`, `frame`, `handshake`, `session`, `transport/{tcp,relay,stream}`, `discovery`,
`pairing`, `store`, `transfer`, `node`, `ffi`, `types`.

```sh
cargo test            # unit tests, test vectors, loopback, relay (mock), attach_stream
cargo clippy --workspace --all-targets
```

The tests cover: every value in `protocol/test-vectors.json`; two in-process nodes on loopback
that handshake, pair (numeric comparison and reject), exchange ping/clipboard/share/battery,
transfer a 5 MB file with SHA-256 check plus name de-duplication, unpair, re-pair and reconnect
after a restart; a raw-protocol client checking that unpaired sessions only carry `pair.*` and
`device.info`; QR pairing and file transfer through a mock relay implementing §7, including a
reconnect after the relay drops every socket and LAN taking over from relay; and BLE-style
`attach_stream` with LAN-over-Bluetooth ranking and failover.

## CLI (`cli/`)

```sh
cargo run -p orbit-cli -- run --name "Fake Phone" --type phone --platform android --auto-accept
```

`run` listens, prints events and pairing prompts (with the 6-digit code) and reads commands from
stdin (`help` lists them: `devices`, `pair`, `accept`, `ping`, `clip`, `send`, `packet`, `qr`,
`pair-qr`, `connect`, `battery`, `transfers`, …). One-shot subcommands start a node with the same
data dir, wait for the device, act and exit:

```sh
orbit-cli devices
orbit-cli pair 192.168.1.5:47820          # or a device id / id prefix / name
orbit-cli ping "Sudhan's Mac" hello
orbit-cli clip <id> "some text"
orbit-cli send <id> ./photo.jpg ./doc.pdf
orbit-cli packet <id> notification '{"id":"1","appId":"x","appName":"X","title":"Hi","text":"…","time":0,"dismissable":true,"replyable":false,"actions":[]}'
orbit-cli qr                              # print the pairing URI and wait
orbit-cli pair-qr 'orbit://pair?d=…'
orbit-cli connect 100.101.2.3:47820
```

Global options: `--name`, `--data-dir` (default `~/.orbit-cli/<name>`), `--download-dir`,
`--relay wss://…`, `--port`, `--type`, `--platform`, `--no-discovery`, `--auto-accept`,
`--manual-files`, `--no-autodial`, `--verbose`, `--wait`. Do not run two instances on the same
data dir at the same time.

## macOS bindings

```sh
scripts/build-apple.sh          # release, universal arm64 + x86_64
```

Produces `mac/OrbitCore/` (`Package.swift`, `OrbitCoreFFI.xcframework`, `Sources/OrbitCore/orbit_core.swift`).
Add it to the app as a local Swift package and `import OrbitCore`.

## Android bindings

```sh
scripts/build-android.sh        # needs the Android NDK and cargo-ndk
```

Produces `android/app/src/main/jniLibs/{arm64-v8a,x86_64}/liborbit_core.so` (minSdk 26, 16 KB
pages) and `android/app/src/main/java/uniffi/orbit_core/orbit_core.kt`. The app depends on
`net.java.dev.jna:jna:5.17.0@aar`. See `core/API.md` for permissions, the multicast lock and the
foreground service.

## Relay (`relay/`)

_To be filled in by the relay agent. See `relay/README.md`._

## macOS app (`mac/`)

Native SwiftUI app (macOS 15+, Swift 6 strict concurrency) built as a Swift package
(`mac/Orbit/`) on top of the generated `mac/OrbitCore` bindings. All protocol, crypto, networking
and file transfer stay in the Rust core; the app bridges platform features.

```sh
mac/build.sh                 # builds the core bindings if missing/stale, the app, icon, Info.plist,
                             # ad-hoc signature → mac/build/Orbit.app
mac/build.sh --debug         # debug build;  --core forces a core rebuild;  ORBIT_UNIVERSAL=1 for arm64+x86_64
open mac/build/Orbit.app
tail -f ~/Library/Application\ Support/Orbit/orbit.log     # or: log stream --predicate 'subsystem == "dev.orbit.mac"'
```

Layout: `Sources/Orbit/App` (entry, menu bar extra, Services/Open-With handlers),
`Model` (`AppModel` — `@Observable` MainActor wrapper of `OrbitNode`; `OrbitBridge` hops listener
callbacks to the main queue; `AppSettings` in UserDefaults), `Features` (Clipboard, Notifications,
Media, Input, Commands, Battery, Bluetooth, FindMy, NetworkMonitor, DebugHooks), `UI` (aurora
background, glass components, the orbit visualization, screens). `Support/` holds the Info.plist,
entitlements and the CoreGraphics icon renderer.

Storage: settings in UserDefaults (`dev.orbit.mac`), identity/paired store + log in
`~/Library/Application Support/Orbit`, downloads in `~/Downloads/Orbit` (configurable).

Features: menu bar extra + main window; discovery, numeric-comparison and QR pairing, unpair;
device dashboard (active/live transports, Tailscale hint, battery ring, last seen); two-way
clipboard sync; notification mirroring with reply/actions/dismiss + in-app feed; file drag & drop
(onto a planet, the drop zone, the Dock icon, or Finder → Services → "Send to Phone with Orbit"),
transfer list with progress/speed/cancel/reveal, manual accept when auto-accept is off;
share URL/text both ways; find my phone both ways (full-screen alarm on the Mac); ping; remote
input via CGEvent; phone media card + Music/Spotify exposed to the phone via AppleScript; custom
shell commands + built-ins (lock, sleep, screen saver, mute); Mac battery broadcast; telephony
banner; BLE L2CAP peripheral bridged to `attachStream`; `networkChanged()` on path changes/wake;
onboarding with permission prompts; launch at login.

Permissions to grant: Notifications, Accessibility (remote input), Local Network, Bluetooth,
Automation (Music/Spotify/System Events). The build is ad-hoc signed, so macOS may ask again for
Accessibility after each rebuild (remove and re-add Orbit in System Settings if input stops).

Testing with `orbit-cli` as a fake phone (isolated data dir + defaults suite, auto-accept pairing,
debug command file):

```sh
open -n --env ORBIT_DATA_DIR=/tmp/orbit-test --env ORBIT_DEBUG=1 --env ORBIT_AUTO_ACCEPT_PAIR=1 \
     --env ORBIT_SKIP_ONBOARDING=1 mac/build/Orbit.app
cargo run -p orbit-cli -- run --name "Pixel 9" --type phone --platform android --port 47830 --auto-accept
#   then in the CLI: pair <mac-id-prefix>, ping …, clip …, packet … notification {…}, send … <file>
echo "send /path/to/file" > /tmp/orbit-test/debug.cmd   # app → phone; also: ping, clip, url, text,
                                                        # findphone, section <name>, qr, state, quit
cat /tmp/orbit-test/debug-state.json                    # devices, transfers, notifications, clipboard…
```

Other env vars: `ORBIT_PORT`, `ORBIT_VERBOSE=1`. Screenshots: `mac/screenshots/`.

## Android app (`android/`)

_To be filled in by the Android app agent._
