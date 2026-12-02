# Orbit Protocol v1

Orbit links a Mac and an Android phone (KDE Connect-style). Every link — LAN TCP, Tailscale,
Bluetooth LE, or the Cloudflare relay — carries the same **frames**, encrypted end to end.
The relay and the network only ever see public keys and ciphertext.

The Rust core (`core/`) is the single implementation of everything in this file. Apps never
re-implement it; they talk to the core through UniFFI.

## 1. Identity

- Each device has a long-term **X25519 static keypair**, generated on first launch and kept forever.
- `deviceId` = lowercase hex of the first 16 bytes of `SHA-256(staticPublicKey)` (32 hex chars).
- `deviceType`: `"desktop" | "laptop" | "phone" | "tablet"`. `platform`: `"macos" | "android" | "windows"`.
- Base64 in this spec = standard base64 with padding. Base64url (no padding) only in the QR code.

## 2. Ports and discovery

| What | Value |
|---|---|
| TCP listen port | `47820` (fall back to an OS-assigned port if busy; advertise the real one) |
| UDP discovery port | `47821` |
| mDNS service | `_orbit._tcp.local.`, TXT: `id`, `name`, `type`, `v=1` |

UDP announce (plaintext JSON, broadcast to `255.255.255.255:47821` on start and every 10 s;
reply with a unicast announce when you hear an unknown device):

```json
{"type":"announce","v":1,"id":"<deviceId>","name":"Sudhan's Mac","deviceType":"laptop","port":47820}
```

**Tailscale** needs nothing special: it is IP. Each paired device remembers every address the
peer reported in `device.info` (LAN and `100.x.y.z` tailnet addresses) and dials them all.

## 3. Framing

A **frame** is a byte string. Over streams (TCP, BLE L2CAP) each frame is prefixed with a
4-byte big-endian length (max 4 MiB). Over WebSocket (relay) one binary message = one frame.

Frame byte 0:

| Byte 0 | Meaning | Rest |
|---|---|---|
| `0x00` | Plaintext hello | UTF-8 JSON (`hello`, §4) |
| `0x01` | Encrypted | `nonce(12) ‖ ciphertext ‖ tag(16)` — ChaCha20-Poly1305, AAD empty |

Decrypted plaintext byte 0:

| Byte 0 | Meaning | Rest |
|---|---|---|
| `0x01` | Packet | UTF-8 JSON packet (§6) |
| `0x02` | File chunk | `transferId(16 raw UUID bytes) ‖ offset(u64 BE) ‖ data(≤ 262144 bytes)` |

Nonces are 12 random bytes per frame.

## 4. Handshake

On every new link, **both** sides immediately send a hello frame (`0x00` + JSON):

```json
{"type":"hello","v":1,"id":"<deviceId>","name":"Pixel 9","deviceType":"phone","platform":"android",
 "staticKey":"<b64 32 bytes>","ephemeralKey":"<b64 32 bytes>"}
```

A fresh ephemeral X25519 keypair is generated per link. Verify `id == deviceId(staticKey)`; else close.

Key schedule (`lo`/`hi` = the two ephemeral public keys sorted bytewise; equal → abort):

```
dh1   = X25519(myEphemeralPriv, peerEphemeralPub)
dh2   = X25519(myStaticPriv,    peerStaticPub)
ikm   = dh1 ‖ dh2
salt  = SHA-256(lo ‖ hi)
okm   = HKDF-SHA256(ikm, salt, info="orbit/v1/session", L=64)
kLo   = okm[0..32]   // send key of the device whose ephemeral key is lo
kHi   = okm[32..64]  // send key of the device whose ephemeral key is hi
sasN  = u32_be(HKDF-SHA256(ikm, salt, info="orbit/v1/sas", L=4)) mod 1_000_000
sas   = sasN as 6 decimal digits, zero-padded
```

Each side encrypts with its own key and decrypts with the peer's key.

If the peer is already paired, its `staticKey` must match the stored key, or the link is
closed and flagged as an identity mismatch. Because `dh2` uses the static keys, a successful
decrypt proves the peer holds the paired private key.

**Duplicate links:** keep one live session per peer per transport. If two TCP links come up at once,
keep the one dialed by the device with the lexicographically lower `deviceId`.

**Transport rank** (send on the best live link): `lan` (TCP, incl. Tailscale) = 3, `bluetooth` = 2, `relay` = 1.

## 5. Pairing

Unpaired sessions may only carry `pair.*` and `device.info`; all other packets are dropped.

**Numeric comparison:** either side sends `pair.request {}`. Both UIs show the 6-digit `sas`.
The receiving user confirms → `pair.accept {}` (or `pair.reject {}`). On accept both sides store
`{id, name, deviceType, platform, staticKey, addresses}`. `unpair {}` deletes it on both sides.

**QR pairing** (works across networks): the Mac shows
`orbit://pair?d=<base64url(JSON)>` with

```json
{"id":"…","name":"…","k":"<b64 staticKey>","a":["192.168.1.5:47820","100.101.2.3:47820"],
 "r":"wss://relay.example.workers.dev","t":"<b64url 16 random bytes token>"}
```

While the QR is shown the Mac also sits in the relay **pairing room** (§7). The phone dials all
addresses and the pairing room in parallel. On the first successful handshake whose
`staticKey == k`, it sends `pair.request {"token":"…"}`. The Mac auto-accepts if the token
matches the QR on screen, then rotates the token.

## 6. Packets

```json
{"id":"<uuid v4>","type":"<type>","body":{ … }}
```

Unknown types are ignored. Bodies are always objects.

| Type | Direction | Body |
|---|---|---|
| `device.info` | both, after handshake | `{name, deviceType, platform, appVersion, capabilities:[…], addresses:["ip:port"], relay?:url}` |
| `pair.request` / `pair.accept` / `pair.reject` / `unpair` | both | `{token?}` / `{}` |
| `ping` | both | `{message?}` |
| `battery` | both | `{level:0-100, charging:bool}` |
| `clipboard` | both | `{text}` |
| `notification` | phone→mac | `{id, appId, appName, title, text, time:ms, icon?:b64png≤96px, dismissable, replyable, actions:[str]}` |
| `notification.remove` | phone→mac | `{id}` |
| `notification.dismiss` | mac→phone | `{id}` |
| `notification.reply` | mac→phone | `{id, text}` |
| `notification.action` | mac→phone | `{id, action}` |
| `findmyphone` / `findmyphone.stop` | both | `{}` (ring loudly / stop) |
| `share.url` | both | `{url}` (open it) |
| `share.text` | both | `{text}` |
| `file.offer` | sender | `{transferId:uuid, name, size, mime}` |
| `file.accept` / `file.reject` | receiver | `{transferId}` / `{transferId, reason?}` |
| `file.complete` | sender | `{transferId, sha256:hex}` |
| `file.received` | receiver | `{transferId, ok:bool}` |
| `file.cancel` | both | `{transferId}` |
| `media.state` | both | `{source, title, artist, album, playing, position:ms, duration:ms, volume:0-100, artwork?:b64jpeg≤256px}` |
| `media.request` | both | `{}` |
| `media.action` | both | `{action:"playpause"\|"play"\|"pause"\|"next"\|"previous"\|"seek"\|"volume", value?:number}` |
| `input.move` | phone→mac | `{dx, dy}` (floats, points) |
| `input.click` | phone→mac | `{button:"left"\|"right"\|"middle", count:1\|2}` |
| `input.drag` | phone→mac | `{state:"start"\|"end"}` |
| `input.scroll` | phone→mac | `{dx, dy}` |
| `input.text` | phone→mac | `{text}` |
| `input.key` | phone→mac | `{key, modifiers:["cmd"\|"shift"\|"alt"\|"ctrl"]}` key ∈ `enter backspace tab escape space up down left right home end pageup pagedown delete f1…f12` or a single character |
| `command.list` | mac→phone | `{commands:[{id, name, icon}]}` |
| `command.request` | phone→mac | `{}` |
| `command.run` | phone→mac | `{id}` |
| `telephony` | phone→mac | `{event:"ringing"\|"missed"\|"talking"\|"ended", number, contact?}` |

Capabilities = `clipboard notifications battery ping findmyphone share files media input commands telephony`.

### File transfer

1. Sender: `file.offer`. 2. Receiver: `file.accept` (auto-accept for paired devices by default)
or `file.reject`. 3. Sender streams `0x02` chunks in order (256 KiB). Other packets may interleave.
4. Sender: `file.complete` with the SHA-256 of the whole file. 5. Receiver verifies, then
replies `file.received {ok}`. Either side may `file.cancel` at any time.

## 6b. Extended features (v1.1)

### Live frames (plaintext byte `0x03`)

Decrypted plaintext byte 0 = `0x03` is a **live frame**: `channel(u8) ‖ payload`. The core treats the payload as opaque.
Delivery is latest-wins: if an unsent frame on the same channel is still queued for a peer, the new frame replaces it.
Frames never block packets or file chunks for long.

| Channel | Payload |
|---|---|
| `1` screen | `width(u16 BE) ‖ height(u16 BE) ‖ JPEG bytes` |

### File-offer purpose

`file.offer` may carry `purpose`: `"screenshot" | "photo" | "fs" | "share"` (absent = user send). Receivers use it
to decide the UI. For example, a screenshot opens a full-screen viewer immediately, and an `fs` download goes to the browse view.

### New packets

| Type | Direction | Body |
|---|---|---|
| `fs.roots` | both | `{requestId}` → answered by `fs.listing` with `path:""` and one entry per root (Mac: Home, Desktop, Documents, Downloads, Volumes; Android: Internal storage, DCIM, Pictures, Download, Music, Documents) |
| `fs.list` | both | `{requestId, path}` |
| `fs.listing` | both | `{requestId, path, entries:[{name, path, dir:bool, size, modified:ms, mime?}], error?}` |
| `fs.get` | both | `{path}` → peer sends that file with `file.offer purpose:"fs"` |
| `fs.thumbnail` | both | `{requestId, path, size:px}` → `fs.thumbnail.result {requestId, path, jpeg:b64, error?}` |
| `fs.put` | — | (upload into a folder) = `file.offer` with extra `targetDir` |
| `screen.capture` | both | `{}` → peer captures its screen and sends it as `file.offer purpose:"screenshot"` (PNG/JPEG) |
| `screen.stream.start` | both | `{maxWidth, fps, quality:0-100}` → peer streams channel-1 frames until `screen.stream.stop {}` |
| `screen.stream.config` | both | `{maxWidth?, fps?, quality?}` → change a running stream in place (no new consent); fps up to 30. Peers that don't know it ignore it |
| `screen.stream.state` | both | `{active:bool, error?}` (e.g. permission denied) |
| `input.pointer` | phone→mac | `{x, y}` normalized 0..1 absolute position on the main display (used with the live view) |
| `remote.tap` | mac→phone | `{x, y}` normalized 0..1 |
| `remote.longpress` | mac→phone | `{x, y}` |
| `remote.swipe` | mac→phone | `{x1, y1, x2, y2, durationMs}` |
| `remote.scroll` | mac→phone | `{x, y, dx, dy}` |
| `remote.key` | mac→phone | `{key:"back"\|"home"\|"recents"\|"notifications"\|"quicksettings"\|"lock"\|"screenshot"\|"volume_up"\|"volume_down"\|"backspace"\|"enter"}` |
| `remote.text` | mac→phone | `{text}` (typed into the focused field) |
| `sms.conversations.request` | mac→phone | `{}` → `sms.conversations {conversations:[{threadId, address, contact?, snippet, time, unread, read:bool}]}` |
| `sms.messages.request` | mac→phone | `{threadId, limit}` → `sms.messages {threadId, messages:[{id, address, body, time, outgoing:bool}]}` |
| `sms.received` | phone→mac | `{threadId, message:{id, address, contact?, body, time, outgoing:false}}` |
| `sms.send` | mac→phone | `{address, text}` → `sms.sent {address, ok, error?}` |
| `contacts.request` | mac→phone | `{}` → `contacts {contacts:[{name, numbers:[str], photo?:b64jpeg≤96px}]}` |
| `camera.capture` | mac→phone | `{facing:"back"\|"front"}` → photo sent as `file.offer purpose:"photo"` |
| `system.volume` | both | `{level?:0-100, muted?:bool}` set; reply/push `system.volume.state {level, muted}` |
| `system.volume.request` | both | `{}` |
| `connectivity` | phone→mac | `{network:"wifi"\|"5g"\|"lte"\|"3g"\|"none", signal:0-4, carrier?}` |
| `phone.ringer` | mac→phone | `{mode:"normal"\|"vibrate"\|"silent"}` |
| `dnd` | both | `{enabled:bool}` (best effort) |
| `system.power` | both | `{action:"shutdown"\|"restart"\|"sleep"\|"lock"\|"logout"\|"screensaver"\|"displaysleep"\|"powermenu", delaySec?:int}` → `system.power.result {action, ok, error?}`. Android without root supports only `lock`, `powermenu`, `screensaver` (screen off via lock) |
| `system.power.cancel` | both | `{}` cancels a pending delayed action |
| `system.info.request` | both | `{}` → `system.info {os, osVersion, model, cpu?, memTotal?, memUsed?, diskTotal?, diskFree?, uptimeSec?, cpuLoad?:0-100}` (shown in the device panel) |

New capabilities: `fs screen remote sms contacts camera volume connectivity power sysinfo`.

## 7. Relay (Cloudflare Worker + Durable Object)

```
GET wss://<relay>/v1/room/<roomId>?device=<deviceId>     (WebSocket upgrade)
GET https://<relay>/health                                → "ok"
```

- **Paired room:** `roomId = hex(HKDF-SHA256(ikm = X25519(myStaticPriv, peerStaticPub), salt = 32 zero bytes, info = "orbit/v1/room", L=16))`.
  Only the two paired devices can compute it.
- **Pairing room:** `roomId = hex(SHA-256("orbit/v1/pair" ‖ macStaticPub)[0..16])`.
- `roomId` must match `^[0-9a-f]{32}$`. `device` must match `^[0-9a-f]{32}$`. At most 2 devices per room;
  a new socket with an existing `device` replaces the old one; a 3rd distinct device gets close code 4009.
- Binary messages are forwarded verbatim to the other device in the room.
- Text control from relay: `{"t":"peers","peers":["<deviceId>",…]}` sent to everyone on any join/leave.
  When a new peer appears, clients start a fresh handshake (send hello, discard any old relay session).
- Keepalive: client sends text `ping` every 30 s; relay answers `pong` (auto-response, no wake-up).
- Max message 1 MiB.

## 8. Bluetooth LE

The Mac is the peripheral, the phone the central.

| Item | UUID / value |
|---|---|
| Service | `4f524249-5400-4000-8000-000000000001` |
| PSM characteristic (read) | `4f524249-5400-4000-8000-000000000002`, value = u16 little-endian L2CAP PSM |
| Identity characteristic (read) | `4f524249-5400-4000-8000-000000000003`, value = JSON `{"id","name"}` |

The Mac publishes an L2CAP channel (CoreBluetooth `publishL2CAPChannel(withEncryption:false)`); the phone
opens it with `createInsecureL2capChannel(psm)`. That stream then carries length-prefixed frames
exactly like TCP. The platform owns the BLE stream; the core runs the protocol over it (§ core API
`attach_stream`).

## 9. Test vectors

`protocol/test-vectors.json` is generated by `protocol/gen-vectors.mjs` (Node built-in crypto).
The Rust core must reproduce every value.
