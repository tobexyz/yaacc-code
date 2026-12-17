# Tasks: #365

Rules: tests first; targeted Gradle tests only (the owner runs the full suite); push after the targeted tests pass; no PR unless asked; commit messages without trailers.
Gate: `ANDROID_HOME=<sdk> ./gradlew :yaacc:testDebugUnitTest --tests 'de.yaacc.upnp.search.*' --tests 'de.yaacc.browser.*' :yaacc:lintDebug` (lint 0).

- [x] 1. Tests first: `SearchMediaTypeTest` (codes, classes, unknown gives ALL), `SearchCriteriaTest` additions (class first, ANDs the whole text, ALL byte for byte as before, retry form with spellings, `supportsClassFilter` with `*`, case, blanks, null), `SearchPositionTest` additions (round trip, old id means ALL, newline can not be typed).
- [x] 2. `SearchMediaType`, `SearchCriteria` and `SearchPosition` changes (pure).
- [x] 3. `SearchSql` guard (A5): typed criteria on the three sources of the YAACC server leave only the matching one (the others are `FALSE`).
- [x] 4. `UpnpClient`: `supportsMediaTypeFilter`, `searchSync` overload, `criteriaFor` with the type, the key of `searchLevels`, the route from a position; a test of the pure parts (criteria per level) where possible without a device.
- [x] 5. (built: `SearchTypeDialogGuardTest` 4 tests, 3 fail on the old fragment, checked) `ContentListFragment`: the radio group in the dialog, the background lookup of the capability, the remembered choice, the typed title, `startSearch(typed, type)`; source/resource guard test (as the other fragment guards) incl. mutation check.
- [x] 6. Strings in 7 locales (+ test that the keys exist in all), docs (`docs/index.md` "Searching a server", `docs/tech.md`), `CHANGELOG.md` (Unreleased, Added), fix the sentence of the docs about the search of YAACC's own server if it is out of date.
- [ ] 7. (owner, device) Dialog with a large font and the D-pad; a typed search against a big server and against YAACC's own server; a server without `upnp:class`.
- [ ] 8. Review of the diff, push, comment on the issue (draft only).

## Gate (2026-12-17)

`./gradlew :yaacc:testDebugUnitTest --tests 'de.yaacc.upnp.search.*' --tests 'de.yaacc.browser.*' :yaacc:lintDebug`: 942 tests, 0 failures; lint: build successful. The full suite is the owner's.
Not tried on a device: the dialog (radio group, large font, D-pad), a server that lists `upnp:class` and one that does not.
