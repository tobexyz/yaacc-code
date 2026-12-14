# Design: the service switches in the classic layout

## The code needs almost nothing

`ServerListFragment` finds the rows by id (`R.id.serverListSendspinRow`, `serverListSendspinEnabled`, `serverListSendspinSettings`, `serverListSnapcastClientRow`,
`serverListSnapcastClientEnabled`, `serverListSnapcastClientSettings`). If `fragment_server_list.xml` has views with these ids, the bars are created, bound and released by the existing code
(`SendspinSwitchBar.of`, `SnapcastSwitchBar.of`, `bind()` in `init`/`onStart`/`onResume`, null in `onDestroyView`). The change is **layout, strings (none new: `sendspin_switch_label`,
`snapcast_switch_label`, `sendspin_switch_settings`, `snapcast_client_switch_settings` exist in 7 locales), tests and docs.** Comments that say "(the classic layout)" in the two bar classes
change to "when the layout has no row".

## Options for the place

| | Layout | Footer height (support on) | For | Against |
|---|---|---|---|---|
| **A** | Two more rows at the bottom of the first tab, the same as in the new layout (copy of the two blocks, 10 dp start padding, 48 dp) | 142 + 96 = **238 dp** | the same rows and ids as the new layout, no Java; clear; 48 dp touch targets | landscape and small phones: the list disappears; in portrait the footer is a third of the screen |
| **B** | **One** row with both switches, half the width each: `Snapcast [switch] [gear]` and `Sendspin [switch] [gear]`; a half that is not offered is gone (the other takes the full width) | 142 + 48 = **190 dp** | one line less; both services on one line | at 320 dp each half has 160 dp: label (up to about 64 dp at 16 sp) + switch (about 52 dp) + gear (32 dp) is about 150 dp, so a bigger font ellipsizes the labels; different from the new layout's rows (ids reused, a new arrangement); gear 32 dp, below 48 dp |
| **C** | The rows on the **Receivers tab** (a bar under its list; the tab has no footer today, only the floating refresh button) | servers tab unchanged; receivers tab list loses 48 to 96 dp | Snapcast groups and Sendspin players are receivers: the switch is where they appear; the servers tab stays as it is | different place from the new layout, so a classic user must know to look there; the receivers tab is then the tallest; the fragment of that tab needs the bar classes and the same lifecycle |
| **D** | Nothing in the layout; a **menu entry** "Services" in the overflow menu of the toolbar of the classic activity that opens a small sheet with the two switches | 0 dp | no space used; works in every orientation | hidden behind a menu, no sign of a running service; new UI code (sheet, strings) |

Recommendation: **A in portrait and a compact form in landscape** is the most faithful to the new layout but needs a second layout file (`layout-land/fragment_server_list.xml`) to maintain; **B** is the
smallest change that fits both orientations and keeps one layout file; **C** is the most logical place but changes the structure. My recommendation is **B**, measured at 320 dp and font scale 1.3,
and **A** if the owner prefers the same rows in both layouts and accepts the loss of height. The owner decides (decisions, question 1).

## What changes in each case

- Layout: `fragment_server_list.xml` (option A/B), or `fragment_receiver_list.xml` and a binding in `ReceiverListFragment` (C), or a menu entry and a sheet (D).
- The row ids are the same as in the new layout so that the bar classes work unchanged. With option B the two halves are two views inside one row; `SendspinSwitchBar` and `SnapcastSwitchBar`
  take the half as their `row` (visibility of the half), and the common row is hidden by the fragment when both halves are gone (a small helper, `ServiceRowVisibility`, pure and tested: row visible
  iff at least one half is offered).
- Focus: the existing footer controls are focusable; the new rows get `android:nextFocusUp/Down` only if the default order is wrong (check with the D-pad; see `DpadActionNavigation` for the classic tab).
- Idle timer: a running service keeps the app open in both layouts already (`BackgroundIdleTimer` counts started browsers and the switch state); nothing to change, checked in the test list below.
- Dark and light themes: the rows use `?attr/colorOnSurface` and `?attr/colorControlNormal` as the existing ones.

## Tests (first)

1. Replace `SnapcastClientSwitchGuardTest.theClassicLayoutIsUntouched` by `theClassicLayoutHasTheSwitchRows`: the classic layout contains the ids of both rows (switch and gear), the label strings, a content
   description on each switch and gear, and no hard-coded colours (like the checks of the new layout's row).
2. A guard test for both layouts: every id that `SendspinSwitchBar.of` / `SnapcastSwitchBar.of` look up exists in every layout of the first page (`fragment_server_root.xml`, `fragment_server_list.xml`), so a
   third layout can not silently lose them.
3. If option B: `ServiceRowVisibilityTest` (both, one, none offered).
4. The existing tests of `SendspinPower`, `SnapcastPower`, the bars' glue and the resource tests (7 locales) stay green.

Not unit-testable: the look at 320 dp / font scale / landscape: checked on a device or in the layout preview (acceptance A4), with screenshots in the review.

## Docs

`docs/index.md`: the Snapcast and Sendspin switch paragraphs say "in the bottom bar of the first page" (new layout); add the classic place. The settings docs name the switches as an alternative.
`CHANGELOG.md` (Unreleased, Changed or Added): "The Sendspin and Snapcast switches are on the first tab of the classic layout".

## Risks

- The footer grows: the list gets smaller (the reason for the options).
- A user who relied on "classic shows nothing about Sendspin or Snapcast" sees two more rows; they are shown only while the support is on, and the support can be switched off in the settings.
- `ServerListFragment` is shared: a layout without a row must keep working (null bars), which the existing code does; the new guard test pins the other direction.
