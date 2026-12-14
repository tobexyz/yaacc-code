# Decisions: #355

- **D1 (2026-12-14, proposal, to confirm).** The fix covers **Sendspin as well as FCast**: it is the same defect (the classic tab starts no search and listens to no directory), the same two lines of wiring, and a fix for one that leaves the
  other broken would be wrong to ship. The issue names only FCast.
- **D2 (proposal).** One small class `ReceiverTabLiveSources` holds the three sources of the classic tab instead of adding two more fields to the fragment: the wiring becomes testable on the JVM and the next receiver kind is one line.
- **D3 (proposal).** `ReceiverLiveUpdates.forApp` and the new layout are not touched.
- **D4 (proposal).** The refresh button of the classic tab stays a UPnP search (`upnpClient.searchDevices()`); the mDNS searches are continuous while the tab is open, so a "search again" for them has no use.
- **D5 (proposal).** No new setting and no new text; the behaviour is what the documentation already says.

## Answers of the owner (2026-12-14)

1. Sendspin is included (D1 confirmed). The others (D2 to D5, the guard test) were taken as proposed; the guard has no exceptions list yet (nothing needs one).

## Questions that were asked

1. Include Sendspin (D1)? (recommended: yes)
2. Is a guard test that lists the receiver-row screens and demands all three live sources acceptable, or too strict (a future screen that deliberately shows only some kinds)? (recommended: yes, with a short list of exceptions in the test)
3. Can the reporter try a build? The issue has no log; the discovery report (*Settings > FCast > FCast receivers*) would show whether the scan ran in the classic layout.
