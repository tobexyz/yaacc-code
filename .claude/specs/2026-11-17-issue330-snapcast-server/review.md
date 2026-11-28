# Review: the Snapcast server (#330), 2026-11-28

A general and a security review of everything in `de.yaacc.multiroom.server` and its wiring (service, announcement, settings), done after the groups 1 to 5 were built. Read against the rules S1 to S7 of `requirements.md`. Method: every entry point of the network (stream port, control port, tcp source, persisted state) was read for what a hostile device on the local network can do: memory, threads, the process (an uncaught error in any thread ends the app), the state, and the other clients.

## Fixed in this review (tests first)

- **F1 (state lock-out).** The table of known clients held at most 64 entries and refused a new client when full; a stranger that says Hello with 64 made-up ids (or one id with many instances) could fill it with entries that are never forgotten and lock every real client out. Now a full table forgets the client that is gone and was seen longest ago; it still refuses only when all 64 are connected (test `aFullTableMakesRoomByForgettingTheOldestClientThatIsGone`).
- **F2 (the app could be ended by one line).** A control line of 64 KiB of `[` nests 64,000 deep; the JSON parser recurses and a `StackOverflowError` in a thread of the app ends the whole app. Now a line that nests deeper than 32 is refused before it is parsed (`nestsDeeperThan`, test `aLineOfDeeplyNestedBracketsIsRefusedWithoutHarmingTheConnection`), and every thread of the server (stream session reader and writer, control session reader and writer, the tcp producer) catches a `RuntimeException`, so no request can end a thread by an exception.
- **F3 (a client that stops reading).** The queue caps drop a client only when more data is queued; a client that stops reading while nothing is sent held a blocked writer until the idle limit (30 s for a stream client, 10 minutes for a control connection). Both sessions now note when a write began and the reader loop closes the connection when one lasts more than 10 seconds (every 2 seconds on the stream port, the receive timeout wakes the loop).

## Checked and found fine

- S1 off by default and a value that can not be read counts as off (`SnapcastServerSettingsTest`); the service starts only when the switch is on, never restarts by itself, and the stop button switches it off.
- S2 the filter runs before anything is read; loopback is never served (`SnapcastAddressFilter.isAcceptedForDiscovery`), so another app on the phone is a client like any device; tests: `anAddressTheFilterRefusesIsClosed...` on all three listeners.
- S3 limits: 16 stream clients, 4 control connections, one producer per source, frames of at most 64 KiB (checked before the body is read, `FrameReader.forServer`), control lines of at most 64 KiB with a 10 s deadline, a Hello within 5 s, at most 300 frames per second and 50 strange frames in a row, queues capped by count and bytes.
- S4 only tcp sources, no path, no command or script parameter, only the known option names, ports 4953 to 4962 only, at most 10 streams (`StreamSpecTest`, `RpcDispatcherTest`).
- S5 memory: the producer is read in blocks of one chunk; the chunker keeps one chunk; per-client queue at most 4 MiB; the state at most 64 clients and 64 groups; the persisted text is read only up to 1 MiB and every field is cleaned and range-checked on restore.
- S6 nothing secret is stored or sent; the log carries no audio and no client ids.
- The locks: held only while a stream plays for a connected client, with a timeout and a release at every end.
- The notifications are not sent to the connection that made the change (the app's own client patches its model after its own call).

## Accepted and documented (the protocol has no authentication)

- Anyone on the local network can join, move clients between groups, change volume, add and remove streams (up to 10, which can use all the feeder ports and so keep the app's own feed out) and push audio into a source. The switch text and the docs say so.
- A client can take the id of another client (the id is not a secret): the older connection is closed, as a snapserver does.
- The announcement is unauthenticated like every mDNS announcement.

## Not covered

Nothing was tried on a phone, with a real `snapclient`, Snapdroid, Snapweb or Home Assistant, over hours (battery, Doze, Wi-Fi power save), or across access points with client isolation (owner's checks in `tasks.md`).
