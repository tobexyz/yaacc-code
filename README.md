# YAACC - Yet Another Android Client Controller

YAACC plays the media of your home network on the devices of your home network, from your Android phone, tablet or TV. It browses
UPnP/DLNA media servers, plays music, video and pictures on UPnP/DLNA renderers, OpenHome and MusicCast devices, FCast receivers,
Sendspin players and Snapcast multi-room groups, and it can be a media server and a media renderer itself.

YAACC is a hobby project that I work on in my free time, so it is not perfect and I can only test it with my own hardware.
Please help improving it by reporting problems or sending pull requests. Have fun!

tobexyz

[<img src="https://f-droid.org/badge/get-it-on.png"
alt="Get it on F-Droid"
height="80">](https://f-droid.org/packages/de.yaacc/)

![Downloads last month](https://img.shields.io/badge/dynamic/json?url=https%3A%2F%2Fgithub.com%2Fkitswas%2Ffdroid-metrics-dashboard%2Fraw%2Frefs%2Fheads%2Fmain%2Fprocessed%2Fmonthly%2Fde.yaacc.json&query=%24.total_downloads&logo=fdroid&label=Downloads%20last%20month)
![Downloads (all time)](https://img.shields.io/badge/dynamic/json?url=https%3A%2F%2Fgithub.com%2Fkitswas%2Ffdroid-metrics-dashboard%2Fraw%2Frefs%2Fheads%2Fmain%2Fprocessed%2Ftotal%2Fde.yaacc.json&query=%24.total_downloads&logo=fdroid&label=Downloads%20(all%20time))

<img src="./docs/screenshots/6.2.x/browse_servers.png" alt= “” width="30%" height="30%"> <img src="./docs/screenshots/6.2.x/browse_image_folder.png" alt= “” width="30%" height="30%"> <img src="./docs/screenshots/6.2.x/browse_receiver.png" alt= “” width="30%" height="30%">
<img src="./docs/screenshots/6.2.x/music_player.png" alt= “” width="30%" height="30%"> <img src="./docs/screenshots/6.2.x/playlist_fully_editable.png" alt= “” width="30%" height="30%"> <img src="./docs/screenshots/6.2.x/image_player_show_menu.png" alt= “” width="30%" height="30%">

## What YAACC can talk to

| Protocol | What YAACC is | What you can do | Default |
|---|---|---|---|
| [UPnP/DLNA](#upnpdlna) | control point, media server, media renderer, proxy | browse servers and play on renderers, share the files of the phone, let other apps play on the phone | server off |
| [OpenHome](#openhome-and-musiccast) | controller and renderer | play on OpenHome players that keep the playlist, let OpenHome control points play on the phone | on |
| [Yamaha MusicCast](#openhome-and-musiccast) | controller | link devices into a group, group volume, their own sources, presets and settings | on |
| [Snapcast](#snapcast) | controller, feeder, client and server | control the groups of a snapserver, play music to a group, play as a client, be a small snapserver | support on, services off |
| [Sendspin](#sendspin) | server (sender), controller and player | play to Sendspin players in sync, control servers such as Music Assistant, play as a player | support on, services off |
| [FCast](#fcast) | sender | play music, video and pictures on FCast receivers | on |

## Features

* Browse UPnP/DLNA servers, sort by name or date, search a server, images and videos in galleries by directory or by year and month; playing a folder loads all of it first
* Play music, video and pictures on one or several receivers at once, with play, pause, stop, seek, volume, repeat, shuffle and a queue you can edit
* Two layouts: the classic tabs, or a single screen (the default of a fresh install) with servers, receivers and the running players on one page
* Receiver cards with status, volume and controls of their own, also on the lock screen and with the hardware volume buttons
* Share a link or a file from another app, or pick files or a folder of the phone, and play them on the receivers you choose
* Live streaming of the system audio and the screen to network devices (Android 10+)
* SAF support: browse and share files of external storage, USB drives and SD cards
* Download files to the device, share an item you browse with other apps
* A shutdown timer, a smart Wi-Fi lock and a foreground service that only runs while it is needed
* Android TV support

## Getting started

Open the app: the UPnP/DLNA servers and receivers of your network appear by themselves (the refresh button searches again). Pick a
server, browse, and play on the receivers you choose. To make the phone a server or a receiver, switch it on with the server switch
(by default it is stopped) and tick what it should offer in the settings under *Local server configuration*. Everything else is in the
settings of the app; each protocol has a category there. The [documentation](https://tobexyz.github.io/yaacc-code) describes every feature.

## UPnP/DLNA

UPnP/DLNA is what YAACC started with, and it is still the base of the app. YAACC does all three roles of a UPnP/DLNA network:

* **Control point.** It lists the media servers and renderers of your network, browses a server's content (with server-side sorting and search when the server supports it) and tells a renderer what to play.
* **Media server.** The folders of the phone you choose (also on external storage through SAF) are offered to the other devices: music, videos and images, in galleries by directory or by date (year and month). A file you pick from another app or from the file chooser is offered only while it plays.
* **Media renderer.** The phone receives media from UPnP/DLNA servers and controllers (also OpenHome control points) and plays it; other apps can cast to it. The renderer can instead feed a Snapcast group.
* **Media proxy.** Use the phone as a proxy if your renderer cannot play https URLs.

The server, renderer and proxy are stopped by default and are switched on in the settings or with the switch at the bottom of the server list. UPnP/DLNA is neither encrypted nor authenticated: use the app in a network you trust. See the documentation on the [media server](https://tobexyz.github.io/yaacc-code/#media-server), the [renderer](https://tobexyz.github.io/yaacc-code/#media-renderer) and the [proxy](https://tobexyz.github.io/yaacc-code/#media-proxy).

## OpenHome and MusicCast

* **OpenHome** is an extension of UPnP for music players that keep the playlist themselves. YAACC plays on such players and edits their playlist, and the phone offers the OpenHome services itself, so OpenHome control points can play on it. See [OpenHome](https://tobexyz.github.io/yaacc-code/#openhome).
* **Yamaha MusicCast** devices can be linked into a group with a group volume; their own sources (now playing, tuner, presets) and their settings are controlled from the card, which has a power button. See [MusicCast devices](https://tobexyz.github.io/yaacc-code/#musiccast-devices).

## Snapcast

[Snapcast](https://github.com/snapcast/snapcast) is an open multi-room audio system: a server sends streams with a common buffer to clients that play them in sync. In *Settings* > *Snapcast* YAACC can:

* **Control a snapserver.** Every group is a receiver with group volume and mute, volume, latency and name of each client, the stream of the group, and linking or unlinking clients.
* **Play to a group.** Music from the phone, and optionally what other apps play on the YAACC renderer, goes to a group (YAACC feeds PCM to the server; the server sends it on in the codec you choose: FLAC, PCM, or Opus on Android 10+).
* **Be a client.** The phone plays a group's stream in sync with the other clients (PCM, FLAC, Opus and Vorbis).
* **Be a server.** The phone runs a small Snapcast server (off by default) that other Snapcast clients can join.

Audio and control are neither encrypted nor authenticated: use it in a network you trust. The server's control port (1705), the stream port (1704) and the ports 4953 to 4962 must be reachable from the phone. Details, limits, troubleshooting and the Docker test rig (`tools/snapcast-rig/`) are in the [documentation](https://tobexyz.github.io/yaacc-code/#snapcast).

Snapcast is free software under the GNU General Public License version 3 or later and the name of an open source project of its authors; YAACC is not affiliated with it and does not show its logo.

## Sendspin

[Sendspin](https://www.sendspin-audio.com/) is an open multi-room audio protocol of the Open Home Foundation, used by Music Assistant, ESPHome and small players. In *Settings* > *Sendspin* (support on by default, the services this phone runs itself off) YAACC can:

* **Be a server.** Play the music of your queue to Sendspin players, in FLAC or PCM (Opus on Android 10+); link several players into a group that plays in sync.
* **Control a server.** Show what a Sendspin server such as Music Assistant plays and send it commands (play, pause, seek, volume, next group); play the phone's music through such a server.
* **Be a player.** Music Assistant or another server plays on the phone; other controllers can see and control what it plays, and the phone can show the cover, the track and the colours of the music.
* **Pair securely.** Connections are encrypted; a player or a server can be paired with a token, also by QR code, so that each side knows who the other is.

Players and servers are found by mDNS or added by address. This is a new feature: it was tested against the reference player and Music Assistant, not with every player. See the [documentation](https://tobexyz.github.io/yaacc-code/#sendspin) (and `tools/sendspin-rig/` for the test rig).

## FCast

[FCast](https://fcast.org) is an open casting protocol with receivers for Android TV, phones and computers. YAACC is an FCast **sender**: it finds receivers, sends them the address of an item (music, video or picture from a UPnP server, your own files or a shared link) and controls the playback; it is never an FCast receiver. In *Settings* > *FCast*:

* **Find or add receivers.** With *FCast support* (on by default) YAACC finds receivers by mDNS while a receiver list is open; you can also add one by address, device name, connection link (`fcast://r/...`) or by opening the QR code of a receiver with the camera app.
* **Play.** Music, video and pictures, with play, pause, seek, volume and your queue (YAACC keeps the queue; mute and speed while a player plays). The gear of a card shows what the protocol offers: tracks, subtitles, a connection check.
* **Encryption.** Protocol version 4 (encrypted, the receiver is identified by its key) is used on Android 10+ for a receiver whose key YAACC knows from its connection link; otherwise version 3 is used, which is neither encrypted nor authenticated: the commands and the full address of every item go in plain text to the receiver. Use it in a network you trust.
* **Requirements.** mDNS multicast (UDP 5353) must pass between phone and receiver (else add the receiver by address), and the receiver's TCP port 46899 must be open in its firewall, for example `sudo ufw allow 46899/tcp`. The receiver fetches the item itself, so it must reach your UPnP server or the phone.

More in the [documentation](https://tobexyz.github.io/yaacc-code/#fcast); `tools/fcast-rig/` has a small test receiver.

This application is an independent community implementation of the FCast protocol. It is not affiliated with FUTO. FCast is a registered trademark of FUTO.

## A word about the cling library

YAACC is based on the work of [Cling](https://github.com/4thline/cling). This great UPnP library made YAACC possible, and all honor belongs to
its authors. Thank you for your work!

Cling itself is no longer maintained; the fork [jUPnP](https://github.com/jupnp/jupnp) continues that work. YAACC still uses its own copy of
the parts of Cling it needs, which is included in this repository.

## Build from source

You need the Android SDK (set `ANDROID_HOME` or create a `local.properties` file that points to it). Build the project by running this in
the project root:

```./gradlew build```

The debug apk is then in ```./yaacc/build/outputs/apk/debug/yaacc-debug.apk```

## Tools

Scripts in `tools/` (Python 3 and `adb`; each has its own README with the options):

- `tools/dpad-test/`: drives the app on a device or emulator (also Waydroid) and checks the remote control (D-pad) focus rules of issue 350 with key events (`all`, `local`, `portrait`, `classic`), and with a touching finger (`touch`, `touch-portrait`: taps and swipes only). `python3 selftest.py` tests the test itself without a device.
- `tools/screenshots/`: makes the screenshots of a release (`docs/screenshots/<version>/` and the fastlane images) on a device, from the example media.
- `tools/example-media/`: makes the music (with covers) and pictures that the two scripts above use.
- `tools/fcast-rig/`, `tools/sendspin-rig/`, `tools/snapcast-rig/`: test rigs (reference receivers, players and servers) to try the FCast, Sendspin and Snapcast features against.
- `tools/cast-rig/`: a Cast (Chromecast) sender probe and OpenChromecast as a test receiver, for the spec of issue 372 (YAACC itself does not speak Cast yet).

## Documentation

<https://tobexyz.github.io/yaacc-code>

## Trademarks

Android and Android TV are trademarks of Google LLC. UPnP and DLNA are trademarks or certification marks of their respective owners; YAACC is not UPnP or DLNA certified. Yamaha and MusicCast are trademarks or registered trademarks of Yamaha Corporation. Snapcast is the name of an open source project of its authors. Sendspin is a trademark of the Open Home Foundation; YAACC implements the protocol and is not affiliated with the Open Home Foundation. Home Assistant, Music Assistant, VLC, Kodi, BubbleUPnP, Windows and the other product and company names mentioned in this documentation are trademarks or registered trademarks of their respective owners and are used only to identify compatible products. YAACC is an independent project and is not affiliated with, authorized or endorsed by any of them.
