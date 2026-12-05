# Tasks: D-pad focus (issue 350)

- [ ] 1. `FocusTarget` with JVM tests first (R2, R3, R4, R5 rules).
- [ ] 2. `ServerFocusMemory`; `ServerListClickListener` writes it.
- [ ] 3. `BrowseContentItemAdapter`: the pending focus intent and `applyPendingFocus()`; `BrowseItemLoadTask` calls it; the click listener, `onBackPressed` and the first
        load of a server set the intent (R2, R3, R4).
- [ ] 4. `ServerListFragment`: the first/remembered server gets the focus (R1, R5).
- [ ] 5. Review of the landscape layout (R6): the order between the left panel, the list, the bottom bar, the server list sections; `review.md`; fixes.
- [ ] 6. Docs (`docs/`), CHANGELOG, tests of the Android side where the project has the means.
- [ ] 7. The owner or the reporter tries it with a remote control.
