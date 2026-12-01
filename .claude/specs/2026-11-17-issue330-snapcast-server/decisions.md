# Decisions: a Snapcast server in YAACC (#330)

## 2026-11-28 Owner's answers to the questions of `analysis.md`

1. **Scope of the first version: own playback and external feeders.** The server takes the audio of the app's own playback and also accepts external feeders on tcp stream sources (the port range 4953 to 4962 of a snapserver). The two are one mechanism: the app's own feed (Phase A of #319) creates a tcp stream with `Stream.AddStream` and pushes PCM to it, exactly as it does to an external snapserver; so the built-in server is, for the app, just another server on `127.0.0.1`.
2. **Codecs: PCM and FLAC from the start.** FLAC needs an encoder in the server (see `design.md`, "FLAC").
3. **Access: off by default, open on the local network.** An explicit switch; only local-network addresses are served; limits on connections, frames and memory; no shared secret in the first version (a stock snapclient has no way to present one). The docs and the switch text say plainly that any device on the network can then join, change groups and volume, and feed audio.
4. **Controllers of the first version: the app's own UI and stock snapclients.** The JSON-RPC subset is what the app's own control path (`multiroom.control`) needs, plus what a snapclient needs to join. Snapdroid, Home Assistant and Snapweb are not goals of the first version (their methods may work where they are in the subset; no promise).

## Defaults taken by the author (to be confirmed or changed by the owner)

- **Announcement:** when the switch is on, the server announces itself by mDNS (`_snapcast._tcp` and `_snapcast-ctrl._tcp`), as a snapserver does, so that clients and controllers find it; the announcement carries a name that tells it is a phone ("YAACC <phone name>"), see the risk of a second snapserver on the network in `analysis.md`.
- **Persistence:** groups (membership, stream, mute, name) and client settings (name, volume, latency) survive a restart; streams created at run time by the app's feed do not (the feed makes them again).
- **Lifecycle:** a foreground service with the usual rules (locks only while a stream has listeners and audio; the autostart and idle rules of the app apply).

## Standing decisions that this work revises

- #319 `decisions.md`: "YAACC is never a snapserver" and the design rule "no listener socket" of Phase B. Both are replaced for the server feature by `requirements.md` section "Security" and `design.md`. The Phase B client keeps its rule: it opens no listener.

## Related work on another branch

- The FLAC encoder written for the Sendspin hub (`feat/issue325`, `de.yaacc.sendspin.hub.FlacEncoder`, pure Java, checked by ffmpeg) does what this server needs (one FLAC frame per chunk, codec header). It is not on this branch. See `design.md`, "FLAC", for how the two are brought together.

## 2026-12-01 - The Snapcast settings get the structure of the Sendspin settings (owner)

Owner: introduce for Snapcast the clean structure that Sendspin has. Decided with the owner:
- **Snapcast support** (`settings_snapcast_enabled`, on by default: the decisions of 2026-11-14 and 2026-11-16 stand) is the one switch. It replaces `settings_snapcast_discovery` and `settings_snapcast_play_experimental`: if support is on, the search is active (the same as Sendspin and UPnP, which have no switch for searching); the manual list of servers stays. A server or a client without the announcement or the search does not make sense, so no separate discovery switch.
- **Snapcast services** (`settings_snapcast_services`, off by default) is the general switch and also the switch on the first page, offered only while the support is on. The two services depend on it (the dependency attribute of the screen).
- **Rules**: the server runs if support and services and the server switch are on; the client may connect if support and services and the client switch are on (`SnapcastSettings.serverRuns`, `clientAllowed`, pure and tested; `SnapcastClientPower.applyOption` ends or starts the client when they change; `SnapcastServices` is the one listener that follows the settings). Searching and playing to groups need only the support.
- **The client connected or not** is the power button of its card (`settings_snapcast_client_switched_on` is no entry of the screen any more, its key stays as the stored intent). It is the intent: after the services were off and are on again, the client connects again if the card was on.
- **Reconnect**: the services switch is stored, so the allowed services come back with the app; after a reboot only if the existing start on boot setting is on (the process start of the restore is the one a reboot creates).
- **Migration** (once, `SnapcastSettings.migration`): support := the value of the old play option (on by default); services := the server or the client was on (they keep running as before).
- Not done, not asked: an *announce on the network* switch for the server and a buffer setting (the buffer of 1000 ms, the mDNS name and the ports 1704, 1705 are constants).

## 2026-12-01 - Snapcast moves to its own package; `de.yaacc.multiroom` is what the multi-room protocols share (owner)

Owner: the other protocols have a package named after them (`sendspin`, `fcast`, `yxc`); Snapcast should too, and `multiroom` should hold what all multi-room protocols need, mainly the codecs.
- **`de.yaacc.snapcast`** (with the sub-packages `client`, `control`, `discovery`, `feed`, `protocol`, `server`, `ui`): everything that is Snapcast, with its names.
- **`de.yaacc.multiroom`**: `engine` (the playback engine `ClientEngine` and its parts: sinks, drift control, scheduler, clocks, `EngineHost`, the input types `StreamChunk` and `StreamSettings`, `ConnectionStats`, `LossReason`), `codec` (`Codec`, the FLAC, Opus, Vorbis and PCM header parsers, the decoders, `CodecHeader`, `StreamLimits`, `StreamFormatException`), `feed` (the PCM tap of the player: formats, converter, resampler, pacer, sink) and `discovery` (the generic mDNS helpers that FCast and Sendspin use: `AddressFilter`, `BrowseHandle`, `DiscoveryGate`, `NsdErrors`, `ResolveQueue`, `ResolveRetry`, `Resolver`, `ServerEndpoint`; those used by two or more protocols).
- **Done in two steps**: first the shared classes were decoupled from Snapcast (the three wire messages became subclasses of the plain `StreamChunk`, `StreamSettings` and `CodecHeader`; `SnapcastConnection.Stats` and `LossReason` became top-level classes; the engine host no longer implements the Snapcast listener, the Snapcast side has `SnapcastEngineListener`; `SnapcastProtocolException` became `StreamFormatException` and `SnapcastProtocolLimits` aliases `StreamLimits`), then the classes were moved and the shared ones that carried the Snapcast prefix were renamed (12 classes). Tests moved with their classes; the test helpers that both sides use (`Bytes`, `OggPages`, `ManualClock`, `EngineRig`...) are shared too.
- **Naming**: the WAVE header class of the codecs was renamed `WaveFormat` (`getWaveFormat()` on `CodecHeader`), so that `multiroom.feed.PcmFormat` (the format of the PCM tap) is the only `PcmFormat`. Older specs and the CHANGELOG name the old packages.
- **Cleanup the same day (owner)**: `PreferencesStorage` was a thin adapter with Snapcast keys in a shared package. Its interface is now the top-level `de.yaacc.util.StringStore` (the seam that lets the pure list classes be tested without Android) with `PreferencesStringStore(context, key)` as the one implementation; the two Snapcast keys are constants of `SnapcastHub`. `ManualServers` and `ServerKey` were used only by Snapcast and moved to `de.yaacc.snapcast.discovery`. `ServerEndpoint` no longer has the one-argument `parse` and the Snapcast port: `SnapcastEndpoints.parse(text)` and `SnapcastEndpoints.CONTROL_PORT` (1705) are in the Snapcast package, the other protocols pass their own port.

## 2026-12-01 - Names in the lists (owner)

- The Snapcast server announces itself with the name of the server from the settings, "YAACC" if there is none: the rule of the Sendspin client name; the old prefix "YAACC <name>" is gone (`SnapcastServerSettings.serviceName`).
- A group in the receiver lists is named `<name> (Snapcast)@<server>` (offline: `<name> (Snapcast, offline)@<server>`), so that the same client on two servers can be told apart; the server is the name from the network or from the user, else its address. Without a server name the part is left out (`SnapcastGroupDevice.of(..., serverName)`).
- A group whose clients are all offline is not listed (`SnapcastReceivers.groups()`), because a snapserver keeps a client after it left. **Grace (owner: "the yaacc server comes up and then disappears"):** the group stays listed for `OFFLINE_CLIENT_GRACE_MILLIS` (60 s) after its last client was seen gone, counted from the status that showed it; the expiry tick tells the lists. A group never seen with a client online is not listed at all. The cause of the drop itself (a client of the YAACC server that reconnects) is not found; the grace hides the short ones.
- **A YAACC server's groups are always listed (owner, same day).** The report showed the group of `yaaccTst` with both clients offline (one on device A, the other the client of the same phone, which had moved to another server), so the row was gone and the clients could not be managed. A group of a server that reports itself as YAACC (`SnapcastServerInfo.isYaacc()`, name *YAACC Snapserver* in `Server.GetStatus`; a snapserver says *Snapserver*) is listed with no client online and marked offline (`SnapcastReceivers.offlineLocked`); the groups of other servers keep the offline filter. Servers of an older build do not say it and stay filtered until they are updated. `findGroup` is unchanged, so a stored selection or renderer output keeps working. Groups of a server whose control connection is down stay listed, marked offline (that is the state of the server, not of the clients): not changed, ask the owner if they should go too.

