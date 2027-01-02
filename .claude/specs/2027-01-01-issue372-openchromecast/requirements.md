# Issue #372: Cast (OpenChromecast) receivers as targets

Issue (sinya13): "Is it possible to support such an interesting OpenChromeCast player https://github.com/yukarikaname/openchromecast ?" The first reply (k1yr5) said that Cast is not among YAACC's protocols today; the owner answered "I need to take a look at it". This folder is that look: what is possible, what is not, what it would cost. **Nothing is implemented.** Facts and their sources: `notes.md`. Design sketch: `design.md`. Questions for the owner: `decisions.md`. Plan if the owner says yes: `tasks.md`.

Status 2027-01-01: analysis only, written without a Cast device at hand. Every statement that rests on memory or on a page that could not be read in the sandbox is marked **(unverified)** in `notes.md`.

## Short answers
- **What is OpenChromecast?** A free (MIT) program that makes a computer or an Android phone or TV **appear as a Chromecast** on the network (Windows, macOS, Linux, Android). A sender flings it the URL of a media file, and it plays the URL with mpv, VLC or ExoPlayer. It also contains a small command line **sender**. It is **not** a mirroring app.
- **Can YAACC play to it?** **Yes, and the same code would play to real Chromecasts, Chromecast with Google TV, Google Nest / Home speakers and other devices that announce `_googlecast._tcp`.** "Cast" is a protocol (Cast V2: TLS on port 8009, protobuf framed JSON messages), OpenChromecast is one receiver of it. Supporting OpenChromecast means supporting Cast as a **sender**, a new protocol next to UPnP, OpenHome, MusicCast, FCast, Sendspin and Snapcast. It fits the model of FCast ("send a URL, the receiver fetches it").
- **Can it be done without Google's SDK?** Yes. The protocol is small and OpenChromecast documents it and ships a working sender to compare with. YAACC would not use the Google Cast SDK (it needs Google Play Services, which F-Droid builds and devices without them do not have).
- **Can the phone or another Cast sender (Chrome, YouTube, Google Home) cast *to YAACC*?** **No, not usefully.** Stock Google apps check a device certificate chain that only Google can issue, so they refuse a receiver that is not a real Google device (OpenChromecast says the same about itself). Only third party senders that skip the check (VLC, pychromecast, catt) would talk to a YAACC receiver, and YAACC already has receivers for other protocols. Not proposed.
- **Mirroring, DRM content, Google apps (YouTube, Netflix) on the receiver, Google Home control, Chromecast setup (Wi-Fi provisioning):** not possible with this approach, and not the issue.
- **Effort:** about the size of FCast phase 1 minus the second protocol version: a protocol layer, a session, a player, discovery (reuse), a card with a sheet, settings, seven languages, documentation. See `tasks.md` (groups 1 to 6). The biggest unknown is not code: it is **what real Chromecasts do with the URLs YAACC serves** (codecs, CORS, plain `http://`), which needs a real device (`decisions.md` Q3).

## Goals (if the owner decides to build it)
- G1. Find Cast receivers by mDNS (`_googlecast._tcp`) and add one by hand (address), show each as a card in the receiver list.
- G2. Play music, video and pictures from any YAACC source on a Cast receiver with play / pause / stop / seek / volume, next / previous driven by YAACC's queue, the state following changes made by other senders.
- G3. A sheet on the card with what the protocol offers (volume, mute, what plays, device model).
- G4. A fake receiver in the tests and a documented way to check with OpenChromecast (desktop, `--player none` for the protocol) and a real Chromecast.

## Non-Goals
- YAACC as a Cast receiver; screen or tab mirroring; DRM; running Google's receiver apps (YouTube, Netflix); the Google Cast SDK and anything that needs Google Play Services; Chromecast setup.
- Speaker groups and multi-room sync of Google devices as a YAACC feature (a Google group is one device for YAACC; see `notes.md`).
- Verifying that a device is a genuine Google device (device authentication), at least in the first version (`decisions.md` D3).
- Google's trademarks as a logo; "Chromecast" and "Google Cast" only as plain descriptive names with the disclaimer Google's guidelines ask for (`decisions.md` Q5).
