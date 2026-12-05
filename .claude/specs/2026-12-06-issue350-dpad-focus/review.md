# Review of the layouts for the remote control (issue 350, R6)

Method: **reading the layouts and the key handling** (no device, no emulator in the session that wrote this). Everything below that is not marked
"changed" is an observation, not a verified defect.

## What the screens are
- **Server list (new layout, top level)**: one RecyclerView: header, servers, the card "Play from this device", header, receivers, hint, header, players; below
  it the footer rows (Sendspin, Snapcast, the UPnP server: label, switch, gear). Vertical order, the footer rows are horizontal inside.
- **Content of a server** (`ContentListFragment`): portrait: the buttons (back, servers, search, sort by name/date, view mode) in a row above the list.
  **Landscape**: a left panel (weight 1: the buttons in a row, folder name, provider, receivers) and the list (weight 2). Below both: the bottom stack
  (mini player rows, the receiver bar).
- **Classic layout** (tabs): `TabLayout` and a `ViewPager2` (its inner RecyclerView is made non-focusable in `TabBrowserActivity`).

## Findings
1. **The focus is lost when a folder changes** (the list is emptied, the focused row is gone, Android takes the first focusable view: in landscape the back
   button of the left panel). *Changed:* the rules of R1 to R5 (`FocusTarget`, `BrowseContentItemAdapter.applyPendingFocus`, `ServerFocusMemory`,
   `ServerListFragment.focusServerOnce`).
2. **Coming back into a list picked the row nearest to the view the focus came from**, a different row each time from the left panel or the bottom bar.
   *Changed:* `FocusMemoryRecyclerView` (content list, server list) remembers the row that had the focus and gives it back when the focus is moved to the list
   by an explicit link; the six buttons of the left panel have `nextFocusDown` to the list, the last one `nextFocusRight` in landscape.
3. Every row and every button in the lists is focusable and clickable (checked in the layouts: `browse_content_item`, `browse_device_item`,
   `browse_receiver_device_item`, `browse_pick_item`, `mini_player_row`); no view in the layouts is clickable without being focusable. The rows handle
   DPAD_CENTER/ENTER as a click and RIGHT/LEFT between their action buttons (`DpadActionNavigation`).
4. **Not changed, observed:** from the bottom stack the focus search for UP picks the nearest view above (a mini player row, else a list row or a button of the
   left panel by position); an explicit link from the receiver bar to the list would skip the mini player rows. If the order feels wrong on a TV the better
   fix is a `focusSearch` rule in a container around the bottom stack; not done without a device to try it.
5. **Not changed, observed:** the mix of vertical (lists, footer rows) and horizontal (buttons of a row, the switch and gear of a footer row) movement is how
   the screens are built; the reporter noticed it. Reducing it needs a decision about the design (for example one action per row and a menu), not a focus rule.
6. **Not reviewed in depth:** the landscape layouts of the player screens (`activity_avtransport_player`, `activity_music_player`, the server control),
   which have their own key handling.

## To check on a device (open)
- Start the app: the first server has the focus; open it: the first row; open a folder, go back: the folder you left; back at the top: the server you had.
- Landscape: from the list press LEFT to the left panel and DOWN or RIGHT to the list again: the same row as before.
- A touch screen: nothing visible changes.
