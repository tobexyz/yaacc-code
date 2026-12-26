# Landscape content page: one header row, the list in the full width (issue 350, R6, owner's request 2026-12-06)

Status: IMPLEMENTED (2026-12-06), not seen on a device. The owner found the landscape layout "functional but not really nice"; the 6.1.x screenshot
(`docs/screenshots/6.1.x/browse_content_folder_landscape.png`) shows why.

## What it looked like
`layout-land/fragment_content_list.xml`: a left panel (weight 1) with the back button, the five action buttons (44 dp) in a row squeezed against a divider, the
path under them, then empty space down to the bottom bar; the list (weight 2) in the right two thirds. In the new layout the provider and receivers lines of the
panel are hidden (the host's bottom bar shows the receivers), so the panel only held the buttons and the path. The cards had four columns where six fit, and the
action buttons were smaller than the 48 dp of the portrait layout.

## Change (landscape only; portrait is unchanged)
- **One header row over the full width**, as in portrait: the back button, the path label (one line, shortened at the start) and the action buttons (48 dp,
  with the 3 dp focus ring) at the end, a separator, then the list in the **full width**. The card grid computes its columns from the width
  (`CardGridSpanCount`), so it gets more of them without a change in code.
- **Classic layout (tabs, landscape)** still shows the provider and the receivers of its footer: in one row at the bottom, side by side (they were stacked two
  lines each in portrait and in the panel in landscape), so the footer costs one or two lines of height, not four. In the new layout the footer stays hidden
  (the container collapses to no height, as in portrait).
- `values-land/dimens.xml` no longer overrides `folder_name_margin_start_with_back` (landscape places the path beside the back button again, so it
  needs the same margin as portrait).
- The views and their ids are the same as before (`ContentListFragment` finds them by id): no change in code but the comments.

## Why not more
A left rail for servers/receivers/players is a bigger redesign of the top level (owner's question 2026-12-06, option 2); the focus rules of this issue
(list first, the buttons above it, the memory of the focused row) work unchanged with this layout, because the buttons are above the list as in portrait.
Margins for the TV's overscan area are not added: Android TV hands apps the safe area through the system bars and the theme; nothing was found to
suggest the content is cut off, and without a TV to look at it a margin would be a guess.

## To check on a device
Landscape phone and TV: the header row fits (back, path, five buttons) at the narrowest landscape width; six cards in a row; the focus ring is visible on
every button; D-pad: from a button DOWN goes to the list, from the list UP to the buttons; the classic layout's footer in landscape.

## The server page (owner's screenshot, 2026-12-06)
The top-level page in landscape (`browse_servers` as a screenshot of the owner's phone): the three footer lines (Sendspin, Snapcast, UPnP server with its
status icons, each 48 dp high) took about half of the height; the list above showed one server row and the top of the card "Play from this device". The tab
names of the classic layout make it worse: the tab bar sits on top of it and the classic footer had three lines (shutdown timer, UPnP server, refresh).

Changed (landscape only, `layout-land`; the views and their ids are the same, tests compare them with the portrait files):
- `fragment_server_root.xml`: the footer lines are children of one horizontal row (`serverListFooterRow`), widths by weight (Sendspin 1, Snapcast 1, UPnP 1.6 at first, 1.25 since the labels say "services": it has
  the three status icons); a line that is hidden (Sendspin or Snapcast off) leaves its share to the others. Labels give way with an ellipsis.
- `fragment_server_list.xml` (classic): the timer line, the UPnP line and the refresh button in one row.
- `browse_pick_item.xml`: the card "Play from this device" is one row: icon, text, the buttons at the end.
Not changed: the classic tab bar itself (its height cannot be judged without a device; the owner's screenshot of the classic landscape would show whether the
tab names need another form, for example icons only).

## The switches in the classic layout, in landscape (2026-12-14, owner: "in the same way as for the new layout in landscape")
With #355 the classic first tab got the Sendspin and Snapcast rows (portrait: two more lines above the three). The landscape variant of the classic server tab
(`layout-land/fragment_server_list.xml`) had the timer, the UPnP server and the refresh button in one row and no switch rows, so a classic user in landscape had no
switches again (the guard `FirstPageSwitchRowsTest` now also reads the landscape files).

Done: the footer is **two rows**. Row 1 (`serverListFooterRow`) is the footer row of the new layout in landscape: the Sendspin row (weight 1), the Snapcast row (weight 1) and
the UPnP server line (weight 1.25, see below), side by side, a hidden row leaves its share to the others, the labels give way with an ellipsis; the switch rows are copies of those in
`layout-land/fragment_server_root.xml` (same views, same ids). Row 2 is the shutdown timer (the rest of the width) and the refresh button. Why not one row of five parts: with the
weights of the new layout (1, 1, 1.2, 1 and the refresh button of 52 dp) a phone of 700 dp leaves each switch row about 140 dp, of which the padding, the switch (about 58 dp) and
the gear (48 dp) take about 120 dp: the label would be an ellipsis. The price is one more row of 48 dp in landscape (the footer is 96 dp instead of 48 dp; the list loses 48 dp).
If the owner prefers the single row (labels shortened), it is a change of the weights and of the test only.

`ServerListLandscapeLayoutTest.theClassicFooterIsTwoRowsTheSwitchesAndTheServerThenTimerAndRefresh` pins the structure and that the three weights are those of the new layout.
D-pad: the rows are in the reading order (left to right, then down); no `nextFocus` was needed for the new layout's footer and none was added; to check with a D-pad on a device.

## The cards fit the height of the list (2026-12-14, owner's screenshot of the classic layout in landscape)
In the card view of the classic layout in landscape the buttons of the cards (play, play all, add to playlist, download, share) were not in view. A card is a square image
(as wide as the card, 160 dp), the title (two lines, margins) and the row of buttons (48 dp): about 280 dp. The list had about 230 dp (screen height minus status bar,
toolbar, tabs, the header row and the footer): the buttons of a card were never fully visible, only partly while scrolling.

Done: `CardGridSpanCount.targetCardWidthPx(listHeightPx, density, fontScale)`: width = list height minus the part of the card that does not depend on the width (76 dp and two
lines of 21 sp), between 96 dp and 160 dp. A tall list (portrait, tablet) keeps 160 dp; a landscape phone gets about 112 dp, so a whole card fits, and more columns. The fragment asks with
the height of the list and the font scale, and recomputes the span count when the height changes as well as the width. Why not a lower image: it would crop the album art, the
cards would keep the column count and lose the picture. Below 96 dp (split screen) the buttons can still be partly out of view: the width stops there.
Tests: `CardGridSpanCountTest` (the sum, the limits, font scale, density, monotonic, a whole card fits whenever the width is not at a limit) and `CardGridFitsHeightGuardTest`. To check on a
device: the buttons are in view in landscape (classic and new layout), the number of columns, a large font, split screen.

## The labels say "services" (2026-12-14, issue 354): the weights of the footer row
The rows on the first page are now called *Sendspin services* and *Snapcast services* (they switch the services, not the protocol). The labels are twice as long: about 150 dp at 18 sp,
so a row needs about 268 dp (12 padding, the label, the switch of about 58 dp, the gear of 48 dp), the UPnP server line about 330 dp (label, switch, gear, three status icons). With the
old shares (1, 1, 1.6) the switch labels would have been about 20 dp short on a phone of 850 dp. The shares are now **proportional to the need: 1, 1, 1.25** in both landscape footers (the
new layout and the classic one); on a phone of 850 dp the three together need about 870 dp, so the labels give way by about 14 dp at the most (an ellipsis); on a narrower phone they are cut
sooner, equally. `ServerListLandscapeLayoutTest.theFooterSharesAreProportionalToWhatTheLabelsNeed` pins: the two switch rows have the same share, the server is the widest but at most 1.4 times a
switch row, in both landscape layouts. To check on a device: the three labels in the footer row of landscape, at 850 dp and at the narrowest landscape width, with a larger font.

