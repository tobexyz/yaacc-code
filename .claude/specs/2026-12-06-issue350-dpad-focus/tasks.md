# Tasks: D-pad focus (issue 350)

- [x] 1. `FocusTarget` with JVM tests first (R2, R3, R4, R5 rules).
- [x] 2. `ServerFocusMemory`; `ServerListClickListener` writes it.
- [x] 3. `BrowseContentItemAdapter`: the pending focus intent and `applyPendingFocus()`; `BrowseItemLoadTask` calls it; the click listener, `onBackPressed` and the first
        load of a server set the intent (R2, R3, R4).
- [x] 4. `ServerListFragment`: the first/remembered server gets the focus (R1, R5).
- [x] 5. Review of the landscape layout (R6) by reading (`review.md`): `FocusMemoryRecyclerView` and `nextFocus` links of the left panel; the bottom stack and the player screens are left as observations.
- [x] 6. Docs (`docs/`), CHANGELOG, tests of the Android side where the project has the means.
- [x] 6b. Landscape content page: one header row, the list in the full width (`landscape-layout.md`), with a resource test.
- [ ] 7. The owner or the reporter tries it with a remote control.
- [x] 6c. (2026-12-14) The Sendspin and Snapcast switches in the classic landscape footer: two rows, the first like the new layout (`landscape-layout.md`, last section), `ServerListLandscapeLayoutTest` and `FirstPageSwitchRowsTest` (landscape files). Not seen on a device.
- [x] 6d. (2026-12-14) The cards of the content list fit the height of the list in landscape (`landscape-layout.md`, last section): `CardGridSpanCount.targetCardWidthPx`, the fragment, `CardGridSpanCountTest`, `CardGridFitsHeightGuardTest`. Not seen on a device.
- [x] 6e. (2026-12-14) The footer shares in landscape follow the longer labels of the switches (*Sendspin services*, *Snapcast services*, #354): 1, 1, 1.25 in both landscape footers (`landscape-layout.md`, last section), `ServerListLandscapeLayoutTest`. Not seen on a device.
