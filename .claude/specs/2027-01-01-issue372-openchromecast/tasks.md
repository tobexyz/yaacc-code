# Tasks: Cast (#372), if the owner says yes

Plan: `requirements.md`, `design.md`. Nothing is started. Order follows the FCast plan; every group ends with its tests green and the targeted suite run (the owner runs the full one).

## Group 1: spike with real devices (before anything else)
- [ ] 1.1 (the probe is `tools/cast-rig/cast_probe.py`; what is left is the run by the owner against real devices) A small probe run by the owner: discover, connect, launch the Default Media Receiver, `LOAD` an MP3, a FLAC, an H.264 MP4, a JPEG from YAACC's own server; log the answers, with and without CORS headers, with `http` and `https`.
- [ ] 1.2 Record the result in `notes.md` (replace the **(unverified)** marks), decide Q3/Q4.
- [x] 1.3 `tools/cast-rig/`: OpenChromecast desktop (`--player none`) in Docker with a compose file and a README. Done; the probe (`cast_probe.py`, tests `test_cast_probe.py`) was run against OpenChromecast 1.3.1 natively; the Docker image itself was not built (no daemon in the sandbox).

## Group 2: protocol layer `de.yaacc.cast.protocol` (tests first)
- [x] 2.1 `CastMessage` codec, framing, limits, malformed input.
- [x] 2.2 JSON messages (builders and parsers), string limits.
- [x] 2.3 `CastConnection` (TLS accept-any trust manager, reader, bounded writer, heartbeat, close), `FakeCastReceiver` with a test keystore.
- [x] 2.4 `CastSession` (requests and answers, status, launch, load, controls, position, failures).

## Group 3: discovery and the directory
- [x] 3.1 `CastServiceTxt`, `CastEndpoint`, device id, manual entries.
- [x] 3.2 `CastNsd` on the shared resolve queue, discovery report.
- [x] 3.3 `CastReceiverDevice`, `CastReceivers`, hook into `UpnpClient`.

## Group 4: the player
- [x] 4.1 `CastPlayer` (load per item, end of item, errors, volume, next/previous, picture slideshow).
- [x] 4.2 Content type and metadata mapping (`CastPlayerLogic.mediaOf`); CORS headers on the content server only if Group 1 shows they are needed (not added: progressive audio, video and pictures do not need them, adaptive streams and text tracks would; the spike 1.1 decides).

## Group 5: UI and settings
- [ ] 5.1 Card, state text, sheet, settings page (on the sub pages of #377), switch, manual list, strings in seven languages.

## Group 6: documentation and the gate
- [ ] 6.1 `docs/index.md` (table row, section "Cast"), `docs/settings.md`, `docs/tech.md`, CHANGELOG, About text with the disclaimer.
- [ ] 6.2 Owner gate: OpenChromecast on Android and desktop, a real Chromecast or Google TV.
