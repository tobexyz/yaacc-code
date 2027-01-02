# Design (sketch): Cast receivers as targets

Status 2027-01-01: a sketch to size the work and to show what is possible; it follows the FCast layers (`.claude/specs/2026-11-17-issue327-fcast/design.md`) and is not to be built before the owner answers `decisions.md`. Class names are proposals. Facts: `notes.md`.

## Layers
```
Receiver list (UpnpClient) <- CastReceivers <- CastDirectory <- CastNsd (_googlecast._tcp) + manual list (settings)
        |
        v select / play
PlayerService -> CastPlayer (Player, like FCastPlayer) -> CastSession (state, requests) -> CastConnection (TLS socket, framing)
UI: CastRowBinder, CastSettingsSheet (like FCastRowBinder / FCastSettingsSheet)
```

### 1. Protocol layer `de.yaacc.cast.protocol` (pure Java, JVM-testable)
- `CastMessage` (the seven protobuf fields) and `CastMessageCodec`: encode and decode by hand (varints, length-delimited fields), 4-byte big-endian frame length. Limits (security, tested): a frame over 64 KiB (Cast chunks large messages; YAACC never needs them) or of length 0 ends the connection; unknown fields are skipped; strings from the device are cut and stripped of control characters before they reach the log or a view.
- `CastNamespaces` (the five used), JSON message builders/parsers on the platform `org.json`: `CONNECT`, `PING/PONG`, `GET_STATUS`, `LAUNCH`, `LOAD`, `PLAY`, `PAUSE`, `SEEK`, `STOP`, `SET_VOLUME`, `MEDIA_STATUS`, `RECEIVER_STATUS`, `LOAD_FAILED`, `INVALID_REQUEST`, `CLOSE`.
- `CastConnection`: one TLS socket per device in use (connect timeout 5 s, TCP no delay), one reader thread, a bounded write queue with one writer (a slow device must not block the UI or the player), the heartbeat (answer every `PING` at once, send a `PING` after 5 s of silence, give up after about 10 s; to verify against a real device), one reconnect with the last transport.
- TLS: `SSLContext` with a trust manager that accepts the device certificate (every Cast receiver is self-signed and rotates it within days, so a normal trust store or pinning cannot work). This is the same trust model the rest of YAACC states ("use YAACC in a network you trust"), and the device authentication that would bind the session to the certificate is not verified in phase 1 (`decisions.md` D3). The challenge is still sent: some receivers answer only after it, and OpenChromecast's sender does the same.

### 2. Session `CastSession`
Owns one connection and the device's state **as the device reports it** (`RECEIVER_STATUS`: running application, transport id, volume; `MEDIA_STATUS`: `mediaSessionId`, player state, position with the time it was received, duration, supported commands). Request ids are counted by the session and answered requests are matched; unanswered ones time out (5 s). Commands: `launch()` (Default Media Receiver `CC1AD845`, reuse a running one), `load(url, contentType, metadata)`, `play`, `pause`, `seek`, `stop`, `setVolume`, `setMuted`. The position is extrapolated from the last status while `PLAYING`, as for FCast. A `LOAD_FAILED` or `INVALID_REQUEST` becomes a visible failure of the item and ends with the next item (the error text is cut and shown, not trusted).

### 3. Discovery and directory `de.yaacc.cast.discovery`
- `CastNsd` on `NsdManager.discoverServices("_googlecast._tcp")`: the resolve queue, retry and address filter of `SnapcastNsd` (neutral, reused as FCast decided in D15); `CastServiceTxt` reads `id`, `fn`, `md`, `ca`, `ic`, `st` with sane defaults (no field is required except `id` or the address).
- `CastDirectory` keyed by the device id `id` (the address may change); manual entries by address (port 8009) in the settings, like FCast; the last selection is remembered.
- Google devices that are not media targets (a Google Home *display*, a group leader that is currently a speaker group, devices with `st` meaning not set up) are shown with what they are and a "may not play" hint rather than hidden (Q4).

### 4. Device model and player
- `CastReceiverDevice` in the receiver list like `FCastReceiverDevice`; the card shows the name, the model (`md`), the state (connecting, ready, playing, off line).
- `CastPlayer extends AbstractPlayer`: YAACC keeps the queue and sends one `LOAD` per item (as for FCast phase 1; the Cast queue messages are not used, OpenChromecast says they are untested, and a YAACC queue also works for devices that do not have them). `contentType` is taken from the item (the UPnP protocol info or the local MIME type); music carries `metadataType` 3 (title, artist, album name) and `images` with the cover URL, pictures `LOAD` with an `image/*` type (to verify on real devices). **Position end** is taken from `MEDIA_STATUS` going `IDLE` with `idleReason` `FINISHED`, which advances the queue; `CANCELLED`/`INTERRUPTED`/`ERROR` do not. Volume: device volume through `SET_VOLUME` on the receiver namespace, mute as its own flag.
- URLs: the item's URL from a UPnP server is passed on as it is; an own-device item uses the YAACC content server (`http://<phone>:<port>/...`), which already serves `Range` requests. Whether CORS headers must be added for devices is Q3.

### 5. UI and settings
- A switch **Cast support** (tri-state like the other protocols: on by default; when on the receiver list shows Cast devices; switch on the first page only if the owner wants it, in the list of the protocols otherwise), a page in the new settings sub pages (#377) with the manual list, a discovery report button (like FCast/Sendspin), and **Clear remembered devices**.
- Strings in seven languages (no Google logo, no Cast icon; plain product name with the disclaimer in the About text).

## Security rules
- The device is untrusted: every field read from it is length-limited, stripped of control characters and never used as a path, command or log format string. Unknown message types are ignored.
- The connection is opened only to an address the user chose (discovery result or typed in), over the local network address ranges YAACC already allows for FCast; no redirects, no proxy.
- TLS without certificate checking is stated in the settings text and the docs; no credential is ever sent (the protocol has none), so the exposure is that a host on the LAN could pretend to be a device and receive the URLs of what the user plays (the same as for every YAACC protocol).
- Nothing in YAACC listens on a new port.

## Test strategy
- JVM tests with a `FakeCastReceiver` (a `SSLServerSocket` with a test keystore resource, because Java has no public API to create a certificate; the tests bind port 0): codec round trips and malformed frames, handshake, heartbeat, launch and load, status handling, failures, limits, discovery TXT parsing. Mutation checks as in the other groups.
- A rig: OpenChromecast's desktop build with `--player none` in a Docker image (`tools/cast-rig/`, built from the tagged source; crates.io is reachable, the sandbox could not run it without a device, this is for the owner's notebook) and a Python probe sender on pychromecast to compare messages with what YAACC sends.
- Final gate: a real Chromecast (or Google TV) and OpenChromecast on Android, owner.

## Risks
- **Real-device behaviour is the big unknown** (codecs, CORS, plain http, heartbeat timing, firmware that changes what it accepts from third-party senders). Mitigation: Group 1 of `tasks.md` is a spike with a device before any UI.
- Google can change what the Default Media Receiver accepts; nothing in the protocol is a contract for third-party senders. The feature has to say so in the docs.
- Trademarks: "Chromecast" and "Google Cast" belong to Google; naming and disclaimer as for FCast (Q5).
- Maintenance: a small single-maintainer receiver project (OpenChromecast) is not a reason for YAACC to depend on it; YAACC would only speak the protocol.
