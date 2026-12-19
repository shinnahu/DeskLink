# DeskLink wire protocol — v1

DeskLink = Windows host (`host/`, C++) + Android client (`android/`, Java).
This document is the single source of truth for everything that crosses the network.

## 0. Conventions

* TCP port **47810** (session), UDP port **47811** (LAN discovery).
* All integers are **big-endian**. `i32`/`i16` are two's complement.
* `str` = `u16 byteLength` + UTF-8 bytes (no terminator).
* `tail` = all remaining bytes of the message.
* Crypto: NIST P-256 (secp256r1) for ECDH and ECDSA, SHA-256, HMAC-SHA256, AES-256-GCM (16-byte tag).

## 1. LAN discovery (UDP 47811, plaintext)

* Client → broadcast (`255.255.255.255` **and** the Wi-Fi subnet broadcast, 3 times at 0/300/800 ms):
  ASCII `DESKLINK?1` (10 bytes).
* Host → unicast reply to the request's source IP:port:
  ASCII `DESKLINK!1` immediately followed by a UTF-8 JSON object:
  ```json
  {"id":"<32 hex hostId>","name":"ASUS-PC","port":47810,"fp":"<64 hex fingerprint>","pairing":true,"busy":false,"ver":1}
  ```
  `pairing` = host currently accepts new pairings; `busy` = a session is active. The client takes the IP from the UDP source address.
* The same request may also be sent **unicast** to a known host address (cheap LAN liveness check).
* The host answers only requests from the home network (see "local" in §2).

## 2. Handshake (TCP 47810)

Before encryption, each handshake message is framed as `u32 length` + `body` (length ≤ 4096).

### Knock (connections from the internet)
A peer is **local** if its address is loopback, private or link-local IPv4, or IPv6 loopback, link-local or
unique-local (`fc00::/7`); IPv4-mapped IPv6 counts as its IPv4. `100.64.0.0/10` is local only when the connection
arrived on one of the host's own Tailscale addresses: internet companies use the same range for their customers
(CGNAT), and those are strangers. Anyone else is on the internet (mobile data), and its first frame must be a knock,
body = 60 bytes:

| field | size |
|---|---|
| magic ASCII `DLKN` | 4 |
| `u64` unix time (seconds) | 8 |
| nonce (random) | 16 |
| `HMAC-SHA256(key = SHA256(token), the 28 bytes above)` | 32 |

The host accepts it if the time is within ±600 s of its clock, the MAC matches one of its paired devices, and the
nonce wasn't used in the last 25 minutes. Otherwise, or without a knock, it closes the connection without reading
anything else; failed internet tries count toward the per-address limit (10 per 10 minutes). The ClientHello follows
the knock as usual. From a local peer a knock is optional. The client sends one only to internet addresses, and only
to hosts with capability `KNOCK` (older hosts would reject it). The host refuses internet peers entirely while
mobile-data access is off on the PC.

### ClientHello (client → host), body = 102 bytes
| field | size |
|---|---|
| magic ASCII `DLNK` | 4 |
| version `u8` = 1 | 1 |
| client ephemeral P-256 public key, uncompressed `0x04‖X‖Y` | 65 |
| clientRandom | 32 |

### ServerHello (host → client), body = 231 bytes
| field | size |
|---|---|
| magic ASCII `DLNK` | 4 |
| version `u8` = 1 | 1 |
| host ephemeral P-256 public key `0x04‖X‖Y` | 65 |
| hostRandom | 32 |
| host **static** (identity) P-256 public key `0x04‖X‖Y` | 65 |
| signature: raw `r‖s` (32+32 bytes) | 64 |

`signature = ECDSA-P256-SHA256(hostStaticPriv, M)` where `M = ClientHelloBody ‖ ServerHelloBody[0..167)`
(i.e. everything before the signature). Java verifies with `SHA256withECDSA` after converting `r‖s` to DER.

If the host does not support the client's version it closes the socket.

### Host identity
`fingerprint = SHA256(hostStaticPub)` (65-byte uncompressed point) → 64 lowercase hex chars.
Short display form: first 6 bytes as `AB12-CD34-EF56`.
A paired client **pins** the fingerprint and aborts if it ever differs ("PC identity changed").
The client always verifies the signature.

### Key schedule (HKDF-SHA256)
```
Z      = ECDH(clientEph, hostEph)            32-byte big-endian X coordinate
TH     = SHA256(ClientHelloBody ‖ ServerHelloBody)        (all 102 + 231 bytes)
PRK    = HMAC(key=TH,  data=Z)
T1     = HMAC(key=PRK, data="desklink-v1-keys" ‖ 0x01)
T2     = HMAC(key=PRK, data=T1 ‖ "desklink-v1-keys" ‖ 0x02)
keyC2H = T1   (AES-256-GCM, client → host)
keyH2C = T2   (AES-256-GCM, host → client)
```
(Windows CNG note: `BCRYPT_KDF_RAW_SECRET` returns Z little-endian — reverse it.)

## 3. Encrypted records (everything after ServerHello, both directions)

```
u32 len          ciphertext length including the 16-byte GCM tag (17 ≤ len ≤ 16 MiB)
byte[len]        ciphertext ‖ tag
```
* nonce (12 bytes) = `00 00 00 00 ‖ u64 seq` ; `seq` starts at 0 for each direction and increments per record.
* AAD = the 4 bytes of `len`.
* plaintext = `u8 type ‖ payload`.
* Any decryption failure → close the connection.

## 4. Authentication / pairing

After the handshake the client sends **either** `AUTH` (already paired, starts a session), `STATUS_QUERY`
(already paired, just asks for status — never starts a session) **or** `PAIR_REQUEST`.
The host closes the connection if none arrives within 15 s.

### Status check (for the PC list on the phone)
client → `STATUS_QUERY`, host → `STATUS_RESULT`, then the host closes the connection.
The phone probes every paired PC (all known addresses) when the list is shown and every 30 s while visible,
and stores `lastSeenOnline` locally so offline PCs can show "Offline · last seen 2 h ago".

### Pairing (numeric comparison with commitment)
1. client → `PAIR_REQUEST` with `commit = SHA256(nonceC)` (nonceC = 32 random bytes).
2. host → `PAIR_CHALLENGE` with `nonceH` (32 random bytes) — or `PAIR_RESULT` with an error if pairing is closed.
3. client → `PAIR_REVEAL` with `nonceC`. Host checks the commitment.
4. Both compute the 6-digit code:
   `d = SHA256("desklink-v1-sas" ‖ TH ‖ nonceC ‖ nonceH)`, `code = (u32 from d[0..4)) mod 1 000 000`, shown as `123 456`.
   The phone shows the code; the PC shows "<device> wants to control this PC — code 123 456 — Allow / Deny".
5. host → `PAIR_RESULT`. On success the client stores `{hostId, hostName, fingerprint, deviceId, token, addresses}`
   and continues on the same connection with `AUTH`.

The host only accepts pairing while "pairing mode" is on (tray menu → *Pair a phone*, or automatically while no phone is paired),
and only from local peers: from the internet `PAIR_REQUEST` gets `PAIR_RESULT` `PAIRING_CLOSED`. So does one from the
host's own default gateway address (some routers pass connections from the internet on under it).

## 5. Messages

### Auth
| type | name | dir | payload |
|---|---|---|---|
| 0x01 | AUTH | C→H | `deviceId[16] token[32] str deviceName u16 clientVersion(=1)` then, optionally, `u8 flags` (bit0 SIDE: a side connection, see below; clients 2.17+, only for a backup. bit1 TAKEOVER: take the PC over from the device controlling it, see "Taking over" below; capability `TAKEOVER`) |
| 0x02 | PAIR_REQUEST | C→H | `commit[32] str deviceName str deviceModel` |
| 0x03 | PAIR_REVEAL | C→H | `nonceC[32]` |
| 0x04 | STATUS_QUERY | C→H | `deviceId[16] token[32]` |
| 0x84 | STATUS_RESULT | H→C | `u8 status(0 OK,1 UNKNOWN_DEVICE,2 BAD_TOKEN) u8 flags(bit0 IN_USE by another device, bit1 SECURE_DESKTOP locked/UAC, bit2 SERVICE_MODE) str hostName str activeDeviceName u32 uptimeSeconds` |
| 0x80 | AUTH_RESULT | H→C | `u8 status str message`; for `BUSY` (host 2.14+) then `u8 flags(bit0 TAKEOVER: an AUTH with flag TAKEOVER takes the PC over) str device` (the device controlling the PC) |
| 0x81 | PAIR_CHALLENGE | H→C | `nonceH[32]` |
| 0x82 | PAIR_RESULT | H→C | `u8 status` then, only if status==0: `deviceId[16] token[32] hostId[16] str hostName`; always last: `str message` |
| 0x83 | HOST_INFO | H→C | see below |

Status codes: `0 OK, 1 UNKNOWN_DEVICE, 2 BAD_TOKEN, 3 BUSY, 4 PAIRING_CLOSED, 5 DENIED, 6 RATE_LIMITED, 7 VERSION, 8 TIMEOUT`.

`HOST_INFO` (sent right after a successful `AUTH_RESULT`):
```
hostId[16] str hostName u32 capabilities
u8 monitorCount { u8 index i32 left i32 top i32 width i32 height u8 isPrimary str name }*
u8 addressCount { str address }*          // LAN IPv4, Tailscale 100.x, global IPv6, computer name, and the
                                          // router's public IPv4 ("a.b.c.d" or "a.b.c.d:port") while it forwards the port
u8 remoteFlags                            // only with capability KNOCK: what reaches the PC over mobile data
```
capabilities: `1 CTRL_ALT_DEL, 2 FILES, 4 CLIPBOARD, 8 SERVICE_MODE (lock screen / UAC visible), 16 KNOCK, 32 REL_MOUSE,
64 ALL_SCREENS` (monitor `0xFE` shows every screen at once), `128 AUDIO` (the PC's sound, see "Sound" below; host 2.7+),
`256 SCREENSHOT` (see "Screenshots" below; host 2.8+), `512 PASTE` (`PASTE` below; host 2.10+), `1024 SOUND_PAUSED`
(`STREAM_PAUSE` may keep the sound; host 2.12+), `2048 BACKUP` (side connections and backups, see "Backups" below;
host 2.12+), `4096 TAKEOVER` (`AUTH` flag TAKEOVER, see "Taking over" below; host 2.14+).

Taking over (host 2.14+): an `AUTH` with flag TAKEOVER from a device the PC knows isn't turned away with `BUSY` while
another device controls the PC: it becomes the remote session, and the other device's session ends with `BYE 2`
followed by the new device's name. Clients send the flag only when the user asked to take the PC over (a "Take over"
button), and keep sending it until a connection gets through; reconnecting by itself never takes the PC from anyone.
A host before 2.14 ignores the flag (and answers `BUSY` as before, without the flags and name after the message).

Side connections (host 2.12+): an `AUTH` with flag SIDE starts a connection for a phone's backup beside the remote
session. It doesn't replace the remote session of that phone, nor is it replaced by one; it isn't turned away with
`BUSY` while another phone controls the PC; it doesn't count as the PC being in use (`STATUS_RESULT`, the "Shared
with …" pill). A newer side connection of the same phone replaces the older one (`BYE 2`). On it the host takes only
`FILE_*`, `BACKUP_*`, `PING`/`PONG`, `CLIENT_LOG` and `BYE`; anything else is ignored (no input, clipboard, picture or
sound). A host before 2.12 ignores the flag and takes the connection as a remote session, so a client sends it only
where that does no harm: not while it has a remote session open to a PC without `BACKUP`.

remoteFlags: `1 IPV4` (the router forwards the port; the public address is in the list), `2 IPV6` (the router's IPv6
firewall lets connections through), `4 IPV6_MAYBE` (public IPv6, router can't say), `8 NO_UPNP` (no router answered, or
it refused), `16 SHARED_IPV4` (CGNAT: the router's own address isn't public), `64 CHECKING`, `128 OFF` (turned off on
the PC). Older clients stop reading after the addresses.

### Stream control
| type | name | dir | payload |
|---|---|---|---|
| 0x10 | STREAM_START | C→H | `u8 monitor(0xFF=primary, 0xFE=all screens) u16 maxWidth u16 maxHeight u8 maxFps u32 bitrateKbps(0=auto) u8 flags(bit0 clipboard sync, bit1 sound: only with capability AUDIO)` then, optionally, `u16 decoderMaxWidth u16 decoderMaxHeight` (the largest picture the client decodes; all-screens pictures stay within it) |
| 0x11 | STREAM_PAUSE | C→H | optionally `u8 flags` (bit0 KEEP_SOUND: only with capability `SOUND_PAUSED`) — app went to background: stop video, keep connection; with KEEP_SOUND the sound goes on (the phone locked, playing the PC's music) |
| 0x12 | STREAM_RESUME | C→H | — (host sends keyframe + cursor shape/state) |
| 0x13 | FRAME_ACK | C→H | `u32 frameId` (acks every frame ≤ id) |
| 0x14 | KEYFRAME_REQUEST | C→H | — |
| 0x15 | STREAM_CONFIG | C→H | `u16 maxWidth u16 maxHeight u8 maxFps u32 bitrateKbps` (0 = keep current) |
| 0x16 | SET_OPTIONS | C→H | `u8 flags` as in STREAM_START (bit0 clipboard sync, bit1 sound); every option at once, a bit left out turns it off |
| 0x17 | SELECT_MONITOR | C→H | `u8 index` (`0xFF` primary, `0xFE` all screens: only with capability `ALL_SCREENS`) |
| 0x18 | SCREENSHOT | C→H | — (only with capability `SCREENSHOT`; see "Screenshots" below) |
| 0x90 | VIDEO_FORMAT | H→C | `u8 codec(1=H.264) u16 width u16 height u8 monitor i32 desktopLeft i32 desktopTop i32 desktopWidth i32 desktopHeight` |
| 0x91 | VIDEO_FRAME | H→C | `u32 frameId u8 flags(bit0 keyframe) u64 timestampUs tail annexB` |
| 0x92 | CURSOR_SHAPE | H→C | `u32 shapeId u16 w u16 h u16 hotX u16 hotY tail rgba` (w·h·4 bytes, straight alpha, row-major) |
| 0x93 | CURSOR_STATE | H→C | `i32 x i32 y u8 visible u32 shapeId` |
| 0x94 | HOST_STATUS | H→C | `u8 flags str message` (bit0 SECURE_DESKTOP: lock screen/UAC can't be captured; bit1 NO_SIGNAL: capture failing, e.g. no screen is on). Sent again whenever the flags or the message change (host 2.6+; before, only the flags) |

Video rules
* H.264 Annex-B (`00 00 00 01` start codes), no B-frames. Every keyframe carries SPS+PPS+IDR in the same message.
* `VIDEO_FORMAT` precedes the first frame and every size change; the first frame after it is a keyframe.
* Flow control: the host keeps at most 3 un-acked frames in flight. The client sends `FRAME_ACK` as soon as a frame is
  received (before decoding). Static screens produce no frames — that is normal, liveness comes from PING/PONG.
* The cursor is **not** drawn into the video. The client draws it locally (shape from `CURSOR_SHAPE`, cached per session by id).
  `CURSOR_STATE` is sent when the shape or visibility changes, or when the cursor moved on the PC for reasons other than
  the client's input; the client adopts that position unless the user is currently touching.
* All input/cursor coordinates are **monitor-relative desktop pixels** (`0..desktopWidth-1`, `0..desktopHeight-1`),
  never encoded-frame pixels.
* All screens (`monitor` `0xFE` in `VIDEO_FORMAT`): the picture is the smallest rectangle around every screen, laid out
  as Windows arranges them, black where no screen is; the desktop rect is that rectangle and coordinates are relative
  to it. Each screen is as sharp as it would be alone (`maxWidth × maxHeight`), the whole picture at most 3840×2160 and
  within the client's decoder limit. If one picture of every screen can't be made, the host falls back to a smaller
  one, then to the primary screen; `VIDEO_FORMAT` says which.

### Sound (capability `AUDIO`, host 2.7+)
| type | name | dir | payload |
|---|---|---|---|
| 0x95 | AUDIO_FORMAT | H→C | `u8 codec(0 none, 1 AAC-LC) u32 sampleRate u8 channels tail config` (AAC: the AudioSpecificConfig, e.g. `11 90` for 48 kHz stereo) |
| 0x96 | AUDIO_DATA | H→C | `u64 timestampUs tail frame` (one raw AAC frame, 1024 samples per channel, no ADTS header) |

* The host sends the PC's sound while the client asked for it (flag bit1 in STREAM_START or SET_OPTIONS) and the
  stream isn't paused, or was paused with KEEP_SOUND (host 2.12+): what the default sound output plays (loopback),
  AAC-LC stereo at 128 kbps, 48 kHz (44.1 kHz when Windows won't convert to 48).
* `AUDIO_FORMAT` precedes the first frame, and comes again whenever the sound starts over: STREAM_START or RESUME,
  sound turned on, another default output on the PC. Codec 0 says the PC has no sound output right now (its only
  speakers were a monitor's that's off, say); the host keeps looking and sends a real format once there is one.
* After a second of quiet the host sends nothing until there is sound again, so timestamps jump over the quiet. They
  count samples, not wall time: the client plays frames as they come, with a small buffer of its own.
* On the wire sound goes before everything else, video before file data. When the link can't keep up, the host
  drops the oldest sound frames (about a second's worth is queued at most) rather than send them late.

### Screenshots (capability `SCREENSHOT`, host 2.8+)
| type | name | dir | payload |
|---|---|---|---|
| 0x18 | SCREENSHOT | C→H | — |
| 0x97 | SCREENSHOT_FAILED | H→C | `u8 reason(1 NOT_NOW, 2 FAILURE) str detail` |

* The host takes the picture its stream has before it's scaled for video: the screen shown at full size, the way it
  is on the desktop (all screens: the whole picture, black where no screen is), without the pointer.
* It sends it as a PNG, like a file from the host: `FILE_BEGIN` with mime `image/png` and kind `1` (screenshot), named
  after the PC's local time (`Screenshot 2026-11-11 143205.png`; on a Spanish Windows `Captura de pantalla …`), then
  `FILE_DATA` / `FILE_END`, with the usual `FILE_PROGRESS` / `FILE_DONE` from the client. The client keeps it with its
  pictures.
* `SCREENSHOT_FAILED` instead: `NOT_NOW` when there's no picture within 3 s (no stream, the stream starting over, the
  PC locked without the service, no screen on), `FAILURE` when the picture couldn't be read or made into a PNG. `detail`
  says why, in English (for logs).

### Input
| type | name | dir | payload |
|---|---|---|---|
| 0x20 | MOUSE_MOVE | C→H | `i32 x i32 y` |
| 0x21 | MOUSE_BUTTON | C→H | `u8 button(1 left 2 right 3 middle 4 back 5 forward) u8 down(1/0)` (at the last MOUSE_MOVE position) |
| 0x22 | MOUSE_WHEEL | C→H | `i16 dy i16 dx` (120 = one notch; dy>0 = wheel up / away from user; dx>0 = right) |
| 0x23 | KEY | C→H | `u16 windowsVirtualKey u8 down(1/0)` |
| 0x24 | TEXT | C→H | `tail utf8` typed via Unicode injection (`\n`→Enter, `\t`→Tab, `\b`→Backspace). Host 2.11+ treats it as `PASTE` when it has a line break inside, or words and a line break at the end (clients before 2.13 sent pastes this way); a single word and its line break is still typed |
| 0x25 | RELEASE_ALL | C→H | — releases every key/button the client holds |
| 0x26 | ACTION | C→H | `u8 action` 1 CTRL_ALT_DEL, 2 LOCK_PC, 3 TASK_MANAGER |
| 0x27 | MOUSE_REL | C→H | `i16 dx i16 dy` mouse counts, like a real mouse (games that read the mouse directly, e.g. a 3D camera, turn by them; a visible pointer moves by them with Windows' pointer speed). Only to hosts with capability `REL_MOUSE` |
| 0x28 | PASTE | C→H | `tail utf8` (≤ 1 MiB) text the client's keyboard pasted, pasted at the PC's caret. With clipboard sync on, the host puts it on its clipboard (and doesn't send it back) and presses Ctrl+V once it's there; otherwise it types it, each line break as Shift+Enter. Either way it keeps its place among the input around it. Only to hosts with capability `PASTE` |

* While Ctrl/Alt/Win is held (KEY down sent), the client sends letters/digits as `KEY` (VK `0x41..0x5A`, `0x30..0x39`) instead of `TEXT`, so shortcuts work.
* Before text put in at once (a `PASTE`, or `TEXT` of more than one character) that follows a right click, host 2.11+
  closes that click's menu. A `PASTE` within 0.5 s of another is typed, so the clipboard keeps the first one's text.
* Pasted text doesn't go as `TEXT`: a line break in it would be Enter, which sends the message in a chat. To a host
  without `PASTE` the client sends it as `TEXT` line by line, with Shift+Enter (`KEY` 10 down, 0D down and up, 10 up)
  between the lines.
* The host releases everything the client still holds when the session ends.
* Useful VKs: BACK 08, TAB 09, RETURN 0D, SHIFT 10, CONTROL 11, MENU(Alt) 12, ESCAPE 1B, SPACE 20, PRIOR 21, NEXT 22,
  END 23, HOME 24, LEFT 25, UP 26, RIGHT 27, DOWN 28, SNAPSHOT 2C, INSERT 2D, DELETE 2E, LWIN 5B, APPS 5D, F1..F12 70..7B.

### Clipboard
| 0x30 | CLIPBOARD | C↔H | `tail utf8` (≤ 1 MiB). The host sends it, and takes it, only while clipboard sync is on. |
|---|---|---|---|

The host sends its clipboard when STREAM_START (or SET_OPTIONS turning sync on) arrives, and then whenever it changes;
it skips text equal to what the client last sent. A client holding a newer copy of its own sends CLIPBOARD *before*
STREAM_START: the host applies it first, so it does not send its older clipboard back.

A clipboard the user sends by hand (the client's *Send clipboard*, 2.16) is a CLIPBOARD like any other. With the sync
off the client sends SET_OPTIONS with the sync on, the CLIPBOARD, and SET_OPTIONS with the sync off again: the host
takes that one clipboard. Turning the sync on may make the host send its own clipboard; a client whose sync is off
drops it, as it drops any CLIPBOARD from the host.

### Files (either direction; client-created ids are odd, host-created ids are even)
| type | name | dir | payload |
|---|---|---|---|
| 0x40 | FILE_BEGIN | ↔ | `u32 id u64 size str name str mime` then, only when not 0, `u8 kind`: from the host 1 (a screenshot that was asked for; older clients stop reading after `mime`), from the client 2 (BACKUP, only with capability `BACKUP`), followed by `str folder u64 modifiedMs u64 offset` (see "Backups") |
| 0x41 | FILE_DATA | ↔ | `u32 id tail bytes` (≤ 256 KiB per message) |
| 0x42 | FILE_END | ↔ | `u32 id` |
| 0x43 | FILE_CANCEL | ↔ | `u32 id` (sender aborts, or receiver rejects) |
| 0x44 | FILE_PROGRESS | ↔ | `u32 id u64 bytesReceived` (receiver → sender, at least every 1 MiB; sender keeps ≤ 4 MiB un-acked) |
| 0x45 | FILE_DONE | ↔ | `u32 id u8 status(0 ok 1 error 2 cancelled) str info` (receiver → sender; host puts the saved path in info) |
| 0x46 | FILE_REQUEST | C→H | — host opens a Windows "pick files" dialog on the PC desktop and sends the chosen files |
| 0x47 | FILE_REQUEST_NONE | H→C | — the dialog was cancelled |
| 0x48 | BACKUP_CHECK | C→H | `u32 req u16 n` then n × `str folder str name u64 size` (n ≤ 200; capability `BACKUP`) |
| 0x49 | BACKUP_STATE | H→C | `u32 req u16 n` then n × `u64 have`: `size` the PC has that file, less: a part it can go on from, 0: nothing |
| 0x4A | BACKUP_END | C→H | `u32 files u64 bytes u32 failed` — the backup is over (files and bytes sent this time, files left out) |

Sound and video always have priority over file data on the wire.

### Backups (capability `BACKUP`, host 2.12+; clients 2.17+, on a side connection)
* A backup file goes to `<Pictures>\DeskLink backup\<the phone's name at pairing>\<folder>\<name>`: `folder` is where it
  is on the phone, `/` between the parts (`DCIM/Camera`), each part made safe for Windows. A path longer than 240
  characters loses the phone's outer folders first, then the end of the name (not its extension). When Windows has
  moved Pictures into OneDrive, it's `<the user's folder>\Pictures` instead. Tests (`--data`): `<data>\backup`.
* The file gets `modifiedMs` (unix ms; 0 = not known) as its created and modified dates.
* `BACKUP_CHECK`: a file the PC has is one there under its name, or one of the `name (2).ext` that another file of the
  same name got, with the same size. Else the length of its part, if there is one, or 0.
* While a backup file comes, it's a hidden part next to where it goes (`.dl-<hash of name and size>.part`). The part
  stays when the connection drops or the client cancels the file; `FILE_BEGIN`'s `offset` is where its data starts,
  and must be the part's length (else the part is dropped and the file fails: the client asks again). `FILE_PROGRESS`
  counts from the file's start, the offset included. A part as long as the file, or longer, is dropped at the check.
* No notice per backup file on the PC. After `BACKUP_END` with `files` > 0 the PC shows one notice ("Backup from
  <phone>: N photos and videos saved"), which opens the phone's folder.

### Housekeeping
| type | name | dir | payload |
|---|---|---|---|
| 0x50 | PING | ↔ | `u64 t` |
| 0x51 | PONG | ↔ | `u64 t` (echo) |
| 0x52 | NOTICE | H→C | `u8 level(0 info 1 warn 2 error) str text` |
| 0x53 | CLIENT_LOG | C→H | `tail utf8` one line for the host's log, in English: what the client's video decoder did (which one started, which failed or gave no picture). Host 2.9+ writes it as `session <name>: phone: <line>` (at most 400 bytes, 30 lines a minute); older hosts ignore it |
| 0x5F | BYE | ↔ | `u8 reason str message` — 0 normal, 1 stopped on the PC, 2 replaced by a newer connection, 3 host exiting, 4 protocol/auth error, 5 timeout; from the host, for 2 when another device took the PC over (host 2.14+), then `str device` (that device) |

Liveness
* Client sends PING every 1 s; host answers PONG immediately. Host sends PING every 2 s; client answers PONG.
* Client: nothing received for 2.5 s → "weak connection" indicator; for 5 s → connection lost → close and auto-reconnect.
* Host: nothing received for 10 s → end the session.
* A device that reconnects while its old session still exists replaces it (old one gets `BYE 2`).
  A *different* device gets `AUTH_RESULT BUSY` unless the active session has been silent for > 5 s, or its `AUTH` has
  the TAKEOVER flag (host 2.14+: the active session gets `BYE 2` and the new device's name).
