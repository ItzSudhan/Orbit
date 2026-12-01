# Orbit for Windows (desktop/)

Compose Multiplatform Desktop (Kotlin/JVM) client. It is a "computer" peer exactly like the Mac app,
built on the Rust core `orbit-core` through UniFFI Kotlin bindings and JNA. The UI follows the
Periwinkle design system (`design/DESIGN.md`). It runs on macOS too (for development); everything
Windows-only is guarded by `Os.isWindows`.

## Layout

```
desktop/
  build.gradle.kts            app, packaging (MSI/EXE/DMG), JVM flags, ProGuard, `screenshots` task
  proguard-rules.pro          shrinking rules for packageRelease*
  appResources/<os>-<arch>/   native orbit-core (orbit_core.dll / liborbit_core.dylib), bundled by jpackage
  packaging/                  orbit.ico (MSI/EXE), orbit.icns, orbit.png
  src/generated/kotlin/       UniFFI bindings (generated, package uniffi.orbit_core)
  src/main/kotlin/dev/orbit/desktop/
    Main.kt                   window, tray, single instance, native library path
    Screenshots.kt            offscreen renderer for ./gradlew screenshots
    model/                    AppModel (all state), Settings, Demo data, JSON helpers, log
    features/                 clipboard, battery, media, input, screen share, files, SMS, phone,
                              commands, find-my-PC, power/volume/sysinfo, notifications, Updater
    platform/                 Os, Win32 (JNA), PowerShell helper, autostart, file dialogs
    ui/                       App (sidebar + screens + overlays), theme, components, screens/
  src/main/resources/         Outfit font, icons, scripts/orbit-helper.ps1 (media session + volume)
```

## Build and run (macOS or Windows)

Requirements: JDK 17, Rust stable, and on macOS `cargo install cargo-xwin` if you want the Windows DLL.

```sh
scripts/build-desktop.sh            # host orbit-core + Kotlin bindings
scripts/build-desktop.sh --windows  # also cross-build appResources/windows-x64/orbit_core.dll (static CRT)
cd desktop
./gradlew run                       # the app
ORBIT_DEMO=1 ./gradlew run          # demo data, no network
./gradlew screenshots               # renders every screen, light + dark, into desktop/screenshots/
```

Useful environment variables: `ORBIT_DATA_DIR` (state folder), `ORBIT_PORT` (TCP port),
`ORBIT_VERBOSE=1`, `ORBIT_AUTO_ACCEPT_PAIR=1` (testing), `ORBIT_VERSION` (build version).

A fake phone to test against:

```sh
cargo run -p orbit-cli -- --name "Pixel 9" --type phone --platform android --auto-accept run
```

## Package on Windows

On Windows (Git Bash for the script):

```sh
bash scripts/build-desktop.sh
cd desktop
ORBIT_VERSION=0.0.1 ./gradlew packageReleaseMsi   # -> build/compose/binaries/main-release/msi/Orbit-0.0.1.msi
```

`packageMsi` (no ProGuard) also works. The MSI is per-user, adds a Start-menu entry and a desktop
shortcut, and upgrades in place (fixed `upgradeUuid`). `orbit_core.dll` is installed to
`<install dir>\app\resources\` and found through `compose.application.resources.dir`. jpackage
needs WiX Toolset 3.x on the PATH.

The version comes from `ORBIT_VERSION` (a leading `v` is stripped) or else the workspace
`Cargo.toml` `version`. MSI accepts `0.x.y`. The macOS DMG needs a major version above 0, so local
DMGs map `0.a.b` to `1.a.b`.

## Updates

`features/Updater.kt` checks `https://api.github.com/repos/ItzSudhan/Orbit/releases/latest` about
15 s after launch and every 12 h (Settings › "Check for updates automatically"). When a newer
release has an `Orbit-<version>-Windows.msi` asset, Home shows a banner and the tray shows one
notification for that version. "Update now" downloads the MSI to `%TEMP%`, checks its size, runs
`msiexec /i … /passive /norestart && start "" Orbit.exe` detached, and quits. On other OSes it
opens the release page.

## Notes

- Idle cost: nothing polls while no phone is connected. Clipboard, battery and media loops start on
  the first connection. Closing the window disposes the whole Compose window, leaving only the
  tray. The JVM uses Serial GC with a small heap and C1 only (see `jvmArgs`).
- Bluetooth transport is not available on Windows. Wi-Fi/LAN, Tailscale and the relay are.
- Windows features use JNA (user32/kernel32/dwmapi/advapi32) and a long-lived PowerShell helper
  (`orbit-helper.ps1`) for media sessions and Core Audio volume.
