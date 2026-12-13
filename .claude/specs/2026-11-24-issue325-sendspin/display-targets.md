# Display targets: a device without the player role is linked and played to like any other (task 11.18)

**Status: designed with the owner on 2026-12-13, not built.** Starting point: the first run of the ESP32 visualizer (`tobexyz/esp-musicvisualizer`) against the YAACC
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
3. **Play to a display** (`PlayerService.createSendspinPlayer`, `SendspinPlayer.streamerFor0`): a leader without the player role is no reason to refuse: the rate is
   the default, the streamer is a `PcmStreamer` **without an audio member** (only the tap: the colours and the visualizer feed, `hub.groupTap`), paced in real time
   like the stream of the other targets. Metadata, cover and colours of that play reach the display through its own group id (`HubPlaybackBridge` lists the group by
   the device id). Stopping works as for any player.
4. **UI**: the link sheet lists every device (no format check for a non-audio member); the card text of a device without the player role says what it does like the
   others ("linked to ...", "playing ..."); no "no usable format" for a display.

## Slices (each tests first, JVM)

- **S1** roles and rates: `GroupFormat`/`HubConnection`/`SendspinHub.link`/`groupRateOf`; the cover/colour/metadata-only hello is served. Tests: a group of one
  player and one display links and has the player's rate; a group of displays only has the default rate; a display alone is not `UNUSABLE`; two players with no
  common rate still refuse.
- **S2** attachment: the pin for displays without the controller role. Test (hub with a fake visualizer-only client, the existing end-to-end harness): unlinked
  display gets no stream while a group plays; linked to the leader it gets the stream of that group; unlinked again it stops (`stream/end`); a second display in
  another group is not started.
- **S3** play to a display: tick a display and another target; the display gets the analysis, title and cover of the played track; a display-only leader needs
  no rate. Open: that the streamer without an audio member paces the tap in real time (frames are sent a lead ahead of the time they are heard, a visualizer's
  buffer holds about a second); verify with a test of the tap's timestamps.
- **S4** UI texts and the link sheet; docs, CHANGELOG, strings in seven languages.

## Out of scope / later

- Role icons on the card.
- Persistence of groups or of display links (R5).
- A display synced with the audio of another target (it plays the same content, not on the same timeline: R2).
- Pairing for the ESP (`esp-musicvisualizer` O2).
