# Design: the classic receivers tab follows FCast and Sendspin (#355)

## What there is

| Piece | Role |
|---|---|
| `ReceiverListFragment` (classic Receiver tab) | lists `upnpClient.getDevicesProvidingAvTransportService()` (this phone, UPnP/OpenHome devices, Snapcast groups, **FCast receivers, Sendspin players**); has `snapcastLive` started in `onResume`, stopped in `onPause` |
| `SnapcastLiveSource`, `FCastLiveSource`, `SendspinLiveSource` | the same shape: `start()` adds the change listener of the hub and calls `hub.pageStarted()` (the discovery gate), `stop()` undoes both; the changes hop to the main thread and are coalesced (300 ms); tested on the JVM with a fake hub |
| `ReceiverLiveUpdates` | starts the three for the new layout's page and for the sheet (`Sources.startSnapcast/startFCast/startSendspin`) together with the status monitor, the group feed and a poller |
| `DiscoveryGate` | counts visible pages per hub; starts the scan with the first page (if the support switch is on), stops it when the last one goes |

## The change

`ReceiverListFragment` gets the two missing sources next to the Snapcast one. To keep the fragment small and the wiring testable, the three are held by one new
package-private class:

```java
/** The live sources of the receivers that the classic receivers tab follows: Snapcast, FCast and Sendspin. Main thread only. */
final class ReceiverTabLiveSources {
    interface Source { void start(); void stop(); }          // SnapcastLiveSource, FCastLiveSource, SendspinLiveSource adapted
    ReceiverTabLiveSources(List<Source> sources)             // for tests
    static ReceiverTabLiveSources forApp(Context, Handler, Runnable onChanged)
    void start();   // starts every source once; a second call does nothing
    void stop();    // stops every source; a second call does nothing
    boolean isRunning();
}
```

- `ReceiverListFragment.onResume`: `liveSources = ReceiverTabLiveSources.forApp(appContext, mainHandler, this::populateReceiverDeviceList); liveSources.start();`
  replacing the `snapcastLive` field and its null checks; `onPause`: `liveSources.stop(); liveSources = null;`.
- The three sources get the **same** `onChanged`, `populateReceiverDeviceList`. A burst that touches two hubs can rebuild twice; a rebuild is a `DiffUtil`-style
  `setDevices(...)` of at most 64 rows, so this is acceptable and not worth a second coalescer. (See the open point on `resetCache`.)
- `forApp` creates the sources the way `ReceiverLiveUpdates.forApp` does (`SnapcastLiveSource.forApp`, `FCastLiveSource.forApp`, `SendspinLiveSource.forApp`), so that the hubs are
  the process-wide ones and the gate counts the tab as one page per hub. Order of start: Snapcast, FCast, Sendspin (as in `ReceiverLiveUpdates.start`); stop in the same order.
- `ReceiverLiveUpdates.forApp` is **not** changed (not to touch the new layout); it keeps its own construction. A later refactor could let it use `ReceiverTabLiveSources`
  too: not in this issue.

## Lifecycle

The tab is a page of a `ViewPager2` (`FragmentStateAdapter`): only the tab on the screen is resumed, so `onResume`/`onPause` of the fragment are the right edges: leaving the tab, the
activity's `onPause` (home, lock) and the layout switch all end in `onPause`. `stop()` gives the page back; the gate stops the scan at once when the last page goes (`DiscoveryGate.evaluate`), and what the scan found stays in the directory
(`discoveryStopped()`: no entry is dropped as stale any more; `FCastDirectory.DEFAULT_GRACE_MILLIS` of 30 s is the time an unconfirmed entry may stay after a *restarted* scan). A callback that arrives after `stop()` is dropped by
each source (`running` flag). The fragment can be resumed twice without a pause in between (activity results): `start()` is idempotent.

## Why not the other ways

- *Start the scan in `TabBrowserActivity.onStart`.* The classic activity then scans on every tab, also when no receivers are shown; the docs and the privacy statement say "while a page with the receivers is open".
- *Make the classic tab use `ReceiverLiveUpdates` and `DeviceSheetAdapter`.* That is the new layout's list (a different adapter, status poll, group feed): "classic stays what it was".
- *Only start the discovery and rely on `onResume` rebuilds.* A receiver that comes while the tab is open would still not appear (cause 2).
- *Put it into `UpnpClient`.* `UpnpClient` has no notion of the visible page.

## Open points to look at while building

- **`populateReceiverDeviceList` calls `IconDownloadCacheHandler.getInstance().resetCache()` at every rebuild.** With live updates the rebuilds are more frequent (announcement floods of mDNS are coalesced to
  one rebuild per 300 ms per source). If the cache reset shows up as flicker or re-downloads of icons, the reset moves to the explicit refresh and the first rebuild. Look at it on a device.
- **Selection in the tab.** `BrowseReceiverDeviceAdapter.setDevices` keeps the selection; a selected receiver that disappears from the list: check that the existing rule (a selected id without a device is dropped, `selectionChanged` of the
  FCast hub remembers it) behaves as in the new layout.
- **Sendspin groups order.** `BrowseReceiverDeviceAdapter` orders the members of a Sendspin group under their leader; a live change of the players re-sorts through `setDevices`: check the order is stable.
- **Hubs created without need.** `forApp` must not create the Sendspin hub's connections when Sendspin support is off: the gate does not start a scan then; `SendspinHub.getShared` is already created in `UpnpClient.attach`.

## Tests (first)

1. `ReceiverTabLiveSourcesTest` (JVM, fakes): `start` starts each source once and in order; a second `start` does nothing; `stop` stops each once; `stop` without `start` does nothing; start after stop works; `isRunning`.
2. `ReceiverTabLiveSourcesForAppTest`-style guard (source guard like the others in `de.yaacc.browser`): `ReceiverListFragment` uses `ReceiverTabLiveSources` and calls `start()` in `onResume` and `stop()` in `onPause`; the file
   mentions no `SnapcastLiveSource` directly any more (so that nobody adds one source and forgets the others). A second guard lists every class that has a `RecyclerView` of receiver rows
   (`ReceiverListFragment`, `ServerListFragment`, `DeviceSheetFragment`) and asserts that each starts all three kinds of sources (directly or through `ReceiverLiveUpdates`/`ReceiverTabLiveSources`): the test that would have caught #355.
3. The existing `FCastLiveSourceTest`, `SendspinLiveSourceTest`, `SnapcastLiveSourceTest`, `ReceiverLiveUpdates*Test` stay green unchanged.
4. A gate test with the real `DiscoveryGate`: two tabs' worth of `start/stop` pairs leave the page count at 0 (A5), using the fake hubs of the live-source tests.

Not unit-tested (reviewed, tried on a device): the fragment itself and `forApp`.

## Manual check (on a device, classic layout)

1. Fresh process (force stop), layout *Classic*, FCast receiver (the FCast desktop receiver or the Android receiver) running: Receiver tab opens, receiver appears (A1). Same for a Sendspin player (an ESP32 speaker).
2. Start/stop the receiver with the tab open (A2). Leave the tab: the discovery report in *Settings > FCast > FCast receivers* shows the scan stopped (A3).
3. Switch *FCast support* off and on with the tab open (A4).
4. Rotate, switch tab ten times, lock and unlock: no duplicate rows, no crash, the report shows one scan.
5. Switch to the new layout and back: unchanged behaviour.

## Docs

`docs/index.md` (FCast: *Finding*; Sendspin: the search sentence; Snapcast already names the Receiver tab of the classic layout): say that the search also runs while the Receiver tab of the classic layout is open;
`docs/tech.md` (classic and new layout): the classic tab follows the three kinds of live sources; `CHANGELOG.md` (Unreleased, Fixed): "FCast receivers and Sendspin players are found and listed in the classic layout (#355)".
