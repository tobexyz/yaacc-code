# FCast receivers are not listed in the classic layout (#355)

Status: spec for the owner to confirm, nothing built. Written 2026-12-14 on the branch `feat/issue355` (from `develop`).

## The report

Issue 355 (sinya13, 2026-12-04, no comments, no labels): "New FCast devices are not displayed in *Classic* mode. After switching to the new interface they
appear and even work when moving back to Classic."

## Analysis (read in the code of `develop`, not yet reproduced on a device)

The classic layout is `TabBrowserActivity` with the tabs (servers, content, **receivers**, players). Its receivers tab is `ReceiverListFragment`.

1. **The classic tab starts no search for FCast receivers.** FCast receivers found by mDNS exist only while a scan runs. The scan is started and stopped by
   `FCastHub.pageStarted()` / `pageStopped()` (a `DiscoveryGate` that counts visible "receivers pages"). Who calls them: `FCastLiveSource`, and that is created only by
   `ReceiverLiveUpdates.forApp`, which is used by `ServerListFragment` (the top-level page of the **new** layout) and `DeviceSheetFragment` (the device sheet / "Play on…").
   `ReceiverListFragment` follows the **Snapcast** groups (`SnapcastLiveSource`) and nothing else: no `FCastLiveSource`, no `SendspinLiveSource`.
   So a classic user who never opened the new layout never has a scan run for the tab, and a receiver that announces itself is never found.
2. **The classic list is not told when the receivers change.** `ReceiverListFragment` rebuilds its rows on the registry events of UPnP (`deviceAdded`,
   `deviceRemoved`), on Snapcast changes and on `onResume`. The directory of the FCast hub (`FCastDirectory.Listener`) is not listened to. Even with a scan running elsewhere
   the tab shows a new receiver only at the next rebuild (a tab change, a UPnP event).
3. **Why the new layout "fixes" it.** The hub is process-wide. The new layout runs the scan and fills the directory; when the scan stops the directory keeps what
   it found (`discoveryStopped()` only stops dropping entries as stale; `clearDiscovered()` runs only when *FCast support* is switched off). The classic tab lists the
   directory when it rebuilds, so the receivers found in the new layout are there, "and even work", until the process ends or the support is switched off.
4. **Sendspin has the same gap.** `SendspinLiveSource` is used only in the places where `FCastLiveSource` is, so Sendspin players found by mDNS are not found by the
   classic tab either (the same two causes). It was not reported (no issue about it is known); it is part of the same fix.
5. **What is fine.** The row of an FCast receiver is drawn by the classic `ReceiverRowBinder` (`FCastRowBinder`, `SendspinRowBinder`); selecting, playing and the volume
   work in the classic tab (the issue says "even work"). The device sheet that the classic layout opens for a shared file uses `ReceiverLiveUpdates` and is fine.
   FCast receivers added by hand or remembered (selected before) are in the directory from the start and are listed.

The documentation already promises what is missing: *FCast support* "searches the local network by mDNS while a page with the receiver list or the list of
FCast receivers is open" (`docs/index.md`, FCast; the same for Sendspin and Snapcast). The classic Receiver tab is such a page.

## Goals

- **G1.** While the Receiver tab of the classic layout is the visible tab, the FCast and the Sendspin search run (if their support switches are on), exactly as on the receivers
  page of the new layout; they stop when the tab is left, the activity goes to the background or the layout changes (the gate stops the scan when its last page goes; what was found stays listed in the directory).
- **G2.** The Receiver tab shows a receiver that is announced, that changes or that disappears while the tab is open, without leaving the tab (the rows are rebuilt,
  the changes of a burst coalesced like in the other lists).
- **G3.** What is listed does not depend on whether the new layout was opened before: a fresh classic-only user sees the FCast receivers and Sendspin players of the network.
- **G4.** The other receivers and the rest of the classic layout stay as they are ("classic stays byte-for-byte what it was apart from fixes"): footer, tabs, selection,
  back behaviour, the Snapcast follow-up.

## Non-goals

- Changing the new layout, the device sheet, the discovery gate or the hubs.
- A permanent background search (nothing runs while no receivers page is visible, by design and by the privacy statement in the docs).
- Showing receivers in the other classic tabs (servers, content, players).
- A new setting.

## Acceptance criteria

- **A1.** Fresh process, layout *Classic*, FCast support on, an FCast receiver on the network that announces itself: open the Receiver tab, the receiver is listed within a few
  seconds (the time of an mDNS answer), without having used the new layout. Same for a Sendspin player with Sendspin support on.
- **A2.** With the tab open, switch an FCast receiver on: its row appears without any other action. Switch it off: it goes (after the grace period of the directory, as in the new layout).
- **A3.** Leave the tab (another tab, the home button, the lock screen): the search stops (the gate stops the scan with its last page; the receivers found stay listed). Come back: it starts again. Nothing runs in the background.
- **A4.** *FCast support* off: no search, no FCast row (receivers added by hand stay stored but are not listed, as today). Same for Sendspin. Switching a support on or off while the tab
  is open is followed (the existing setting listener of the hub tells the directory).
- **A5.** Repeated tab changes leave no leaked subscription: after `stop` the change listeners are removed and a late callback does nothing; the count of pages of the gate returns to its start value.
- **A6.** The existing tests stay green; new tests (see tasks) pin the wiring so that a classic tab that lists receivers can not lose it again.

## Constraints

- Plain JVM tests: a fragment can not be created there, so the logic goes into a small class with the hubs behind interfaces (as `FCastLiveSource`, `ReceiverLiveUpdates` are).
- The callbacks of the sources come on the main thread, coalesced (300 ms); `populateReceiverDeviceList` already hops to the UI thread by itself.
- LAN strings only through `setText`, as the rows do already; no new input.
- Strings: nothing new is expected (no new text). If a hint is wanted, it is in 7 locales.
