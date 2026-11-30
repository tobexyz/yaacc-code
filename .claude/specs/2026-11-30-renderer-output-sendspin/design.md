# Renderer output: this device, a Snapcast group, or Sendspin (#325)

Status: design for the owner to confirm, nothing built. Asked for on 2026-11-30 ("source" should be "output", with this device, the Snapcast groups and Sendspin).

## What there is

The renderer of the app (UPnP/OpenHome) already has an **output** setting (`settings_renderer_output`, titled *Output*): *This device* or *Snapcast group (audio only)* with the chosen group (`settings_renderer_output_group`). The OpenHome *Source* list that a control point (another YAACC phone, Home Assistant) sees is the same choice (`RendererOutputSources`: one source "this device" and one per Snapcast group; choosing a source writes the two preferences). Another YAACC phone shows that list in the sheet of the renderer's card, titled *Source* (`openhome_source_title`).

## Wanted

1. The sheet says **Output**, not Source (the words of our own screens; control points of other makers keep the protocol's word).
2. A third kind of output: **Sendspin**. The renderer then plays audio into a Sendspin player, or into a group of players that this phone's hub leads, as the "Play on" list does. This is also the answer to "play a song from B on the server of A": B chooses A's renderer and sets its output to a Sendspin group; A fetches the song and its server streams it.

## Design

- Preferences: `settings_renderer_output` gets the value `sendspin` next to the two it has; new `settings_renderer_output_sendspin` holds the receiver id of the target (a player, or the leader of a group; members are not listed, as in the "Play on" picker).
- Source list (`RendererOutputSources`, pure): "This device", one "Snapcast group: name" per group, one "Sendspin: name" per player or leader known to this phone's hub (only while Sendspin support is on). The list is built at every call, as today, and a choice is checked against the targets of now (a target that is gone is refused with nothing written, as for a group).
- Playing: the renderer creates a `SendspinPlayer` for the target, as it creates the Snapcast player for a group. Audio only (no pictures, no video), as for Snapcast; this phone stays silent unless the target is its own player card.
- Security: the stream to a Sendspin player is encrypted (the Snapcast feed is not) and the usual rules of the player apply (pairing or the approval of the operator); no new access setting.
- Settings screen: the output list gets *Sendspin*, and a line to choose the target (a picker of the targets, like the group picker).
- Errors, in the style of the Snapcast ones: no target chosen, target gone, Sendspin support off (the output falls back to this device and says so).
- Texts in 7 locales, tests first for the source list, the choice and the refusal; guard test for the screen; docs and changelog.

## Not in this

- Feeding a Sendspin server from another device by pushing audio (the `source` role): dropped by the owner earlier. A device that wants to play on a phone's server asks that phone's renderer to play a song (feed by reference).

## Status 2026-11-30 (owner: build the renaming and add the Sendspin groups to the list)

Built: `SnapcastRendererOutput` (mode `sendspin`, `settings_renderer_output_sendspin`, decision without waiting, `NO_SENDSPIN_CHOSEN`/`SENDSPIN_GONE`), `SnapcastRendererSources` (kinds `SENDSPIN` and `UNAVAILABLE_SENDSPIN`, `SendspinRef`, names `Sendspin: <name>`, tokens `sendspin-<hash>`), `RendererOutputSources` (list and choice), `SendspinHub.outputTargets()`, `AndroidOutputSources` (follows the hub), `PlayerService` (`createRendererSendspinPlayer`, the lookup of the renderer's player), the settings screen and the texts in 7 locales; the OpenHome sheet says *Output*. **Left out:** the routing of the renderer's volume to the Sendspin target (`OutputRoutedVolume` still knows only the Snapcast group). Not tried on a phone.
