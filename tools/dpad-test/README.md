# D-pad (remote control) test

Drives YAACC with key events only and reads the focus from the UI tree (`uiautomator dump`). It checks the requirements of
`.claude/specs/2026-12-06-issue350-dpad-focus` (issue 350): R1 first server focused at the start, R2 entering a server focuses its first row,
R3 entering a folder focuses its first row (R3b: and the next level), R4 back keeps the focus on the folder that was left, R5 back at the root
of a server shows the server list with the focus on that server. Then, with the argument `all` (the default), **R6** the focus order of the server list and the content
list: every key keeps a focus, and every focusable view of the screen can be reached by the four keys (a graph search: each key is tried at each view,
the printed table shows where each key leads). **A1-A3** the action bar (title bar): up from the content reaches it, left/right moves between its buttons,
down leaves it again. **The players.** *Image viewer* (P0-P2, P5): the keys reach the play button of the first row, OK opens the viewer, the arrow keys are used by it and it stays open
(the viewer has no view that takes the focus; the paging by left/right is checked by the JVM test `ImageViewerKeysTest`, the dump cannot tell the pictures apart),
back shows the list with the focus on the row that was played. *Music* (P0, M1-M6): OK on the play button starts the playback and shows the **mini player** at the
bottom of the list (the full screen of the music player opens from the notification, not from the list): down from the list reaches it, right moves through its
buttons and never loses the focus, OK on play/pause switches it, down leaves it; the test stops the playback at the end. Screens that open full screen are
checked with P2, P1b and R6 (focus on a control, every control reachable).

Arguments: `classic` (the classic layout with tabs, see below), `req` (R1-R5 and A1-A3), `bar` (A1-A3 only), `players` (P0-P5; the folders come from `DPAD_IMAGE_PATH` and `DPAD_AUDIO_PATH`, default
`Photos/All Photos` and `Audio/All Audio` of the example server of `rig/`; `DPAD_PLAYERS=image` or `=audio` runs one of them), `all`.
`DPAD_EXPLORE_STEPS` (default 150) limits the key presses of one graph search, `DPAD_LIST_TIMEOUT` (default 240 s) the wait for a listing of a slow server.

Two setups: **A. Waydroid and the example media server in Docker** (below), **B. an Android emulator and the own UPnP server of the app** (further down).
Python 3 and `adb` on the host are all the script needs.

## A. Waydroid + example media server (Docker)

`rig/` is a UPnP/DLNA media server ([Gerbera](https://gerbera.io) in an Ubuntu image) with example content that it makes itself: 24 tagged FLAC tracks of 3 minutes
(3 artists x 2 albums x 4 tracks; they were 2 seconds long at first: the play/pause button of the mini player went Play, Pause, Play before the test looked. A rig that
was started before has the short ones in its volume: `docker compose down -v && docker compose up -d --build` makes new ones), 18 pictures in 3 folders, 3 short videos. Gerbera's virtual layout gives folders in folders with a list that has to scroll:
*Audio* (Albums, Artists, Genres, Year, ...), *Photos*, *Video*, *PC Directory*, *Recently Added*.

1. **Waydroid session first** (the interface `waydroid0` exists only while it runs): `waydroid session start`, then `waydroid show-full-ui`.
   The host firewall must let the container talk to the host: with ufw `sudo ufw allow in on waydroid0` (SSDP is UDP 1900, the server is TCP 49152).
2. **Media server**: `cd tools/dpad-test/rig && docker compose up -d --build` (host network, serves on `waydroid0`; `IFACE=wlan0 docker compose up -d` for another
   network). It makes the media on the first start. Check what it serves, without Android:
   `python3 -I browse.py http://<host ip on waydroid0>:49152 2` (the host side of the bridge is usually `192.168.240.1`).
3. **App**: build the debug APK (`./gradlew :yaacc:assembleDebug`) and run `./waydroid-setup.sh ../../yaacc/build/outputs/apk/debug/yaacc-debug.apk` from
   `tools/dpad-test` (connects adb to the container, installs the APK, switches off animations, lets the app run in the background, grants the notification
   permission; `DPAD_WM_SIZE=1280x720` sets a landscape screen if the window is portrait). It prints the two `export` lines for the next step.
   If adb says *unauthorized*: Android asks *Allow USB debugging?* in the Waydroid window (full UI); tick *Always allow*. If no dialog shows, run the script
   with `WAYDROID_PUSH_KEY=1` (it appends `~/.android/adbkey.pub` to `/data/misc/adb/adb_keys` in the container with `sudo waydroid shell`).
4. **Run**:

        export ANDROID_SERIAL=192.168.240.112:5555 ADB=$(command -v adb)      # as printed by waydroid-setup.sh
        DPAD_SERVER="D-pad test" DPAD_FOLDER=Photos python3 dpad_test.py all

   The app finds the server by SSDP; the script waits up to 150 s for it (`DPAD_START_TIMEOUT`). `DPAD_SERVER` is a part of the name of the server to open
   (default: the first server), `DPAD_FOLDER` a folder of the first level (default: the first of Photos, Images, Audio, Music that the server has, else the first row; `Audio` on the rig goes deeper).

What was tried when this was written (no Waydroid and no Docker daemon were available): the server logic of `rig/` (`entrypoint.sh`, `make-media.sh`, Gerbera
2.0.0 of Ubuntu 24.04, its tree as printed by `browse.py`) ran natively on a computer; the changed test script ran R1 on an emulator with the own server of the app.
**Not tried:** the Docker image build, the compose file, `waydroid-setup.sh`, discovery over `waydroid0`, and R2 to R5 with the changed script and with Gerbera.
If the app does not see the server: `docker compose logs media-server` must say *Server bound to: 192.168.240.1:49152*, and `adb shell ping 192.168.240.1`
must work (the container's view of the host).

## B. Emulator + the own server of the app

1. An emulator or a device in landscape. A small screen is quicker: `adb shell wm size 960x540; adb shell wm density 160`.
   An emulator without hardware acceleration is slow (the whole run takes about 7 minutes); the script waits for the screen.
2. Install the debug APK, grant the storage permissions and put a few media files on the device (`/sdcard/Music`, `/sdcard/Pictures`, `/sdcard/Movies`);
   `rig/make-media.sh <dir>` makes example files. The folder named in `DPAD_FOLDER` (default `Images`) must have sub folders; with the test media of the first
   run `Music` was empty and `All images` too, so R3b (the second level) was skipped.
3. In the app: switch on *UPnP server* on the first page, and in the settings of the local server *Provide content* (key `local_server_provider_chkbx`).
   The own server then shows up as *YAACC* in the list of servers (discovery by multicast does not cross the NAT of an emulator).
4. Run: `ADB=$ANDROID_HOME/platform-tools/adb ANDROID_SERIAL=emulator-5554 python3 dpad_test.py all`

The exit code is the number of failed checks. The first key of a run is sent on the home screen so the app starts in the non-touch mode, like a remote
control user would see it. The script force-stops the app at the start and presses *Allow* on the system dialog that asks to run in the background.

## First run (2026-12-26, emulator API 28, landscape 960x540, setup B)

Before the fixes of commit d9ffc056 R1, R2 and R5 failed (focus on the refresh button of the servers header, no focus in a server, focus on the refresh
button after back); after them R1 to R5 pass (R3b skipped). Not a replacement for trying it with a real remote control (task 7 of the spec).

## Modes

`req` (R1-R5 and the action bar), `bar` (the action bar), `players` (the player screens), `crawl` (only the two crawls R6/R6r of the server list and the content list; the quick way to try the fast looks), `fastlooks` (about half a minute: could the crawls use the fast looks? if not, why, with the lines of the `dumpsys` output that explain it), `all` (everything), `portrait` (everything, on a portrait screen), `classic` (the classic layout), `local` (the server of the app itself, see below), `touch` and `touch-portrait` (the same server with a finger only: taps and swipes, see below).

## The local server and the remote player: `python3 dpad_test.py local`

Needs no media server on the network: the server of the app itself is the server, and the app's own receiver plays the remote receiver. First the example media of `tools/example-media` is made and pushed to the device (`/sdcard/Music/YAACC-example`, `/sdcard/Pictures/YAACC-example`), the permissions are granted and the media store is scanned (`DPAD_NO_PUSH=1` skips this when it is there already). On the phone itself a listing is waited for `DPAD_LOCAL_LIST_TIMEOUT` seconds (default 60) instead of `DPAD_LIST_TIMEOUT`, and every folder opened prints the rows it showed. Then:

| check | what it asks |
|---|---|
| L1, L2 | the keys reach the settings button of the local server on the server list, OK opens the server control screen |
| L3, L4-* | a focus on the screen to start with; the keys reach `serverOnOff`, `providerEnabled`, `receiverEnabled`, `proxyEnabled`, `filterEnabled`, `mediaStoreRescan` (those the screen has) |
| L5-start, L5-off, L5-on | OK on the server switch turns it on (when it was off), off, and on again (the server is on at the end; `DPAD_SWITCH_WAIT` seconds, default 40, for each change) |
| R6-server-control, A1-A3-server-control | the crawl of the screen (no key loses the focus, every view can be reached) and the action bar |
| L6 | back shows the server list with a focus |
| P0-local-music, M1-M6 | the first track of the local server (found by its whole name, `DPAD_LOCAL_SERVER`, default `=YAACC`: a server on the network can have YAACC in its name; `DPAD_LOCAL_AUDIO_PATH`, default `Music/All`) plays on this device, the mini player and its keys |
| L0 | before it all the keys switch the local server, its content directory and its media receiver on and select the folders the example media lies in (Music and Pictures) in the tree of the server control screen (these keys go by UI dumps, the fast look of the app has no names for the rows of the tree; when a row is not found the rows on the screen are told); at the end all of it is put back as it was found. A server shows nothing from a folder it does not share: without this `Music` on the local server opens as an empty folder, which the test says ("opened but shows no rows") |
| L7, L8 | the keys reach the play button of the first row; OK on it opens the receiver picker ("Play on…", shown when more than one receiver is known, which is the case when the media receiver of the app is on), it lists the own receiver (`DPAD_OWN_RECEIVER`, default `YAACC`, the name of the local server; it may take `DPAD_RECEIVER_WAIT` seconds, default 60), the keys tick it and not this device, OK plays to it |
| L10, L11 | the mini player shows, OK on it opens the remote player screen |
| P1b/P2/P3/A*-remote-player | the controls of the remote player (play, pause, stop, next, previous, mute, volume), a focus, the crawl, the action bar |

At the end the playback is stopped. If the picker does not list the own receiver the pick is cancelled and the remote player part ends with a failed L8. In every part that plays (the rig servers too) the picker is answered by the keys with this device (`DPAD_THIS_DEVICE`) only; the check `PK-<player>` says whether that worked (it is not there when the app asks nothing). **Written without a device**: the logic is tested by `selftest.py` against a simulated app (every check passes on a screen that works and each fails on a screen that has the fault); the real screens may need the ids or names adjusted after the first run, the output says which.

## A touching user: `python3 dpad_test.py touch` (and `touch-portrait`)

The same local server and the same example media as `local`, but no key is used for the checks: the test taps the middle of the views it reads from the UI dump (`input tap`) and swipes up in the
biggest view that scrolls (`input swipe`, `scrollable` in the dump) when a view it needs is not on the screen (at most 8 swipes). The setup is the one of `local` (**T0**: the example media is
pushed, the server, its content directory, its media receiver and the folders Music and Pictures are switched on by the keys; they are put back at the end), the rest is a user with a finger:

| Check | What it says |
| --- | --- |
| T1 | a tap on the card of the local server (`DPAD_LOCAL_SERVER`, default `=YAACC`) opens it: its first level lists rows |
| T2 | taps on the folders of `DPAD_LOCAL_AUDIO_PATH` (default `Music/All`) open the list of tracks; a row has a play button |
| T3 | after the taps no view shows a focus and the window is in the touch mode (`ui.window_touch_mode()`; "not False": a system that does not say it does not fail the check): a phone user sees no change |
| T4 | a tap on the play button, a tap on the box of this device (`DPAD_THIS_DEVICE`) in the picker "Play on..." (only when it is not ticked) and on OK start the track: the mini player shows (no picker: the app plays at once) |
| T5 | a tap on play/pause of the mini player switches it, a second tap switches it back; the playback is stopped by a tap on stop |
| T6 | a tap on the settings button of the local server opens the server control screen |
| T7-serverOnOff, T7-proxyEnabled | a tap on the server switch and on the box of the media proxy changes each, a second tap changes it back (the settings are as they were) |
| T8 | a swipe up scrolls the server control screen (not decided when nothing on it scrolls: all of it fits) |
| T9 | back shows the server list again, still without a focus |
| T10 | the first arrow key after touching puts a focus on a view: a user who takes the remote control after the finger |

`touch-portrait` runs the same on a portrait screen (the screen size is turned and put back like in `portrait`). Not in it: the player screens with a finger (gestures of the image viewer, the seek bar of the music
player), a long press, and a second finger. The logic (every check passes on a simulated phone that works and each fails on one that has the fault, the setup and its restore) is tested by `selftest.py`;
**what the real app does is not known yet**: a first failure of T3 or T8 can be a wrong guess about the views (a view that keeps a focus in the touch mode, a list that does not report `scrollable`).

## Portrait: `python3 dpad_test.py portrait`

The same checks as `all` (R1-R6, the action bar, the players) on a portrait screen. The test turns the screen by its size, `wm size <short>x<long>`, which every device and emulator knows (no rotation setting, no root); a screen that is portrait already is not touched. The app is started again, and the check O1 says whether it is shown higher than wide (if not, nothing else runs). At the end the size is put back: `wm size reset`, or the override that was set before (if the run is killed: `adb shell wm size reset`). Checks that were written for a wide screen (the server found by its place, `LEFT`/`RIGHT` through the cards) may need changes after the first portrait run; their output says which.

## The classic layout (tabs): `python3 dpad_test.py classic`

The browser has two layouts, a setting of the app (*Settings > Appearance > Layout*: new, or classic with the tabs *Servers, Content, Receivers, Players*). The modes `req`, `bar`, `players`, `crawl` and `all`
test the new one. Every mode chooses its layout itself **in the Settings screen of the app, with taps, like a user** (menu button, *Settings*, the *Appearance* row of the list of the features, the *Layout* row, the choice), so it
works the same on Waydroid, an emulator and a real device, with a debug or a release build, rooted or not (no `run-as`, no file access). It reads the layout the row showed before and
puts it back at the end. The texts are the English ones of the app; for a device in another language set `DPAD_TEXT_MENU` (the content description of the menu button),
`DPAD_TEXT_SETTINGS`, `DPAD_TEXT_APPEARANCE`, `DPAD_TEXT_LAYOUT`, `DPAD_TEXT_CLASSIC`, `DPAD_TEXT_NEW`. `DPAD_LAYOUT_BY_HAND=1` leaves the setting alone (then `classic` only checks, in C0, that the layout is the classic one).
The device: `ANDROID_SERIAL` if set, else the only device `adb devices` lists (a Waydroid needs `adb connect <ip>:5555` first). An unknown mode is an error.

| id | what it checks |
|---|---|
| C0 | the app starts in the classic layout (`TabBrowserActivity`); the run stops here if it does not |
| C1 | the tab bar has four tabs |
| C2 | UP from the page reaches the tab bar (the tabs take the focus) |
| C3-*tab* | LEFT/RIGHT reaches every tab and OK selects it (the selected tab changes) |
| C4-*tab* | after OK on a tab the focus is not lost: it stays on the tab bar, or goes on into the page by itself (the content tab does that on purpose; told as INFO) |
| C5-*tab* | DOWN from the tab bar goes into the page of the tab (skipped when the page has nothing that takes the focus) |
| C-R2 .. C-R4b | entering a server, entering a folder and back, like R2-R4b of the new layout (no R1: the classic layout is not asked to start on a server; no R5: the root of a server has no server list to go back to) |
| A1-A3-classic-server-tab, -content-tab | the action bar (UP passes the tab bar first) |
| R6-classic-*tab* | the focus order of the server, receiver, player and content tab: no key loses the focus, every focusable view can be reached |

Not in it: the players (image viewer, mini player) in the classic layout. **Written without a device**: the logic (the walk, the tab bar from a UI tree, the preference,
the checks against a simulated tab bar) is tested by `selftest.py`; what the real classic screen does is not known yet, so a first failure may be a wrong guess of the
test (for example a tab class `uiautomator` names differently: C1 then prints the tabs it found) as well as a fault of the app.

## Touch mode (why R1 is skipped on Waydroid)

Android has a *touch mode*: after a touch or a mouse click no view shows a focus, and a window starts in it when the system's image says so (a phone image does,
a TV image does not). The keys work in it: the first key press leaves the touch mode and puts the focus on a view. What differs is **where**: the system takes the first
focusable view of the window by position, not the view the app chose (the app asks for the focus on the first server, but a view that is not focusable in the touch mode
refuses it). R1 ("at the start the focus is on the first server") can only be judged in the key mode, which is what a TV or a remote control box has; Waydroid starts in the
touch mode after every start of the app, so R1 is skipped there and the test prints, as INFO, where the first key press put the focus.

## Why a run is slow, and the time report

Every step of the crawl costs three things on the device: a key press (`input keyevent` starts a program on the device, about half a second), a look at the screen
(`uiautomator dump` starts another and reads the whole view tree, one to three seconds) and a pause of the script (`DPAD_PAUSE_SCALE`). The crawl of the content list took 278
key presses with a look after each. Since this version a way over keys that are already known is **one call and one look** (it is told when the focus is not where the way should end;
`DPAD_WALK_GAP=0.3` puts a pause between the keys of a way for a list that scrolls), and at the end the run prints **how long each kind of work took** (count, total, each), so the next run shows
where the time goes instead of a guess.

**Fast looks.** The look after each key of a crawl (R6, R6r) only needs to know which view has the focus. Since this version the crawl reads that from `dumpsys activity top`, which prints the view
hierarchy of the app (`class{hash flags state l,t-r,b #id name}`, one line per view, bounds relative to the parent) (a block per activity; the one with `mResumed=true` is taken; the first line is `DecorView@hash[Activity]` without flags) and takes a fraction of the time of a UI dump. Before a crawl starts, the run
**checks that reading against one UI dump of the same screen**: same view with the focus, and every focusable view of the dump is in the hierarchy at the same place. Only if both agree the crawl uses it
("fast looks: the view hierarchy of the app" in the output); else it prints the reason ("fast looks off: ...") and every look is a UI dump as before. A look that gives nothing falls back to a UI dump, too. The checks of
the other kinds (C1, C2, ...) keep reading UI dumps.

**No fixed pause in the crawls.** With the fast looks on, the crawl does not wait a fixed time after a key. It looks again and again until the focus has changed (or, for a walk, is on the view the walk should end on)
and was the same on two looks in a row, at most `DPAD_LOOK_MAX` seconds (default 0.4; a key that moves nothing costs that much), with `DPAD_LOOK_GAP` (0.03 s) between the looks. With UI dumps the pauses
stay. The pauses of all other steps are the numbers of the script times `DPAD_PAUSE_SCALE`, which is **0.25** now (it was 0.4; the numbers were chosen for a slow emulator; `1` gives them in full). `DPAD_FAST_LOOK=0` switches the fast looks off.

**The checks outside the crawls (R1-R5, the action bar, the players)** use the hybrid look: the focus and the layout come from the view hierarchy (0.04 s), the texts (row names, titles) from the UI dump that first showed the screen. A UI dump is taken when the screen is new (every OK, back, home or menu key makes the screens new), when no view has the focus, when another window is in front (a popup, another activity), when the UI dump shows a focusable view or a text that the hierarchy does not, and for every 20th look as a comparison (`DPAD_LOOK_CHECK_EVERY`, 0 = never). Two differences in a row switch it off for the rest of the run, with a message that says why. A text that changes in place (the play button) is not seen by it, so the step that needs such a text takes a UI dump. `DPAD_FAST_LOOK=0` switches this off too.

**The fast looks are watched while the crawl runs.** The first check needs a view with the focus in the UI dump (the crawl presses a key first in the touch mode), because "no focus" on both sides proves nothing.
During the crawl a look that shows no focus is confirmed by a UI dump (a lost focus is what the test reports as a fault), and every `DPAD_FAST_CHECK_EVERY`-th look (default 25; 0 = only the ones without focus) is compared
with one. If they disagree the UI dump is right: the output says `fast looks off from here: ...` with the views of both readings and the lines of the hierarchy output for the focused view, and the crawl goes on with UI dumps.

## The test of the test: `python3 selftest.py`

No device needed. It runs the walk of the focus graph against simulated screens (a grid, keys that get lost, a lost focus, a limit, the touch mode), the reading of the tab bar
from a UI tree, `select_tab` and the whole classic run against a simulated tab bar (every check passes on a screen that works, and each fails on a screen that has the fault), and the
change of the layout setting; the mutants of these functions are caught.

The server list grows with every receiver and player the app knows (two keys per card, RIGHT and DOWN); the keys to the settings button of the local server may take up to 120 presses. A view is the same only with the same texts: a list that scrolls under the focus keeps the bounds of the focused view, and a key that moved the list is not a key that did nothing. When they do not reach it, the message names the keys and the view the focus ended on.

When the keys do not reach a view (`reach`), the failure shows the last keys, the view the focus ended on and the views it went through; if the focus comes back to the same view three times it is a circle and the search stops at once. For the settings button of the local server (L1) the button is then tapped (`adb input tap`), so the checks of the server control screen (L2-L6) still run; L0/L1 stay failed.

### When the keys do not reach a view

A failure of `reach` (L0, L1 and the like) says after how many keys it stopped (the last keys), the view the focus ended on, whether it went round in a circle, the views the focus went through (one name after the other) and, at the end, **the views that take the focus on the screen** as `id[left,top][right,bottom]` (the one that has the focus marked `*`): that is what the focus search of Android has to choose from, so a view that is on the screen but missing in the list takes no focus, and one that is there but never reached is not the next one in any direction.

If the settings button of the local server is not reached, the test taps it and goes on. A tap puts Android in the touch mode, where no view shows a focus and the app puts none: L3 (a focus on the server control screen to start with) and L6 (back shows the server list with a focus) are not decided then; L6b only asks that the server list is back.

L3 is also not decided when the server control screen opened by the keys has no focus and its window is in the touch mode (`ui.window_touch_mode()`, from `dumpsys activity top`): a new window starts in the touch mode the system has, also after keys on the screen before (the rig, a phone with a touch screen), and in the touch mode Android gives no view the focus, `requestFocus()` has no effect. The first key puts the focus on the first view; L4 checks that. A screen with no focus in the key mode, or when the system does not say, still fails L3. **P2 (a focus on a player screen to start with) follows the same rule**: the screen of the remote player (`AVTransportPlayerActivity`) opened from the mini player has no focus on the rig either, because its window starts in the touch mode; P2 is then not decided (the output says so), and a window in the key mode without a focus still fails it. The crawl that follows starts with a key, which puts the focus on a control.

