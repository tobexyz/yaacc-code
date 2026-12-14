# The Sendspin and Snapcast switches in the classic layout

Status: spec for the owner to decide, nothing built. Written 2026-12-14 on the branch `feat/classic-service-switches` (from `develop`). Asked for by the owner while
testing #355: "the switches for Sendspin and Snapcast are also not displayed in classic mode, right?" (yes).

## What there is

In the **new layout** the first page has a bar at the bottom (`fragment_server_root.xml`): a row **Sendspin** (label, switch, gear), a row **Snapcast** (label, switch, gear) and the row
**UPnP server**. The switches are the *Sendspin services* and *Snapcast services* of the settings: they start and end the player/server of this phone (Sendspin) and the Snapcast server and
client of this phone, and a switched-on service keeps the idle timer from closing the app. The gear opens the settings at the section. A row is shown only while the support of its kind is on
(`SendspinPower.offered`, `SnapcastPower.offered`); the rules and the preference writes are in `SendspinPower` / `SnapcastPower` (pure, tested).

In the **classic layout** the first tab is the same `ServerListFragment`, with `fragment_server_list.xml`: the list, then three lines (the shutdown timer, the UPnP server with its status icons, the
refresh button alone). It has no Sendspin or Snapcast row, so `SendspinSwitchBar.of` and `SnapcastSwitchBar.of` return null and nothing is bound. A classic user changes the two
services only in *Settings > Sendspin* / *Settings > Snapcast*. The code is ready for the rows: `ServerListFragment` is the same class for both layouts, binds the bars in `init`, `onStart` and
`onResume`, and releases them in `onDestroyView`, all null-safe.

It is a **decision, not an accident**: `SnapcastClientSwitchGuardTest.theClassicLayoutIsUntouched` asserts that `fragment_server_list.xml` does not contain `serverListSnapcastClient`
(the general rule of the layout work: "classic stays byte-for-byte what it was apart from fixes"). No reason specific to the switches is written down. The Sendspin row has no such test.

## Why change it

The services are part of using these protocols from the phone: a classic user who wants the phone as a Sendspin player or a Snapcast client has to know that the way leads through the
settings, and has no sign on the first page that a service is running (the new layout shows it, and a running service also holds the app open). The owner noticed the gap while testing.

## Goals

- **G1.** In the classic layout the first tab offers the **Sendspin** and the **Snapcast** switch with the gear, with the same meaning, the same rules (shown only while the support is on) and the same
  code (`SendspinSwitchBar`, `SnapcastSwitchBar`) as in the new layout.
- **G2.** The classic layout keeps working on a 320 dp wide phone, with a larger font, and in landscape: the list must stay usable (see the constraint on height below).
- **G3.** The D-pad reaches the switches in the classic layout like the existing footer controls.
- **G4.** Everything else of the classic layout stays as it is.

## Non-goals

- A new setting; changes to what the switches do; the new layout.
- Moving the UPnP server or the shutdown timer line.

## The one real problem: height

The classic footer is already three lines: the shutdown timer (48 dp min), the UPnP server (48 dp min) and the refresh button (32 dp plus 4 dp top and 10 dp bottom margin), about **142 dp**. Two more
rows of 48 dp (as in the new layout) make it about **238 dp**. A phone in landscape has about 230 dp for the whole page below the tab bar (360 dp screen height minus status bar, toolbar and tabs), so the list
would be squeezed to nothing; in portrait (about 640 dp) it costs a third more of the footer. Both services are on by default, so most users would see both rows. This is why the placement is an
owner's decision (see the options in `design.md`).

## Acceptance criteria (for the option the owner chooses)

- **A1.** Support on, classic layout: the switch(es) are on the first tab; the state matches the settings; switching writes the same preferences as in the new layout (`SendspinPower`, `SnapcastPower`)
  and the service follows (the existing listeners).
- **A2.** Support off: the row is gone (no space used). Coming back from the settings updates it (`onResume`).
- **A3.** The gear opens the right section of the settings.
- **A4.** 320 dp wide, font scale 1.3 and landscape: nothing overlaps, the list has at least a few rows visible (to be measured on a device or in the layout preview).
- **A5.** TalkBack: each switch is labelled (content description), the state is spoken; D-pad focus order top to bottom.
- **A6.** The guard tests are changed together with the layout: the classic layout must contain the rows (the old "untouched" test is replaced by one that says the opposite and why).
