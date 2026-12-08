# Tasks (all open; the spec is an idea, owner, 2026-12-08)

- [ ] 1. Measure the dependencies of `sendspin/*` (player side) and `multiroom/*` on app classes (O1); list the interfaces needed. Read-only.
- [ ] 2. Decide the names and create the two repositories (D5); GPL 3, README, CI (JVM tests, lint with `minSdk 19`).
- [ ] 3. `yaacc-libs`: extract `multiroom` and `sendspin` with history; the interfaces of task 1; the tests move along; JVM tests green.
- [ ] 4. `AudioTrackSink`: fallback for the old `AudioTrack` constructor below API 23 / 26; lint `NewApi` clean at `minSdk 19`.
- [ ] 5. `sendspin-player-android`: service with version gates, settings (name, codecs, unpaired switch), pairing by token, display screen; submodule of the library.
- [ ] 6. Run on a modern phone first, then on the Android 6 and 4.4 devices (O2, O3, O5); write down the results.
- [ ] 7. F-Droid metadata for the player (D4).
- [ ] 8. Freeze rule and porting of fixes between `yaacc-code` and the library (D2); then the migration of YAACC to the library.
- [ ] 9. Snapcast module (D3).
