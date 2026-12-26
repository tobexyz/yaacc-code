# Design: D-pad focus (issue 350)

## What is there
- New layout: `BrowserActivity` shows `ServerListFragment` (a RecyclerView with a ConcatAdapter: header, servers (`BrowseDeviceAdapter`), the card "Play
  from this device", receivers, players) and, on top of it with a back stack entry, `ContentListFragment` (landscape: a left panel of weight 1 with the
  back button, servers button, search, sort and view buttons, the folder name, provider and receivers, and the list `contentList` of weight 2). Below: the
  bottom stack (mini player, receiver bar).
- A click on a server: `ServerListClickListener` sets the provider device and `BrowserHost.showContent()`. A click on a folder:
  `ContentListClickListener` pushes a `Position(position, objectId, deviceId, title)` on the `Navigator` and `ContentListFragment.populateItemList(true)`
  clears and reloads. Back: `BrowserActivity` asks `BrowserBackNavigation` (pop folder / show servers); `ContentListFragment.onBackPressed()` pops the
  position and reloads with `loadMore(position + chunk, position)`, which scrolls to the row of the folder that was left (`scrollToPositionId`).
- The cause of R3/R4: `populateItemList(true)` empties the adapter (`notifyDataSetChanged`), the focused row disappears, and Android gives the focus to
  the first focusable view of the window, which in landscape is the back button of the left panel.

## The change
1. **`FocusTarget`** (plain Java): `inFolder(reason, restorePosition, itemCount)` gives the row to focus (ENTER: the first row; BACK: the position of the
   folder that was left, kept inside the loaded rows; -1 when the list is empty) and `server(ids, lastId)` gives the index of the server to focus (the one
   that was open, else the first; -1 without servers).
2. **`BrowseContentItemAdapter`** keeps a pending focus intent (set by the click listener for a folder, by the fragment for the first load of a server and
   by `onBackPressed`). `BrowseItemLoadTask.onPostExecute` asks the adapter to `applyPendingFocus()` after the rows were added and scrolled. The adapter
   takes the focus only **in the non-touch mode** (D-pad or no touch screen), computes the row with `FocusTarget`, scrolls it into view and requests the
   focus when its view exists (a row that is not laid out yet is waited for with one `OnChildAttachStateChangeListener`). The intent is used up by the first
   load that ends (also a failed one), so a reload for other reasons (network back, sort, view mode) never moves the focus.
3. **`ServerFocusMemory`** (in memory, null at the start of the process): the id of the server the user opened last. `ServerListClickListener` writes it.
4. **`ServerListFragment`**: when the server list has its rows, and the focus is not already inside it, and it is the non-touch mode, the row of
   `FocusTarget.server(...)` gets the focus (R1: the first server at the start of the process; R5: the remembered one after back). Done once per
   creation of the view (`pendingInitialFocus`), the first time the servers adapter has rows, so a server that is found later does not pull the focus.
5. **`FocusMemoryRecyclerView`** (with the plain `ListFocusMemory`): the content list and the server list remember the row that had the focus and give it back when
   an explicit `nextFocus` link (the buttons of the left panel: down, and right from the last one in landscape) moves the focus to the list. `forgetFocus()` when
   another folder is shown.
6. **Review (R6)** below.

## Rules of thumb used
- Take the focus only when the screen is in the non-touch mode; never from a background reload; one attempt per intent.
- The row index is the position in the *adapter that shows the rows* (the servers adapter sits behind a section header in the top-level page; the
  conversion uses `AdapterPositions`).

## Review of the landscape layout (R6)
See `review.md`.
