# Decisions: service switches in the classic layout

- **D0.** Today's behaviour (no rows in classic) is pinned by `SnapcastClientSwitchGuardTest.theClassicLayoutIsUntouched`; changing it is an owner's decision, because the rule "classic stays as it was" was the reason.
- **D1 (proposal).** The rows come to the classic layout (the owner noticed the gap).
- **D2 (proposal).** Same ids, same bar classes, no new strings, no new setting.
- **D3 (open).** The place: option A, B, C or D of `design.md`. Recommendation B.

## Questions for the owner

1. Which place: A (two rows like the new layout, footer +96 dp), B (one row with both, +48 dp, recommended), C (on the Receivers tab) or D (a menu entry)?
2. Landscape: is a smaller list acceptable there, or should the rows be hidden in landscape (the services stay reachable in the settings)?
3. Should the same be done for the other "services" rows of the new layout, if there are more (there are none today: the new layout has Sendspin, Snapcast and UPnP server; the classic has the UPnP server)?
