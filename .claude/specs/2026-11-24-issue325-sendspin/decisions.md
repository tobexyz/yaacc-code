# Decisions: Sendspin support (#325)

Entries marked **CONFIRM** are recommendations the owner has not decided yet; the matching group does not start before they are confirmed. Newest decision wins; a superseded entry says so.

## 2026-11-24 - Owner's answers to the questions of the first spec round (owner)
- **Package and class names: `de.yaacc.sendspin.*` and `Sendspin*` are fine.** The Snapcast package `de.yaacc.multiroom` may be renamed to `snapcast` later, once Sendspin works (a separate cleanup, not part of #325).
- **A Docker rig is needed** (the owner has none): `tools/sendspin-rig/`, task 1.4. The owner has a **Kodi device**; whether Kodi can act as a Sendspin player or server is not known and is checked at task 1.4 (nothing is assumed).
- **Proof of concept first, then the real implementation, is fine.** The owner cannot test for the next hours: **if the tests of the session look good, go ahead** with the next steps. Audio listening (task 4.6, Q3) stays the owner's; everything that a JVM test and the reference player can show is done without him. The session records what was and was not verified.
- The recommended defaults of the CONFIRM entries below are used while the owner is away (library, WebSocket in-house, key storage, pairing scope, discovery default). They stay open for veto and are easy to change before release.

## 2026-11-24 - Crypto inventory result (task 1.2, checked against developer.android.com)
Android reference pages: `KeyAgreement`/`KeyPairGenerator` algorithm `XDH` (X25519) is **API 33+**; `Cipher` `ChaCha20/Poly1305/NoPadding` is **API 28+**; `AES/GCM/NoPadding` is available on API 27 (and earlier). So at minSdk 27 a library is needed for X25519 in every case and for ChaCha20-Poly1305 on API 27. SHA-256 and HMAC-SHA256 are platform. Library: Bouncy Castle `bcprov-jdk18on` **1.87** (published 2026-11-11, so older than 7 days on 2026-11-24; SHA-1 `3cf2bbc1280a743fd3d4d7d556883c13e5d28be5`, 7.3 MB jar, multi-release, BC licence), used only through the lightweight API (`org.bouncycastle.math.ec.rfc7748.X25519`, `org.bouncycastle.crypto.modes.ChaCha20Poly1305`), never as a JCA provider. The project does not minify (`docs/adr/0001`), so the debug and release APK grow by roughly the compressed jar (about 5 to 6 MB; measured when the dependency is added). Tink was not measured; BC is the recommendation.

## 2026-11-24 - Reference implementation found (task 1.4)
`sendspin` 9.1.0 on PyPI (command line player and server, Apache-2.0, repository `Sendspin-Protocol/sendspin`) on top of `aiosendspin` 10.2.2 (Apache-2.0; uses `noiseprotocol`, `cpace`, `cryptography`, `zeroconf`). `sendspin daemon --unpaired-access true --audio-device null` runs a headless player (listens on 8928, path `/sendspin`, advertises `_sendspin._tcp`) in the sandbox without audio hardware (PortAudio plus the ALSA null device); `sendspin serve` is a reference server. The player prints its identity; behavior is compared, no code is copied.

## 2026-11-24 - Proof of concept result so far (Q1 to Q5; the owner's listening is open)
- **Q1 Crypto: yes.** Noise `KKpsk2` in plain Java with Bouncy Castle's lightweight `X25519` and `ChaCha20Poly1305` and the platform's AES-GCM: byte-identical to an independent implementation for both suites, accepted by the reference player. Cost: a 7.3 MB jar, no minification (`docs/adr/0001`); not measured in an APK.
- **Q2 Transport: an in-house WebSocket is enough** (RFC 6455 subset, both sides, 19 tests including every violation); no library was needed.
- **Q3 Server sync: works as far as a machine can tell, not heard.** The reference player's own measure converges to 0 ms within 25 s and stays within +-3 ms for 40 s of streaming, with a seek, a pause and a resume; no underrun. The first 25 s start at -60 to -130 ms, corrected at the player's speed cap, which is what the specification prescribes; a real listening test of the first seconds is the owner's (task 4.6).
- **Q4 Fit: yes with the FCast and Snapcast pattern**; the touched places are listed in `tasks.md`. One design point found: the tap's sample rate must be known when the ExoPlayer is created, so the hub keeps a connection per known player.
- **Q5 Interop: one reference player so far** (`sendspin` 9.1.0). Verified: unpaired with operator approval; a player with unpaired access off is recognized and shown as needing pairing. **Not verified:** the Pairing PSK (the reference daemon shows no token), Music Assistant, ESPHome, the owner's Kodi device.
- **Rig finding:** PortAudio can not open the ALSA `null` device by name; the rig uses a PulseAudio null sink (also real-time clocked). The Docker image was never built.
- **Discovery default (decided in the build, open for the owner's veto):** the main switch *Use Sendspin players* is **off by default** (the app part is untested on a device); the search switch *Find Sendspin players* is **on by default** but acts only while the main switch is on, so nothing is sent by default. Nothing is played to a found player before the operator plays to it.

## 2026-11-24 - Test with a Kodi addon: it speaks the legacy protocol (owner's test)
- The owner's test: the rig player is found by YAACC and plays; a Sendspin addon for Kodi (user agent `kodi-sendspin`) does not work with YAACC because it waits for a server that advertises `_sendspin-server._tcp` (client-initiated mode), which YAACC does not (no advertisement, no listening socket: task 11.4, now K13).
- **Found in the same test**: the addon does connect to the reference server (`sendspin serve`, which advertises `_sendspin-server._tcp`), and the server logs `Refused unencrypted legacy connection from 192.168.0.4 (transition mode is off)`. The reference library calls that the *transition mode* (`--allow-unencrypted`, "accept older players that don't support encryption", not part of the specification). So the addon speaks the **older, unencrypted** protocol. YAACC implements the encrypted protocol of the specification only; advertising and listening would not make the addon work with YAACC. (The addon's own source was not read; the conclusion is from the reference server's log and wording.)
- Not done and not recommended without the owner's word: a legacy, unencrypted mode in YAACC (it is not defined in the pinned specification, would need the older protocol's text, and weakens what the protocol requires). Cheaper first steps: test the addon against the reference server with `RIG_SERVER_ARGS=--allow-unencrypted ./run-local.sh server`; ask the addon's authors for the encrypted protocol.
- QR code (owner's request): scanning a pairing token is added as K12 (open).

## 2026-11-24 - Owner's decision: legacy unencrypted mode and the advertisement are built, both opt-in and off by default
- Reversal of the previous entry's "not recommended without the owner's word": the owner asked for both. The addon's source (its README and client code) was read afterwards: it is a client-initiated, unencrypted ("transition mode") player that waits for a server advertising `_sendspin-server._tcp`; both parts are needed.
- **Settings**: `settings_sendspin_legacy` (*Allow players without encryption*) and `settings_sendspin_advertise` (*Let players find this phone*), both **off by default**, both depend on the main switch; their summaries state the risk (unauthenticated, readable, can be impersonated).
- **Design**: the first message decides (see `docs/tech.md`); a legacy session is held silent until approval (it has no activation message); the listener and the announcement run only while a receivers page is visible (gate pattern); local-network addresses only, 8 connections, no Origin; inbound players are never dialed; the same listener also accepts spec-compliant client-initiated clients (K13 done).
- **Not verified**: the real addon (running its harness was denied in the session) and a phone. The wire details come from the addon's code and the reference library; the legacy part of the spec is not pinned (`2cfe197` does not contain it).
- QR code pairing (K12): the owner said it can be decided later; it stays open.

## 2026-11-24 - Controller: owner's decisions and the open list
- **Connection**: YAACC connects out (client-initiated mode), no listening socket. **UI**: a card in the receiver list (the owner chose it over an own screen and a media notification; the card controls a server's group and is not a place to play to).
- **Added at the owner's request**: the mDNS search of servers (`_sendspin-server._tcp`) and the artwork (over the artwork role, not by fetching `artwork_url`: no HTTP to an address a server names).
- **Open list (owner)**: pairing as a client (K8) is an open task; the **security review of the client side is postponed** until there are more results (K10). Until then the client side, its artwork decoding and its discovery are not reviewed.
- **Default (open for the owner's veto)**: *Allow unpaired servers* is on by default for the controller (the user names or sees the server, the roles give it no audio or files); *Find Sendspin servers* is on by default but only while the controller is on, which is off by default.
- **Deviation from the specification**: group ids are accepted as opaque text (the reference server sends a UUID).

## 2026-11-24 - Use cases written down (`usecases.md`, owner's request); a deviation found
- Linking is a server concept: YAACC can link players only as the server; the phone as a player is a separate feature; the controller role controls its own group and cannot link arbitrary players. See `usecases.md`.
- **Deviation from the specification found while writing it:** the hub declares `'playback'` when an approved or paired player says hello, not when something plays. With another server on the network (Music Assistant) YAACC could take a player by connecting. Recommended fix and its place in the order of work: `usecases.md`, open points 1 and 2. **Fixed the same day** (agreed by the owner, with the order of work in `usecases.md`): the connection idles with the player role and no activity; `'playback'` is declared by `startPlayback()` and dropped by `stopPlayback()`; a play request before the first activation makes that activation declare it. Rig test with two servers on the reference player. Further owner decisions: the phone as a **full player** is wanted (P1 to P4); groups use **one common format** for all members; whether groups survive a restart is explained and still to be answered (recommendation: not in the first version).

## 2026-11-24 - Pairing PSK built; Q5 answered for the reference player (recommended defaults)
- **Pairing scope as recommended:** the Pairing PSK flow and operator-approved unpaired access; code-based pairing stays open (Group 11). The documentation says so and does not claim conformance.
- **Verified against the reference player (`sendspin` 9.1.0):** with unpaired access off and a Pairing PSK in its settings dir, the server paired it from a token, re-handshook to the long-term PSK, played, and the second connection needed no token. The token was built by an independent encoder (Python) and also matches the spec's reference vector. **Not verified:** a real device, Music Assistant, ESPHome, a token shown by a real player (the reference daemon has no command to show it; the PSK was injected for the test).
- **A held token means "pair now":** the server references the Pairing PSK whenever a token is stored for the player, so pasting a token also re-pairs a player that forgot the server. The token is deleted when the pairing succeeds (the player keeps its Pairing PSK, so the operator may paste it again).
- **Keys:** the long-term PSKs and tokens are in app-private preferences like the identity key; Keystore wrapping (3.5) remains open for the owner's review.

## 2026-11-09 - Server and client, MusicCast-like linking (owner)
**Decision**: YAACC implements both roles. Linking follows the MusicCast pattern: the server leads, members follow, "Play on" a member plays on its group.
**Rationale**: owner's request.

## 2026-11-24 - Issue #325 and a proof of concept first (owner's issue, recommended staging)
**Decision**: the issue is titled a PoC and asks whether support is possible. The work starts with stage P (`tasks.md`, Groups 1 to 5: a JVM crypto and transport spike, then one player played to unpaired with approval, then the Pairing PSK) and ends with a go / reduce / stop decision by the owner. Phases 2 to 4 of the earlier plan stay as the roadmap behind that gate.
**Rationale**: encrypted handshake and sync are the two unknowns; the server role gives the value first and needs no listening socket; the audio engine for the player role already exists but its target is tighter.
**Supersedes**: "Staging with gates" of 2026-11-09 (same idea, now with a PoC in front and the issue number).

## 2026-11-24 - Shared parts are answered by existing code (supersedes "Shared parts with the Snapcast spec")
**Decision**: no new receiver seam, no new capture sink, no shared NSD base for the PoC. Sendspin follows the FCast and Snapcast pattern (synthetic `Device`, own `Player`, own row code), reuses the PCM tap of `de.yaacc.multiroom.feed` and writes a third NSD class of the same shape. The places it touches are listed by task 1.3.
**Rationale**: the code exists and is reviewed; a seam is worth its cost only when a further protocol is added (`2026-11-10-open-device-model/notes.md`).

## 2026-11-24 - Operator approval by choosing the player (recommended, part of the PoC)
**Decision**: the server treats "Play on" a Sendspin player as the implied approval the spec allows ("an operator action that clearly means to use the client"), persists the approval per `client_id`, shows a list in which it can be revoked, and discards it on a pairing. A player that has not been approved is never given `'playback'` or roles. The row always says whether a player is paired, approved, or neither.
**Rationale**: spec section *Unpaired Access*; matches how the other receivers are used (you pick one and it plays).

## DECIDED 2026-11-24 - Package and class names (replaces "Neutral names")
**Recommendation**: `de.yaacc.sendspin.{session,secure,hub,speaker,discovery}` and `Sendspin*` class names, like `de.yaacc.fcast`, `de.yaacc.yxc`, `de.yaacc.openhome`.
**Context**: the draft of 2026-11-09 chose neutral names (`de.yaacc.multiroom.*`) out of trademark caution. `multiroom` now holds the Snapcast code, and the trademark rules (spec `TRADEMARKS.md`) allow the protocol name in docs and source as a factual statement; what is not allowed is using it as YAACC's own product name or a logo. UI text says "Sendspin players" descriptively with a not-affiliated notice, as for FCast and Snapcast (the owner's earlier "logo" decision: text name only, no logo).
**Decided by the owner on 2026-11-24: protocol names.**

## CONFIRM - Cryptography library
**Context**: Noise `KKpsk2` needs X25519, ChaCha20-Poly1305 or AES-GCM, SHA-256 and HMAC; the Pairing PSK flow needs HMAC and SHA-256/512; the code-based methods (Phase 4) need CPace (X25519, SHA-512). On API 27 the platform has AES-GCM, SHA-2 and HMAC; X25519 is believed to arrive around API 33 and ChaCha20-Poly1305 at API 28 (task 1.2 verifies this on a device or from the platform sources).
**Recommendation**: use a library only for what the platform lacks, through its **lightweight API, never as a JCA provider**: Bouncy Castle (`org.bouncycastle:bcprov-jdk18on`, exact pin, at least 7 days old) for `X25519` and `ChaCha20Poly1305`; AES-GCM, SHA-256 and HMAC from the platform. The Noise state machine is ours, verified against the published Noise test vectors and against the reference player on the rig. Alternative to measure in 1.2: Tink's subtle classes (pure Java, X25519 and ChaCha20-Poly1305). A small Noise library is rejected for now (age and maintenance unknown).
**Consequence**: a few MB more in the unshrunk APK (the project does not minify, `docs/adr/0001`); task 1.2 measures it.

## CONFIRM - WebSocket implementation
**Recommendation**: a small in-house RFC 6455 subset (client side for the PoC, server side for the player role): text and binary frames, ping/pong, close, masking, fragmentation (Group 6), size caps, timeouts, with its own tests. Alternative: a library (`Java-WebSocket`; one more dependency to review, API 27 behavior to check). httpcore5 is in the project but has no WebSocket.
**Rationale**: we need little of it and control limits and timeouts; the cost is code that needs the security review.

## CONFIRM - Pairing scope
**Recommendation**: the PoC and the first release implement the **Pairing PSK** (token paste on the server side, token shown on the player side) and operator-approved **unpaired access**; the code-based methods (dynamic and static pairing codes with CPace) are Phase 4. The spec says servers MUST implement all three, so the documentation says "implements the protocol except code-based pairing", without claiming conformance.
**Rationale**: CPace has no standard Java implementation and is the riskiest crypto piece; the Pairing PSK is mandatory for every client, so every player can be paired with it.

## CONFIRM - Unpaired access default on the phone (player role, Phase 3)
**Recommendation**: **off**. A server must be paired with the token the phone displays. A setting "Allow unpaired servers (less secure)" with a warning.
**Rationale**: an enabled-by-default listener that accepts anyone on the LAN is a bad default; the spec leaves the default to the implementer.

## CONFIRM - Key storage
**Recommendation**: the identity key pair and the long-term PSKs live in the app's private storage, wrapped by an Android Keystore AES-GCM key (the Keystore has no X25519 on API 27); backup excluded; removed by "forget all pairings".
**Rationale**: no extra dependency; protects offline copies of app data.

## CONFIRM - Discovery default
**Recommendation**: discovery of Sendspin players **on by default**, as the owner chose for Snapcast and FCast (2026-11-14), because nothing is played to a discovered player before the operator chooses it; a switch turns it off; the discovery report shows what was seen.
**Decide**: on, or off (as the phone's player listener, which stays off).

## CONFIRM - Which players the owner has (task 1.4)
**Question**: which Sendspin players and servers can the owner test with (a real player such as an ESPHome device, a Music Assistant installation, a Raspberry Pi or PC running the reference command line player), and does the owner accept a Docker rig like those of Snapcast and FCast for the reference player? The PoC's evidence (Q3 and Q5) depends on at least one real or reference player that accepts unpaired access or can show a pairing token.

## 2026-11-24 - Owner's idea: choose the roles of the phone as a client (open)
- The owner asked to record an option to change the roles of the YAACC device when it is a Sendspin client, so that it can act as a speaker, a cover display or a light. Recorded as P5 (`usecases.md`) and task 11.5; **not started**: it builds on the phone as a player (P1 to P4), and the visualizer role is outside the pinned notes (`requirements.md` lists it as a non-goal of the first version). The controller role of the phone (a card for another server) is already there and is not part of this choice.

## 2026-11-26 - QR code for the pairing token (K12), decided by the owner
- Library: ZXing (Apache-2.0, free software, no Google services; fits the F-Droid release). `com.google.zxing:core` draws and decodes the code; step 2 uses `com.journeyapps:zxing-android-embedded` for the camera preview.
- Step 1 (no permission): the token screen of the phone's own card (gear, Pairing token) has a button that shows the token as a QR code; the code carries the token verbatim (no URI scheme, as the Sendspin specification says). The token screen blocks screenshots (`FLAG_SECURE`), because the code and the text are a secret.
- Step 2: a Scan QR code button in the entry dialog of a player's token; the camera permission is requested only when it is tapped and the camera is declared `required=false`. The scanned text goes through the same check as a pasted one (the key must be the id of the player of the card).
- Only the token of the phone as a player gets a QR code; the token that the app shows as a client of a server (Music Assistant) is typed into that server, which has no scanner.

## 2026-11-26 - The phone as a member of a group (owner's request: peer to peer)
- Owner: with two phones, "I share the QR code with the other device and then both play in sync"; so the phone's own player is a valid member of a group (it was left out of the link sheet and the loopback address was refused).
- The hub of the phone dials its own player over the loopback address (`127.0.0.1:<port of the player>`, `SendspinHub.selfEndpoint()`); the id of the member in a group is the id of the card of this phone (`sendspin-self:phone`); the loopback endpoint is never listed as a card of its own. ~~The card of this phone leads nothing (`link` with it as leader is refused).~~ **Changed 2026-11-29 (owner):** the card of this phone is a play target and can lead a group (branch `feat/sendspin-self-target`): it carries the loopback endpoint of its player, the connection to it has the id of the card in the group rules (`SendspinHub.receiverIdOf`), the hub keeps a quiet connection to it while both switches are on, the picker offers it, `link` accepts it as leader, and its row is the row of a player (the gear keeps the sheet of the phone's player; the volume is the phone's own, or the group's when it leads).
- The player accepts the loopback address (the filter keeps the other addresses of the phone refused) and treats a connection over it as the app itself: it admits it as unpaired whatever the player's setting for unpaired servers says, so no pairing with itself is needed. **Open (K10, postponed security review):** another app on the same phone can also connect to the loopback port and play on the player; the impact is audio on this phone only, and the player only runs while the owner switched it on.
- The connection to the own player is made when the link sheet opens (`connectionById(self, true)`), because `link` needs the hello; a message "not known yet" means it was not ready.

## 2026-11-26 - Cards per phone, controller role of the server, remote linking (owner's answers)
- Agreed: one card per YAACC phone (K14); the controller role of the YAACC server (K15); groups easier to read (K17).
- Remote linking (MusicCast-like) is **not part of the protocol**, so it is only a future enhancement to be discussed (K16); nothing is decided.
- Why a group is invisible on another phone: groups exist only in the app that plays (the hub); the protocol has no group object that a second app can read. K15 can show the group read-only.

## 2026-11-27 - Stay as close to the standard as possible (owner)
- The cards of a YAACC phone's player and server are joined by the `yaacc` TXT key only (K14); no join by Sendspin id, address or user choice for third-party devices. Other implementations ignore an unknown TXT key, so it breaks nothing.
- Rule for later work: prefer what the protocol says; a YAACC-specific addition (the `yaacc` TXT key, the loopback connection of the app's own hub to its own player) is listed in the docs as such and kept as small as possible. Remote linking (K16) stays undecided for this reason.

## 2026-11-27 - No Keystore wrapping of the keys (owner)
- The identity keys and the long-term PSKs stay in the app's private preferences (backup excluded, `allowBackup="false"`, data extraction rules). Task 3.5 is dropped.
- Reason (owner): the app is not a banking app and not used for private communication; encrypting the transport is enough protection for the use case. The earlier recommendation (CONFIRM, key storage) is withdrawn. The security review (K10) still looks at the keys as part of the whole picture, but wrapping them is not a finding to fix unless it changes the owner's mind.

## 2026-11-29 - Metadata, artwork and colour for players with a display; the colours come from the audio (owner)
- The owner asked that every client that asks gets the colours, and that the colours are made from the music stream (not from the cover). The same for metadata and artwork. A player that lists `metadata@v1`, `artwork@v1` or `color@v1` in its hello gets them activated together with `player@v1` (`HubConnection.activateIdle`, `playerRoles()`), served by a display session of the controller host (`ControllerHost.openDisplay`): no `group/update` of its own, no commands, pinned to the group of the player (`ControllerLogic.Attachment.pinTo`). Clients that are controllers get the colour role too when they list it.
- The colours: `ColorAnalyzer` (pure, tested with tones) turns every 150 ms of the streamed PCM into the six colours of the role; `HubColorFeed` keeps the newest per group and analyses only while a client with the colour role is connected; the tap is `PcmStreamer.setTap`, set by the `SendspinPlayer` that streams the group. Colours go out when they changed by more than 3 in a channel, at most every 100 ms, or again after a second; a group that has not sent a chunk for 1.5 s has none.
- Not decided by the spec (the repo notes say the colours are derived from the audio): the mapping bass = warm, treble = cool, brightness = loudness is ours.

## 2026-11-27 - No Opus; PCM and FLAC are the codecs of the first version (owner)
- Opus is dropped, for the phone as a player and for the hub. The phone as a player takes PCM and FLAC (FLAC on request: *Prefer FLAC for the phone as a player*); the hub sends PCM. A player that offers only Opus cannot be used, as the docs say.
- FLAC encoding on the hub was built on 2026-11-27 (task 11.3, first half): the hub follows the player's own priority among PCM and FLAC (16 bit, stereo); an own encoder in `de.yaacc.sendspin.hub.FlacEncoder` (no library), verified by a test decoder and by ffmpeg. The player's buffer is still counted with the PCM size (conservative).
- The `source` role is dropped by the owner on 2026-11-27: it only sends streaming content into a server, which YAACC already does by sending its content to the server. No microphone capture.


## 2026-11-29 - Hue of the colour display is spread by the music's own variation (owner)

The owner saw mostly green, a little red and no blue. The mapping (bass red, treble blue) is the author's own; the Sendspin spec only defines the six colours. Real music keeps its weight in a narrow band of the frequency axis, so an absolute mapping uses only a small part of the hues. `ColorAnalyzer` now blends (up to 70 percent, ramping over about 22 s) the absolute position with a relative one: the distance of the smoothed centroid from its running mean (about 7 s), divided by the running deviation (floor 0.03). A steady sound stays within 25 degrees, a piece that changes only a little covers at least 110 degrees. Tests: `ColorAnalyzerTest`. Not tried on a display.

## 2026-11-29 - A thread of its own for every member of a group (owner's stream report)

Report: 25 restarts of the timeline (21 "producer too late"), 7 joins, 5 leaves, and for the other phone five members whose connection FAILED with a longest write of 6.0, 8.5, 10.0, 10.2 and 10.0 seconds (the 10 seconds are the write timeout of the connection). The streaming loop wrote to every member one after the other under one lock, so one phone whose socket did not take data stopped the sound of the whole group, then the timeline restarted ("producer too late" is the loop that came back late) and the phone was dropped. Now `PcmStreamer.useBackgroundWrites()` (used by the hub connection and by the group of the app's player) gives every member a lane (one thread, ends when idle) for all its output calls, in order. A chunk is a shared copy; a chunk whose playing time has passed when the member's turn comes is not written (the player would drop it), a clear or an end bumps the member's epoch so that what was queued before is not written after it, and a member with more than 5 s of audio waiting leaves the group and its blocked write is broken (`Output.abort`). `awaitWrites` and `removeMember` wait (at most 1 s) so that `stream/end` goes out before a close frame. Tests: `PcmStreamerBackgroundWritesTest`; the old tests run with direct lanes (same thread, as before). **Why the other phone stops reading for 6 to 10 seconds is not known** (Wi-Fi power saving, its reader thread or its audio buffer are candidates): the stream report still shows it per player.

## 2026-11-30 - The Sendspin server name is the shared "network name for local server" (owner)

The name was the constant "YAACC" in `SendspinHub`. Now `SendspinSettings.serverName(stored)` (trimmed, no control characters, at most 64 characters, "Yaacc" when empty, the default of the UPnP server and of Snapcast) is read from `settings_local_server_name_key` when a connection, the announcement or the controller role is made. The name of this phone as a *player* (`YAACC <model>`) is not changed. A connection that is already open keeps the name it was made with.

## 2026-11-30 - One setting for the Sendspin services; the switch on the first page is that setting (owner)

Owner: one setting that enables the Sendspin services (server and player); the state of the switch on the first page is this setting; with it on the idle timer must not close the app. A server works only if a) the support is on, b) the services are on, c) the server setting is on; the app's player likewise with the player setting; listening and controlling (searching, the controller) need only the support. Built: `SendspinSettings.KEY_SERVICES` (`settings_sendspin_services`, off by default), `isServicesEnabled`, `isPlayerEnabled` and `isAdvertiseEnabled` now need support + services + their own setting (one place, every user of the functions follows), `isPlayerRelevantKey` (the hub listener starts or ends the player service when the support, the services or the player setting change), preferences `player` and `advertise` depend on the services; `SendspinPower` (offered = support, on = services, change = the services key), `SendspinSwitchBar` and the row `serverListSendspinRow`; `AutoCloseRule.Keep.SENDSPIN_SERVICES` (replaces the player and server facts of the first attempt). The gear scrolls to the first entry of the Sendspin section (`SnapcastSettingsTarget.SENDSPIN`). **Consequence:** a phone that was a player before needs the new switch on once (no migration: the feature is not released).

## 2026-11-30 - Searching and controlling follow the support switch (owner)

Owner: with Sendspin support on the app looks for players and servers; no switch of its own. Removed: `settings_sendspin_discovery`, `settings_sendspin_server_discovery`, `settings_sendspin_controller_enabled` (preferences, strings in 7 locales, constants). `isDiscoveryEnabled`, `isServerDiscoveryEnabled` and `isControllerEnabled` now equal `isEnabled` (the support); their relevant key is the support key only; the preferences of the unpaired servers and of the servers list depend on the support. Stored values of the removed keys are ignored. The search still runs only while a page with the receivers is open.

## 2026-11-30 - Own volume and group volume apart; the buttons of a card without a player of this app control the server (owner)

Owner: the slider of a leader's card changed the volume of the whole group, so no player of the group could be set alone. Now `SendspinRowBinder` always sends the slider and mute of a card to that player (the phone's own player directly, else its connection); a card that leads a group shows the group volume as the `yxc_group_volume` slider of its action row (`SendspinHub.setGroupVolume`, the delta rule of the protocol); the group mute of the card is gone (`setGroupMuted` is still in the hub). The play, pause and stop buttons of a Sendspin card that this app plays nothing to (`SendspinTransportRoute`) control the server of the YAACC phone behind the card; for the card of this phone that is the server that streams to its player, found by `YaaccPeers.serverWithId` (the server id of the connection is the instance name of a YAACC server's announcement, kept by `SendspinDirectory.Entry.instanceName`). A toast says when no server was found, or the controller session is not active yet (it needs the pairing, or a server that allows unpaired devices). **Not tried on two phones.**

## 2026-11-30 - Plain names for the Sendspin settings; the announcement is its own switch (owner)

Owner: the settings were hard to understand and too technical; wanted: Sendspin support, Sendspin server, Sendspin server sends advertisements (added for Kodi), Sendspin player, allow unpaired devices, allow unencrypted devices, FLAC support, cover display, metadata display, color display, display brightness; "Run the Sendspin services" stays (it is the first-page switch), the request was to rename the existing settings. Done: new titles and short summaries in 7 locales, screen order as listed; `settings_sendspin_announce` (`SendspinSettings.KEY_ANNOUNCE`, on by default, depends on the server switch) splits the mDNS announcement from the listening server (`isAnnounceEnabled`, `SendspinHub.syncAnnouncement`, which also follows a change of the switch while the listener runs). Kept as they were, not in the owner's list: *Allow unpaired servers* (this phone as a controller may connect to a server it is not paired with; on by default) and the lists of players and servers added by address.

## 2026-11-30 - Two unpaired settings: servers and players (owner)

Owner: the old "Allow unpaired servers" (this phone as a controller) was thought to be covered by "Allow unpaired devices"; if they are told apart, two settings "Allow unpaired servers" and "Allow unpaired players" are better. Chosen by the owner among three options. `KEY_UNPAIRED_SERVERS` now covers every dealing with servers: unpaired servers may play on this phone (`SendspinPlayerService`) and this phone may control unpaired servers (`SendspinControllers`); default changed from on to **off**. `KEY_UNPAIRED_PLAYERS` (new, off) is the access rule of this phone's server for players and for other phones that control it (`ControllerHost` policy in `SendspinHub`). `settings_sendspin_player_unpaired` and `isPlayerUnpairedAllowed` are gone. The playing of this phone to players it is not paired with still goes by the approval of the operator (`ServerPolicy`), not by a setting.

## 2026-11-30 - The listener and the announcement follow the services, not the receivers page

Owner test with two phones: the card of the first phone on the second had no play, pause and stop ("no server of another device found"). The listener and the mDNS announcement of the server ran only while a receivers page was open on that phone (`inboundGate` pages). Now `GateHold` keeps one page of the gate while support, services and the server switch are on (`SendspinHub.inboundHold`, synced at start, in `Yaacc` and at every relevant setting change), so the server is found while the screen is off or another screen is open. The search for players and servers (the other gates) still runs only while a receivers page is open. The process itself is kept alive by the player service (foreground) and the idle rule; a phone that is only a server has no foreground service of its own yet.
