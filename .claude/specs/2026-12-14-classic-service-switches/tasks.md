# Tasks: service switches in the classic layout (all open; the spec waits for the owner's choice of the place)

Rules: tests first; targeted Gradle tests only; push after they pass; no PR unless asked; commit messages without trailers. ANDROID_HOME is the scratchpad SDK (`scratchpad/asdk`), online mode (the offline cache lacks zxing).

- [ ] 1. Owner: choose the place (decisions D3, questions 1 and 2).
- [ ] 2. Tests first: replace `theClassicLayoutIsUntouched`; the guard test for the ids in every first-page layout; `ServiceRowVisibilityTest` if option B.
- [ ] 3. The layout of the chosen option (and the landscape variant if the owner asks for one); the comments of the two bar classes.
- [ ] 4. Look at 320 dp, font scale 1.3, landscape, dark theme, TalkBack and the D-pad (screenshots).
- [ ] 5. Docs (`docs/index.md`, `docs/tech.md` classic and new layout) and `CHANGELOG.md`.
- [ ] 6. Review of the diff, gate (`de.yaacc.browser.*`, `de.yaacc.settings.*Snapcast*`, `*Sendspin*`, lint), push.
