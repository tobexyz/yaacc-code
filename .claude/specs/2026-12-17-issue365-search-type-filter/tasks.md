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

## Fields to look in (2026-12-26)

- [x] 9. Tests first: `SearchFieldsTest` (16), `SearchPositionTest` additions (7); mutation check: 11 mutants of `SearchFields`/`SearchField`/`SearchPosition`, all killed.
- [x] 10. `SearchField`, `SearchFields`, `SearchPosition` (fields in the id), `UpnpClient` (`searchableProperties`, `searchSync` with fields, key).
- [x] 11. `ContentListFragment` boxes, ScrollView, title, remembered choice; guard tests; strings in 7 locales.
- [x] 12. Docs (`docs/index.md`, `docs/tech.md`), CHANGELOG.
- [ ] 13. (owner, device) The dialog with the boxes (large font, D-pad); a search against the large server with *Title* only; a server that lists only the title.

## Defaults and kinds as boxes (2026-12-26)

- [x] 14. Tests first: `SearchMediaTypesTest`, `SearchMediaTypeTest` (single kinds), `SearchCriteriaTest`/`SearchPositionTest`/`SearchSqlTest`/`SearchFieldsTest` additions; then `SearchMediaTypes`, criteria, position, client.
- [x] 15. Dialog: kind boxes, defaults Music/Title, strings (`search_types_label` new, `search_type_all` removed) in 7 locales, guards; docs, CHANGELOG.
- [ ] 16. (owner, device) The dialog with two groups of boxes (large font, D-pad); a search with Music + Title on the large server; a server without `upnp:class`.
