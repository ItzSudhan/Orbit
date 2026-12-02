<p align="center">
  <img src="design/icon/orbit-512.png" width="128" alt="Orbit icon">
</p>

<h1 align="center">Orbit</h1>

<p align="center">
  Your phone and your computer, in one orbit.<br>
  Clipboard, notifications, files, media and screens between Android and macOS or Windows,
  end-to-end encrypted.
</p>

<p align="center">
  <a href="https://github.com/ItzSudhan/Orbit/releases/latest"><b>Download the latest release</b></a>
  · macOS (Apple silicon + Intel) · Android · Windows
</p>

<p align="center">
  <img src="docs/screenshots/mac-home-light.png" width="49%" alt="Orbit on macOS, light mode">
  <img src="docs/screenshots/mac-home-dark.png" width="49%" alt="Orbit on macOS, dark mode">
</p>

## Screenshots

**Android**

<p align="center">
  <img src="docs/screenshots/android-home-light.png" width="24%" alt="Android home">
  <img src="docs/screenshots/android-device-light.png" width="24%" alt="Android device card">
  <img src="docs/screenshots/android-notifications-dark.png" width="24%" alt="Android notification mirroring">
  <img src="docs/screenshots/android-remote-light.png" width="24%" alt="Android remote touchpad">
</p>

**Windows**

<p align="center">
  <img src="docs/screenshots/windows-home-light.png" width="49%" alt="Orbit on Windows, home with update banner">
  <img src="docs/screenshots/windows-devices-dark.png" width="49%" alt="Orbit on Windows, devices">
</p>

**Built-in updates**: Orbit checks GitHub Releases, shows what's new and installs the update in place.

<p align="center">
  <img src="docs/screenshots/mac-update-sheet-dark.png" width="70%" alt="Update sheet on macOS">
</p>

## Features

- Clipboard sync, both ways
- Notification mirroring with reply, dismiss and actions
- File transfers both ways, and browsing files on the other device
- Media controls, remote mouse / keyboard / presenter, live screen view in both directions
- Find my phone, battery, ping, custom commands, calls and SMS
- Pair by scanning a QR code, confirm with a 6-digit code
- Works over Wi-Fi, Tailscale, Bluetooth LE (Mac) or a Cloudflare relay, all with the same
  end-to-end encrypted frames
- Light and dark mode, auto-update on every platform

## How it's built

One Rust core implements all protocol, crypto, discovery, transports and file transfer. The
native apps (SwiftUI on macOS, Kotlin/Jetpack Compose on Android, Compose Multiplatform Desktop on
Windows) use it only through UniFFI bindings.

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
| `desktop/` | Windows app (Compose Multiplatform Desktop, packaged as an MSI). See [`desktop/README.md`](desktop/README.md) |
| `docs/screenshots/` | Screenshots used in this README |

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
mac/build.sh                 # builds the core bindings if missing/stale (universal), the app, icon,
                             # Info.plist, ad-hoc signature → mac/build/Orbit.app
mac/build.sh --debug         # debug build;  --core forces a core rebuild
ORBIT_ARM64_ONLY=1 mac/build.sh   # faster arm64-only core;  ORBIT_UNIVERSAL=1 also builds the app universal
open mac/build/Orbit.app
tail -f ~/Library/Application\ Support/Orbit/orbit.log     # or: log stream --predicate 'subsystem == "dev.orbit.mac"'
```

Look: light, airy default (white cards, soft lavender shadows, periwinkle accent) with the orbit
scene (this Mac as a glowing orb, devices orbiting with mint glow rings, travelling satellites,
data-flow beams while transferring; drop files on a device to send). Settings → Appearance:
Light (default) / Dark (animated aurora + glass) / System.

Layout: `Sources/Orbit/App` (entry, menu bar extra, Services/Open-With handlers),
`Model` (`AppModel` — `@Observable` MainActor wrapper of `OrbitNode`; `OrbitBridge` hops listener
callbacks to the main queue; `FrameBridge` decodes live frames off-main; `AppSettings` in
UserDefaults), `Features` (Clipboard, Notifications, Media, Input, Commands, Battery, Bluetooth,
FindMy, NetworkMonitor, ScreenShare, Phone, Files, Messages, System, DebugHooks), `UI` (theme +
components, the orbit scene, screens, overlays). `Support/` holds the Info.plist, entitlements and
the CoreGraphics icon renderer.

Storage: settings in UserDefaults (`dev.orbit.mac`), identity/paired store + log in
`~/Library/Application Support/Orbit`, downloads in `~/Downloads/Orbit` (configurable).

Sections: Orbit (scene + device panel), Discover, Messages, Files, Phone screen, Notifications,
Media, Transfers, Settings, plus Commands and an "All actions" sheet (Quick actions → See all, ⌘K)
that lists every capability as a button.

Features:
- Core links: menu bar extra and main window; discovery, numeric-comparison and QR pairing, unpair;
  device panel (live transports, Tailscale hint, battery ring, last seen, connectivity bars,
  presenter state, phone system info).
- Sync: two-way clipboard; notification mirroring with reply / actions / dismiss and an in-app feed.
- Files: drag & drop (onto a planet, the drop zone, the Dock icon, or Finder → Services → "Send to
  Phone with Orbit"), transfers with progress, speed and cancel; a Finder-like browser for the
  phone's storage (grid/list, thumbnails, download, upload into the open folder).
- Serving the phone (toggles in Settings): this Mac's Home / Desktop / Documents / Downloads /
  Volumes, with paths outside them refused; Mac screenshot and live screen stream
  (ScreenCaptureKit, channel-1 JPEG frames); tap-to-point (`input.pointer`).
- Controlling the phone: live phone screen with click = tap, hold = long press, drag = swipe,
  wheel = scroll, typing = text; back / home / recents / shade / volume / lock buttons;
  one-click phone screenshot and camera photo (front/back) opening in a viewer.
- Messages: SMS conversations, threads, compose/reply, live incoming SMS with inline-reply
  notifications, and contact names and avatars.
- Phone controls: volume, ringer mode, DND, lock, power menu, ring.
- This Mac: `system.power` from the phone (shutdown, restart, logout, sleep, lock, screensaver,
  display sleep, power menu) with a cancellable countdown banner; `system.info` and
  `system.volume` answers.
- Also: share URL/text both ways; find my phone both ways (full-screen alarm on the Mac); ping;
  remote mouse and keyboard via CGEvent; phone media card, with Music/Spotify exposed to the phone;
  custom shell commands plus built-ins; Mac battery; telephony banner (Mac media pauses during
  calls); BLE L2CAP peripheral; `networkChanged()` on network change; onboarding; launch at login.

Permissions to grant: Notifications, Accessibility (remote input), Screen Recording (phone views
or screenshots the Mac), Local Network, Bluetooth, Automation (Music/Spotify/System Events, also
used for shutdown/restart/logout). The build is ad-hoc signed, so macOS may ask again for
Accessibility / Screen Recording after a rebuild (remove and re-add Orbit if they stop working).

Testing with `orbit-cli` as a fake phone (isolated data dir + defaults suite, auto-accept pairing,
debug command file):

```sh
open -n --env ORBIT_DATA_DIR=/tmp/orbit-test --env ORBIT_DEBUG=1 --env ORBIT_AUTO_ACCEPT_PAIR=1 \
     --env ORBIT_SKIP_ONBOARDING=1 mac/build/Orbit.app
cargo run -p orbit-cli -- run --name "Pixel 9" --type phone --platform android --port 47830 --auto-accept
#   then in the CLI: pair <mac-id-prefix>, ping …, clip …, packet <mac> <type> {…}, send … <file>
echo "send /path/to/file" > /tmp/orbit-test/debug.cmd   # app → phone; also: ping, clip, url, text,
        # findphone, section <name>, qr, actions, viewer <png>, appearance <light|dark|system>, state, quit
cat /tmp/orbit-test/debug-state.json                    # devices, transfers, notifications, clipboard…
```

Other env vars: `ORBIT_PORT`, `ORBIT_VERBOSE=1`. Screenshots: `mac/screenshots/`.

## Android app (`android/`)

Native Kotlin + Jetpack Compose (single activity, Navigation, Material 3, light "orbit" design
matching the Mac app). All protocol, crypto, networking and file transfer come from `orbit-core`
through the UniFFI Kotlin bindings (JNA). App id `dev.orbit.android`, minSdk 26 (BLE L2CAP on 29+),
compile/target SDK 36, AGP 9.2.1 / Gradle 9.4.1 / Kotlin 2.2.10.

```sh
android/build.sh            # scripts/build-android.sh, then ./gradlew :app:assembleDebug
android/build.sh all        # debug + release (R8, signed with the debug key so it sideloads)
cd android && ./gradlew assembleDebug    # if the core libs/bindings are already generated
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
```

Needs JDK 17 (`JAVA_HOME`), the Android SDK (`android/local.properties` → `sdk.dir`, gitignored),
and the NDK + `cargo-ndk` for the core build.

Layout (`android/app/src/main/java/dev/orbit/android/`):

| Path | What |
|---|---|
| `service/OrbitService` | Foreground service (connectedDevice) owning the `OrbitNode`: multicast lock, network callback → `networkChanged()`, battery reporting, clipboard auto-send, persistent notification with quick actions. Starts on app open and on boot |
| `service/OrbitListener` | `NodeListener` + `FrameListener` → StateFlows in `data/OrbitRepository`; routes every §6/§6b packet |
| `feature/` | Notification mirroring + phone media (`NotificationMirrorService`, `PhoneMediaBridge`), clipboard (activity trick + QS tile), share target, find-my-phone ringer, file store (Downloads/Orbit via MediaStore), telephony, BLE L2CAP bridge to `attachStream` |
| `feature/remote/` | The Mac controlling the phone: accessibility remote input, MediaProjection screen stream / screenshots, SMS & contacts, camera capture, volume / ringer / DND / connectivity, phone file server, power & sysinfo |
| `ui/` | Compose screens: Orbit home (orbit scene, device card, quick actions, drop zone, now playing), Discover/pairing (QR via CameraX + ML Kit, address, link), Mac screen (live view + control), Mac files, Media + Mac volume, Transfers, Touchpad / keyboard / slides, Commands, Power, Find, Notifications, Settings, onboarding, all-actions sheet |

Permissions the user grants in onboarding or Settings: notifications, notification access
(mirroring + media), Accessibility (remote control), All files access (file browsing), SMS &
contacts, phone/call log, camera, nearby devices (BLE), Do Not Disturb access, and the
battery-optimization exemption. SMS, call log and all-files access are restricted by Play policy,
so these builds are meant to be **sideloaded only**.

Debug builds include a test hook driven from adb (`dev.orbit.android/.debug.DebugReceiver`, action
`dev.orbit.android.DEBUG`, extras `cmd`/`arg`/`arg2`: `autopair on`, `connect host:port`,
`pair first`, `ping`, `clip`, `send <path>`, `packet <type> <json>`, `pairqr <uri>` …), so you can
pair it with `orbit-cli` from the emulator (`10.0.2.2`). Screenshots: `android/screenshots/`.

