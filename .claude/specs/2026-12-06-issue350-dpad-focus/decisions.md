# Decisions: D-pad focus (issue 350)

- **D1 Keep the layouts, move the focus.** The reporter proposed exactly this ("keep the UI as it is, and change where the focus starts"). A TV layout is
  a separate, larger task.
- **D2 Non-touch mode only.** `requestFocus()` on a row that is not focusable in touch mode returns false anyway; the code also checks
  `isInTouchMode()` so that nothing is scrolled for nothing.
- **D3 A focus intent is set by the user's action and consumed by the load that follows** (a folder click, back, opening a server). Everything else that
  reloads a folder (network restored, sort, view mode, a server that reappears) leaves the focus alone.
- **D4 The server to focus is remembered in memory only.** At the start of a process the first server gets the focus (the reporter's wish), later the
  one that was open. The provider device that UpnpClient keeps is not used: it can survive from an earlier run.
- **D5 Back from a folder focuses the folder that was left**, not the first row: the position is the one the Navigator keeps for the folder.
- **D6 Not changed for 6.2.0:** the focus order between the parts of the screen is reviewed in `review.md`; changes there are listed in `tasks.md`.
