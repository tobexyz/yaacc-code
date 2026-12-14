# Tasks: #355 (all open; the spec is a plan, 2026-12-14)

Rules: tests first; targeted Gradle tests only (the owner runs the full suite); push after the targeted tests pass; no PR unless asked; commit messages without trailers.
Gate: `ANDROID_HOME=/root/android-sdk ./gradlew :yaacc:testDebugUnitTest --tests 'de.yaacc.browser.*Receiver*' --tests 'de.yaacc.browser.*LiveSource*' :yaacc:lintDebug` (lint 0).

- [ ] 1. Reproduce on a device or emulator, classic layout, fresh process: FCast receiver announced, Receiver tab: not listed; the discovery report says no scan. (Confirms causes 1 and 2; if not reproducible, say so in the issue and ask for the report of the reporter.)
- [ ] 2. Tests first: `ReceiverTabLiveSourcesTest` (start/stop once, order, idempotence, restart), the gate test (page count returns to 0), the source guards (the classic tab and the other receiver-row screens start all three kinds of sources).
- [ ] 3. `ReceiverTabLiveSources` (+ `forApp`) and the use in `ReceiverListFragment` (`onResume`/`onPause`, replaces `snapcastLive`).
- [ ] 4. Look at the open points of the design on a device: the icon cache reset per rebuild, selection of a receiver that goes, order of Sendspin group members, no hub work with the support off.
- [ ] 5. Manual check list of the design (A1 to A5) on a device with an FCast receiver and an ESP32 speaker.
- [ ] 6. Docs (`docs/index.md`, `docs/tech.md`), `CHANGELOG.md` (Unreleased, Fixed).
- [ ] 7. Review of the diff (a second look at the lifecycle: double `onResume`, start after stop, late callbacks), push, comment on the issue with what was found and what was changed.
