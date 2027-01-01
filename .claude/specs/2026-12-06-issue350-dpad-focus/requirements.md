# Issue 350: D-pad (remote control) and TV friendly navigation

Status: IMPLEMENTED (2026-12-06), JVM-tested, and driven with key events and with taps on a Waydroid rig (landscape and portrait) by `tools/dpad-test` (2026-12-31); not tried on a real TV or with a hardware remote control. Issue #350, "d-pad friendly navigation focus in the UI" (reporter: a TV user with a remote control; landscape).
Done earlier for 6.1.0 and not part of this work: the "Play on..." picker starts on OK when a receiver is ticked and is skipped when only one receiver
exists (the choice of the last time was already remembered).

## Problem
With a remote control the focus does not go where the user is working. In landscape (the TV) the content page has a left panel (back, servers, search,
sort and view buttons, folder name, provider and receivers) and the list on the right. After every folder the focus is on the left panel again (the first
focusable view), so the user has to move it to the list each time. The reporter also finds the focus order between the parts (menu, server list, the
options of a row, the bottom status bar) hard to predict: some are vertical, some horizontal.

## Requirements (the reporter's list, 2026-12-02 and 2026-12-03)
- R1. **At the start of the app the focus is on the first visible server** of the server list.
- R2. **Entering a server focuses its first visible content** (its first row), also when the server's root is shown for the first time.
- R3. **Entering a folder focuses the first row** of the folder (the focus is in the list and stays there while the user moves through folders).
- R4. **Back from a folder keeps the focus on the folder that was left** (the row of that folder in the parent folder, which is scrolled into view).
- R5. **Back at the root of a server shows the server list with the focus on the server that was open.**
- R6. (the owner, 2026-12-06) **Review the whole landscape layout** for the remote control: one predictable order between the left panel, the list, the
  bottom bar (receivers, mini player) and the sections of the server list, without surprises.

## Non-goals
- A TV-only layout or Leanback. The layouts stay as they are; what changes is where the focus starts and how it moves.
- Touch behaviour: in touch mode nothing takes the focus (a view that is not focusable in touch mode refuses it), so a phone user sees no change.
- The player screens' own controls (they have their own D-pad handling); only checked in the review (R6).

## Acceptance
- A. The rules that decide *which row* gets the focus are plain Java with JVM tests (first row, the row of the folder that was left, a position that is
  no longer there, the server that was open, the first server when none was open).
- B. The behaviour in the app is described in `design.md` and was checked by reading the code paths and, since 2026-12-31, driven by `tools/dpad-test` on a
  Waydroid rig (keys and taps, landscape and portrait); **it has not been tried on a real TV or with a hardware remote control**.
  The reporter tries it.
