# Visualizer role (task 11.17): the server first, then the player

Status: IMPLEMENTED 2026-12-05 (server and player), JVM-tested; owner's task, issue #356. Normative source: the Sendspin specification, section 19 "Visualizer messages" and the places in
section 10 that name the role, **as of the README.md of `github.com/Sendspin/spec` main on 2026-12-05** (sha256
`bfa5eb231370019ce9963723e90b68fa217289e8ef91c0ec08367c760513b83f`, 227 563 bytes; the commit id could not be read, the API of the
repository is not reachable from the session). The pin of this spec folder (`2cfe197`, 2026-11-24) is older and its visualizer section
differs; this note follows the newer text.

What changed since the pin (read for this task):

- `loudness` is **K-weighted** (the K-weighting filter and the -0.691 dB offset of ITU-R BS.1770, no gating, no A-weighting); it was A-weighted.
  `f_peak` is A-weighted (IEC 61672-1); `spectrum` is not weighted. 0 dB is the RMS of a full-scale square wave (a full-scale 1 kHz sine is
  about -3 dB). The power of the channels is averaged, not their samples. No smoothing across windows.
- The server measures `loudness`, `f_peak` and `spectrum` over about 40 ms (`loudness`: or `1 / rate_max` if longer); the timestamp of a frame
  is the time the audio **in the middle** of its window plays.
- `spectrum`: the bin edges follow the scale (`mel` HTK, `log` base 10 with `f_min` < 1 Hz taken as 1 Hz, `lin`), bins sum the power of the FFT bins
  they overlap (an FFT bin spans half the bin spacing on both sides; its power is split in proportion to the overlap in Hz), a bin entirely
  above half the analysis rate reads 0, a server bound for `n_disp_bins` is at least 256 and `spectrum` is left out of `types` above it.
- `peak`: onset test at least every 20 ms (40 ms energy against the average of the last 300 ms, rise above about 2 dB, not within 80 ms of the
  previous one, strength 1 at a ratio of about 1.6 up to 255 at about 7.6).
- Servers MUST NOT send visualization data while the group's `playback_state` is `stopped`. `spectrum` with `f_min` >= `f_max` is a protocol error of the
  client (the server closes). The analysed audio is the stream **without any player's volume or mute**.

## What the role asks (summary)

Client (`visualizer@v1`): lists the role and `visualizer@v1_support: { buffer_capacity }` in `client/hello`; reports `visualizer: { types, rate_max,
spectrum? }` in `client/state` (the server MUST NOT stream before it has that object); receives `stream/start` (with a `visualizer` object that
repeats `types` as a subset, `rate_max`, `tracks_downbeats` if `beat` is in it, `spectrum`), `stream/clear` (`roles` may name `visualizer`,
`from_timestamp` optional), `stream/end`, and binary messages of the types 16 (`loudness`), 17 (`beat`), 18 (`f_peak`), 19 (`spectrum`) and 20
(`peak`): `[type:1][timestamp:8 big endian, server clock µs][data]`. The client translates the timestamp with the clock filter, drops data whose time
has passed, discards data while it is unavailable (and does not close for it), closes on a message shorter than 9 bytes, ignores the role's objects
and data while the role is inactive or the connection has no `'playback'` activity.

Server: activates `visualizer@v1` only on a playback-capable connection and sends `stream/start` only with `'playback'` among the activities; sends
`stream/end` for the role before it removes the role or drops `'playback'` and when the group pauses (and a new `stream/start` when it plays again);
sends `stream/clear` on a seek or a track jump; keeps the bytes of the frames that are sent but not yet due (timestamp in the future on the server
clock) below `buffer_capacity`; emits frames in non-decreasing timestamp order; ignores types it does not know.

## Server design (what the YAACC hub does)

Pure parts first, each with JVM tests that exist before the code:

1. `session.VisualizerMessages`: parse the hello support object and the `client/state` object (all the protocol errors above), build the
   `stream/start` object, `stream/end` and `stream/clear` for the role, and the five binary frames (encode on the server, decode for the client).
2. `control.VisualizerAnalyzer`: PCM (16 bit stereo, any of the rates of the streamer) to the values: K-weighted loudness (biquads for any rate), the
   A-weighted dominant bin, the spectrum bins (FFT, Hann window, power normalised so that the bins sum to the mean square, which makes a full-scale
   sine -3 dB and a full-scale square wave 0 dB), the onset detector.
3. `control.VisualizerFeed` (per group): sees every chunk of the group's stream (the tap of the streamer, 20 ms chunks heard at their
   timestamp), keeps a ring of the last 40 ms+ of audio, and for each wanting session cuts a frame set every `ceil(50 / rate_max)` chunks (so no more
   than `rate_max` and never more than 50 a second; one frame set per chunk at most because the audio arrives in chunks). The frames of a group are
   shared by every session of it that asks for the same configuration.
4. `control.VisualizerSession` (per connection): the state machine of the stream (needs: role active, `client/state` seen, available, `'playback'`
   declared, group playing) with the `stream/start`, `stream/clear`, `stream/end`, the buffer accounting and a writer thread with a bounded queue
   (a frame is expendable: it is dropped when the queue or the capacity is full; the audio thread never writes to a socket).
5. Wiring: `PcmStreamer.Tap` learns `discarded` and `ended` (default methods, the tap lambdas stay), both places that set the tap (the app player
   `SendspinPlayer.streamerFor` and `SendspinSourceFeed`) go through one `hub.groupTap(groupId, rate)` that feeds the colours and the visualizers;
   `ControllerHost.Session` carries the role (activation list, `client/state`, binary data of the role is ignored on the server side); the connection
   declares `'playback'` for a connection that has the visualizer role (and no player) only while its group plays (`server/activate` again, with the
   `stream/end` first when it drops).

Limits (a hostile or buggy client must not cost the phone): `rate_max` of the stream at most 50, `n_disp_bins` at most 256 (above: `spectrum` left
out), `f_max` up to half the rate of the stream, at most 4 configurations analysed per group at once (more sessions share or get no `spectrum`), the
queue of a session at most 64 frames, the analysis runs only while a session wants it, one ring of audio per group.

## Player design (second step, tasks E and F)

`DisplayRoles` gets the visualizer state (types and configuration the client asks, the frames received, the active stream configuration); `PlayerSession` lists
`visualizer@v1` with `buffer_capacity` when the operator switched the role on, sends the role's `client/state`, handles `stream/start|clear|end` for
the role and the binary types 16 to 20 (clock translation, stale data dropped, short message ends the connection), and a view in the display screen
(`SendspinDisplayActivity`) draws bars and a flash on `peak` (V13: in a style of the setting). The server part (step C) is the partner of the end to end tests.

## Decisions

- **V1** Follow the newest spec text, not the pin of 2cfe197 (the K-weighting and the bin rules differ). The pin line of the spec folder is updated when the
  rest of the platform is checked against the newer text, which is not part of this task.
- **V2** The server streams `loudness`, `f_peak`, `spectrum` and `peak`. `beat` is not streamed (no tempo tracker: the spec lets a server omit it
  silently); `tracks_downbeats` is therefore never sent.
- **V3** No setting switches the server role off: the role is offered to a client that lists it under the same access rules as the other display roles
  (paired, or the unpaired setting), and the analysis costs something only while a client wants it. If the cost is a problem on a phone, a switch is
  added then (open point O1).
- **V4** The attachment of a visualizer session is the one of the colour role: the group that the controller attachment resolves to (the group of the player
  that plays, the phone's own group for a display-only client).
- **V5** Frames are sent as soon as the tap hands over the chunk (about the lead of the group, up to a second, before they are due); the client's
  `buffer_capacity` bounds that, and a frame that would exceed it is dropped, not delayed.
- **V6** A session of a client that is also a player uses the player's `'playback'` activity (the app already declares it while it plays to the player); a
  session of a display-only client declares it itself while the group plays.
- **V7** Player (step E and F): the role is offered by a setting, off by default like the other display roles; the screen shows `spectrum` with 32 `mel`
  bins from 40 Hz to 16 kHz, `loudness` as a bar, and a flash on `peak`; `rate_max` 30.

- **V8** A client that lists `visualizer@v1` and no player is served on the display path of the connection (as a controller is), also when it lists no
  controller role; clients that list only `metadata`, `artwork` or `color` are routed as before (the visualizer role is added to the routing, the other
  display roles are not: that would change what the server did for them since K15). A client that is a player and lists the role gets it on its
  player connection, with the activity of the app.
- **V9** A display (no player) declares `'playback'` itself with a new `server/activate` (the same roles) when its stream is wanted and drops it after
  the `stream/end`; a player connection sends the `stream/end` of the visualizer *before* it drops the activity in `stopPlayback()` (the specification
  asks for the end first), waiting up to a second for it to be written.
- **V10** A jump of the timeline (a chunk that does not start where the one before it ended, 2 ms tolerance) is the clear: the feed needs no hook in the
  streamer, which also catches the restart of the timeline for a player that joins. The timestamps of one connection never decrease: a frame whose
  middle of the window is before a frame that went out (a long window of the loudness at a low `rate_max`, next to onsets) is given the time of that
  frame.

- **V11** Player: the client caps what a hostile server can make it hold: a `stream/start` with more than 1024 bins is a protocol error, the frame buffer holds at most 1024 frames and 65536 spectrum values (the far frames are dropped), the role is ignored without the `playback` activity, and the buffer capacity the hello announces is 64 KiB. The screen is the display screen (button of the phone's card), bars as a strip under the cover or over the whole screen without one.

- **V12** (owner, 2026-12-06) The screen of the visualizer is coloured (it was the text colour of the screen on black). `VisualizerPalette`: the bar of a band has the hue
  `260 * position^1.4` degrees (low bands red, high bands blue to violet, bent towards red like `ColorAnalyzer`), its saturation and value follow its level
  as the palette of the colour role does (`drop = swingGain * (1 - level)`: saturation `0.9 - 0.4 * drop`, value `0.95 - 0.70 * drop`); the loudness bar goes from
  green (quiet) over yellow to red (loud); a peak lightens the screen in a warm white. **The colour settings of the colour role tune all of it**: the offsets
  of red, green and blue are added to every colour and the swing is the `swingGain` of the `ColorTuning` that the hub's colour role uses (the same preferences). The sliders of
  the gear of this phone's own card (`SendspinColorSection`) are shown while the server is on *or* the visualizer display is on. The colours of the colour role
  *sent by a server* (`primary`, `accent`) are not used for the bars: the background of the screen follows them (as before), the bars keep the spectrum palette.

- **V13** (owner, 2026-12-06) The loudness bar is dropped and the screen has five styles (`VisualizerStyle`; setting `settings_sendspin_player_visualizer_style`, a
  spinner in the gear sheet of this phone's own card (`SendspinVisualizerSection`, shown while the visualizer display is on; not on the settings screen), stored as `bars`, `mirror`, `circle`, `waterfall` or `pulse`, default `bars`; an unknown value reads as the default):
  **bars** (a cap per bar, `PeakHold`: it jumps up with the bar, holds 0.35 s, then falls 0.9 of the height a second and rests on the bar), **mirror** (the lowest band in
  the middle, the highest at both ends), **circle** (the bands around a circle, the lowest at the top, mirrored left and right; the circle's radius follows the loudness),
  **waterfall** (`SpectrogramHistory`: the last 96 sets of bins, the newest column at the right, the lowest band at the bottom, the brightness is the level) and
  **pulse** (one colour for the whole screen: `VisualizerPalette.pulse`, the hue from the energy-weighted centre of the spectrum, `VisualizerPalette.centroid`, the
  brightness from the loudness). Every style uses `VisualizerPalette` and the `ColorTuning`, and the flash on `peak` is the same. The screen switches with the left and
  right keys of the D-pad and with a long press (kept as the setting); the sheet offers the same choice. The drawing (`VisualizerCanvasView`) is not unit
  tested (it needs a canvas); the colours, the caps, the history and the stored values are.

- **V14** (owner, 2026-12-06) A role switch applies without stopping the music by hand. The roles of a connection are fixed by `client/hello` (the specification has no
  message that adds one); it allows the client to send `client/goodbye` `restart` and close, so that the next hello is right. `SendspinPlayerService` registers
  an `OnSharedPreferenceChangeListener` (`SendspinSettings.isDisplayRoleKey`: the four display switches) that calls `SendspinPlayerHost.displayRolesChanged()`:
  every session whose `displayRolesOffered()` differs from the roles of the settings now gets `PlayerSession.restart()`. The server (YAACC's hub: `mayRetry(RESTART)`)
  connects again by itself; the sound stops for that moment. A connection that already lists the roles is left alone. The style of the visualizer is not a role and is read live.

- **V15** (owner, 2026-12-08) The sheet of the gear of the phone's own card is grouped (`SendspinSheetSection`, closed sections that open by their heading, reachable with the
  D-pad): the connected servers, *Pairing* (token and code), *Display* (visualizer style, colours, screen brightness), then the stream report and switch-off. And an
  option, **off by default**, to try the colours of the server (`settings_sendspin_player_visualizer_server_colors`, a checkbox in *Display*): `VisualizerPalette.Theme`
  (primary, accent) from the last colours of the colour role (`DisplaySnapshot.color`); the bar of a band has the colour between primary (lowest band) and accent (highest) by its
  place (the pulse: by the centroid), its saturation at least 0.45 and its value from the level exactly as in V12, the offsets and the swing of the colour settings apply on top.
  Without colours from the server (colour role off, none sent yet) the spectrum palette is used. The spectrum palette stays the default (owner: "the spectrum is fine").

## Open points

- **O1** Cost of the analysis on a low-end phone: measured on a development machine, one 20 ms chunk (feed, loudness, `f_peak`, 32 `mel` bins) takes about 66 µs, the feed alone 9 µs (0.3 % of a core); a phone is several times slower, still a few percent of a core and only while a client wants the data. Measure on the phone with the stream report; add a switch if needed.
- **O2** Music Assistant as a server does not need to send visualizer data for this to work; against it the player role of this work is only checked
  with the YAACC server (step C) and a test client, not with Music Assistant.
- **O3** The reference client of the spec (a visualizer test client) can be used for a wire check of step C when the test rig is run.
