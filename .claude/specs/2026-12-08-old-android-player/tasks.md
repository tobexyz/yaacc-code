# Tasks (all open; the spec is an idea, owner, 2026-12-08)

- [ ] 1. Measure the dependencies of `sendspin/*` (player side) and `multiroom/*` on app classes (O1); list the interfaces needed. Read-only.
- [ ] 2. Names are decided and the two repositories exist (D5, 2026-12-23); still to do: GPL 3, README, CI (JVM tests, lint with `minSdk 19`) in both.
- [ ] 3. `yaacc-libs`: extract `multiroom` and `sendspin` with history; the interfaces of task 1; the tests move along; JVM tests green.
- [ ] 4. `AudioTrackSink`: fallback for the old `AudioTrack` constructor below API 23 / 26; lint `NewApi` clean at `minSdk 19`.
- [ ] 5. **Software FLAC decoder** (D8, R6) in `yaacc-libs` `multiroom/codec`, as a `FrameDecoder` behind `DecoderFactory`. Tests first: round trip with the Java
  `FlacEncoder`, fixtures from the C++ encoder of the ESP core (and libFLAC if reachable), corrupt/truncated/random input (bounded fuzz), mutation checks on the Rice,
  LPC and stereo paths. Then the factory rule (platform decoder if there is one, else the software decoder), `SendspinCodecs.order` offers FLAC on every device,
  and the measurement on the slowest device (O7) with PCM as the fallback.
- [ ] 6. `yaasp`: service with version gates, settings (name, codecs, unpaired switch), pairing by token, display screen; submodule of the library.
- [ ] 7. Run on a modern phone first, then on the Android 6 and 4.4 devices (O2, O3, O5); write down the results.
- [ ] 8. F-Droid metadata for the player (D4).
- [ ] 9. Freeze rule and porting of fixes between `yaacc-code` and the library (D2); then the migration of YAACC to the library.
- [ ] 10. Snapcast module (D3).
