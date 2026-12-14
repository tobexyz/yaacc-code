# Tasks: service switches in the classic layout (built 2026-12-14, option A; to look at on a device)

Rules: tests first; targeted Gradle tests only; push after they pass; no PR unless asked; commit messages without trailers. ANDROID_HOME is the scratchpad SDK (`scratchpad/asdk`), online mode (the offline cache lacks zxing).

- [x] 1. Owner: choose the place (decisions D3, questions 1 and 2).
- [x] 2. Tests first (`theClassicLayoutHasTheSnapcastAndTheSendspinRowAboveItsLines`, `FirstPageSwitchRowsTest`; both fail without the rows, checked; `ServiceRowVisibilityTest` was for option B only): replace `theClassicLayoutIsUntouched`; the guard test for the ids in every first-page layout; `ServiceRowVisibilityTest` if option B.
- [x] 3. The layout of the chosen option (and the landscape variant if the owner asks for one); the comments of the two bar classes.
- [ ] 4. (owner, on a device) Look at 320 dp, font scale 1.3, landscape, dark theme, TalkBack and the D-pad (screenshots).
- [x] 5. Docs (`docs/index.md`, `docs/tech.md` classic and new layout) and `CHANGELOG.md`.
- [~] 6. (pushed after the gate) Review of the diff, gate (`de.yaacc.browser.*`, `de.yaacc.settings.*Snapcast*`, `*Sendspin*`, lint), push.

## Gate (2026-12-14)

`:yaacc:testDebugUnitTest --tests 'de.yaacc.browser.*' --tests 'de.yaacc.settings.*'` and `:yaacc:lintDebug`: build successful (the 161 tests of the targeted groups pass; the owner runs the full suite). Landscape and the D-pad are not part of this (another issue).
