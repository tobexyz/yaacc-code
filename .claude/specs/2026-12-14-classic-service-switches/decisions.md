# Decisions: service switches in the classic layout

- **D0.** Today's behaviour (no rows in classic) is pinned by `SnapcastClientSwitchGuardTest.theClassicLayoutIsUntouched`; changing it is an owner's decision, because the rule "classic stays as it was" was the reason.
- **D1 (proposal).** The rows come to the classic layout (the owner noticed the gap).
- **D2 (proposal).** Same ids, same bar classes, no new strings, no new setting.
- **D3 (decided by the owner, 2026-12-14).** Option **A**: two rows like the new layout, at the bottom of the first tab.

## Answers of the owner (2026-12-14)

1. Option A. 2. Landscape: another issue is tackling the landscape layout and the D-pad control, so nothing is done for it here (the footer is taller by up to two rows in landscape until that issue lands). 3. Yes: the old "classic is untouched" test is replaced by one that requires the rows.

One detail of the build: the rows are **above the shutdown timer line**, not between the timer and the UPnP server line, because `SmallScreenLayoutResourcesTest` pins the order of the three lines at the bottom (timer, server, refresh).

## Questions that were asked

1. Which place: A (two rows like the new layout, footer +96 dp), B (one row with both, +48 dp, recommended), C (on the Receivers tab) or D (a menu entry)?
2. Landscape: is a smaller list acceptable there, or should the rows be hidden in landscape (the services stay reachable in the settings)?
3. Should the same be done for the other "services" rows of the new layout, if there are more (there are none today: the new layout has Sendspin, Snapcast and UPnP server; the classic has the UPnP server)?
