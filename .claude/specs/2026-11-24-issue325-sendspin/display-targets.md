# Display targets: a device without the player role is linked and played to like any other (task 11.18)

**Status: S1 to S3 built on 2026-12-13 (JVM-tested: `GroupFormatTest`, `PcmStreamerWithoutAudioTest`, `DisplayClientsTest`), S4 (texts of the cards) open; not tried with the ESP32.** Starting point: the first run of the ESP32 visualizer (`tobexyz/esp-musicvisualizer`) against the YAACC
server showed that a device with only display roles (visualizer, cover, colour, metadata) is half a citizen of the receiver list.

## What happens today (read in the code, 2026-12-13)

- `HubConnection.decide()` routes a hello with **no player role** to the display path only if it lists the controller, the visualizer or the source role
  (`!h.supportsPlayer() && (controller || visualizer || source)`). A client with only the cover, colour or metadata role ends in `UNUSABLE`.
- That display path opens the session with `ControllerHost.open(...)`: **no pinned group**, so the session follows `ControllerLogic.cycle(groups).get(0)`:
  the group that started last, anywhere on the phone. With several displays all of them start for every play, also those in another room.
- `SendspinHub.link()` takes the PCM rates of every member and refuses with `NO_COMMON_FORMAT` (the toast "no audio format in common") if there is no rate that
  all have; a display has no rates (`HubConnection.supportedRates()` is empty without the player role). `groupRateOf()` is 0 for a group with such a member.
- Playing to a display as the target: `PlayerService.createSendspinPlayer` needs `sampleRateOf(...) > 0`, so it ends in "not ready"; the leader of a group
  with a display member (if one existed) could not play either (rate 0).

## Requirements (owner, 2026-12-13)

- R1 **One card for every Sendspin device**, whatever roles it offers. Roles differ in what they do, not in how they are handled. (Role icons on the card
  are possible later; not now.)
- R2 **Play to a display directly.** In the receiver sheet the display can be ticked together with other devices (for example a UPnP renderer); the content
  is played to each. The display is not synced with the others (it does not matter for a visualizer or a cover). Whatever the roles of a device, playing to it
  creates a player object with an internal PCM sink; **the internal server decides what is sent to a device by the roles it offers**: audio to a player role,
  the analysis to the visualizer role, title and cover to the metadata and artwork roles, colours to the colour role.
- R3 **Linking works for every device.** A display can be linked to a leader: it then follows that group.
- R4 **A display that is neither linked nor played to shows nothing** (today it follows whatever plays: removed). Several displays in several rooms start only
  when they are linked to or played to.
- R5 **Groups are not persisted** (unchanged, G-decision of `groups.md`).
- R6 **The PCM constraint** (16 bit, two channels, a rate that all share) **applies only to members with the player role.** A group without any audio member has
  no rate to agree on: the rate of the analysis is the default 48000.

## Design

1. **Roles in the hub model** (`HubConnection`): `hasPlayerRole()`; `decide()` sends every hello without the player role but with a display role
   (`supportsDisplay()`: metadata, artwork, colour, visualizer) or the controller or source role to the display path (the cover/colour/metadata-only client is no
   longer `UNUSABLE`). `GroupFormat` is fed only the rates of the members with the player role; no audio member: `GroupFormat.DEFAULT_RATE` (48000).
   `SendspinHub.link`, `groupRateOf` and `SendspinPlayer` (members taken into the streamer) follow that rule; `needsPairing` still applies to every member.
2. **Attachment** (`HubConnection.decideController`): a client that has display roles and **no controller role** is opened with
   `ControllerHost.openDisplay(channel, hello, groupSource::groupId, activity)`, the same pin that a player with display roles has (its leader's group, its own id
   while alone). A group with no app player behind it plays nothing, so the display shows nothing (R4). A client with the controller role keeps the automatic
   choice (it controls, as before).
3. **Play to a display is the same flow as play to a speaker** (owner, 2026-12-13: "everything else stays the same"). What a device receives is decided per connection by its
   roles, not by the group: audio chunks go through the group's `PcmStreamer` to the members that were added to it (the ones with the player role); title, cover, colours and
   the analysis go through the display session of each connection, pinned to its group (design 2), the analysis from the tap of the group's audio (`hub.groupTap`). So a play to
   a display (or to a group of displays) is a group with no audio member: the same player object, the same internal PCM sink and tap, the same real-time pacing (the
   streamer paces by the clock and the lead of its members, which is 0 without an audio member). Only the places that assumed a speaker change: `PlayerService.createSendspinPlayer`
   (no rate gate for a device without the player role: the rate is the default), `SendspinPlayer.streamerFor0` (a leader without the player role is not refused, it is
   not added as an audio member), `SendspinHub.link` and `groupRateOf` (design 1). Metadata, cover and colours of that play reach the display through its group id
   (`HubPlaybackBridge` lists the group by the device id).
4. **UI**: the link sheet lists every device (no format check for a non-audio member); the card text of a device without the player role says what it does like the
   others ("linked to ...", "playing ..."); no "no usable format" for a display.

## Slices (each tests first, JVM)

- **S1** roles and rates (and the rate gates of S3): `GroupFormat`/`HubConnection`/`SendspinHub.link`/`groupRateOf`; the cover/colour/metadata-only hello is served. Tests: a group of one
  player and one display links and has the player's rate; a group of displays only has the default rate; a display alone is not `UNUSABLE`; two players with no
  common rate still refuse.
- **S2** attachment: the pin for displays without the controller role. Test (hub with a fake visualizer-only client, the existing end-to-end harness): unlinked
  display gets no stream while a group plays; linked to the leader it gets the stream of that group; unlinked again it stops (`stream/end`); a second display in
  another group is not started.
- **S3** (folded into S1 and S2, no different case): the rate gates of `PlayerService` and `SendspinPlayer` for a device without the player role. Test: tick a display and another
  target; the display gets the analysis, title and cover of the played track; a display-only leader needs no rate; one test that the tap's timestamps are paced in real time
  with no audio member (frames go out a lead ahead of the time they are heard; a visualizer's buffer holds about a second).
- **S4** UI texts and the link sheet; docs, CHANGELOG, strings in seven languages.

## What was built (2026-12-13)

`GroupFormat.groupRate` and `DEFAULT_RATE`; `HubConnection.hasPlayerRole()`/`audioRates()` (null for a device that said it has no player role), `decide()` serves every
hello with a display role, `decideController` opens a display without the controller role with `ControllerHost.openPinnedDisplay` (pinned to `currentGroupId`, declares the
playback activity itself: the `declaresActivity` flag of the session); `SendspinHub.link`/`groupRateOf`/`sampleRateOf`; `SendspinPlayer.streamerFor0`/`keepGroup` (a display is no
audio member; a display leader gets a `PcmStreamer.setWithoutAudio(300 ms)` group: the streamer is not failed for want of a member, paced by the clock with that minimum lead so
that a visualizer gets its data ahead of time); the mute of a group reaches only speakers. Found on the way: a streamer without a member failed at its first chunk and counted a
display leader as "no rate".

## Decision pending: how a client with the controller role is attached (owner, 2026-12-13: test in real examples, then decide; for now as is)

Today (`HubConnection.decideController`): a client with display roles and **no** controller role is pinned to the group of its link (R4); a client **with** the controller role keeps
the automatic choice (the group that plays, `switch` cycles), as do clients that dialled the phone's own server (no link to follow). Reason: a controller steers, so it has to see
and choose groups (a pure remote control has no group of its own); the visualizer of a controller follows the controller's attachment (V4). It breaks the rule "all roles behave the
same", so it is provisional. The alternative: everybody starts pinned to the group of its link (or its own) and a controller moves with `switch`; a remote control would then start
with nothing.

Real-world cases to run (write the result next to each, then decide):

1. ESP32 alone, not linked: play on this phone's own player and on a Sendspin speaker. Expected: the strip stays dark (idle picture).
2. ESP32 linked to the phone's own player: play to it; the strip follows. Unlink: the strip stops. Link to another player: it follows that one.
3. ESP32 and a UPnP renderer ticked together in the receiver sheet: the renderer plays, the strip follows the same track (not synced); stop on both.
4. Two ESP32 in two rooms, each linked to the speaker of its room: playing in room 1 starts only strip 1.
5. One group of a speaker and an ESP32: the speaker plays, the strip follows in sync; the speaker leaves the group: the strip goes on (group without a speaker).
6. A cover or colour display (another phone with *Cover display* and *Color display*, no speaker): linked, it shows title, cover and colours of that group; not linked: nothing.
7. Another YAACC phone as a remote control (controller role) of this phone: it sees what plays without a link, and `switch` cycles through the groups. (The case that decides the default.)
8. A YAACC phone as a player with *Visualizer display* (speaker and display in one): unchanged, it shows its own group.
9. Restart of the ESP32, of the app: the link is gone (groups are not kept), the strip is dark until linked again; no error toast.
10. Music Assistant as the server with a YAACC phone as its player and the visualizer display on: unchanged.

## Out of scope / later

- Role icons on the card.
- Persistence of groups or of display links (R5).
- A display synced with the audio of another target (it plays the same content, not on the same timeline: R2).
- Pairing for the ESP (`esp-musicvisualizer` O2).
