# Requirements: a Sendspin player for old Android devices, on a shared library

**Status: idea, nothing is built** (owner, 2026-12-08; the two empty repositories exist since 2026-12-23). Written down from a discussion; the findings are from reading the code and the SDK's API database, not
from running anything on an old device.

## Goal

The owner has old Android devices (Android 4.4 and Android 6) and wants to use them as Sendspin players. YAACC cannot run there: its `minSdkVersion` is 27
(Android 8.1) and it uses current AndroidX and Material.

- R1 One APK, `minSdk 19`, that runs on Android 4.4 (API 19), Android 6 (API 23) and newer, as a Sendspin **player** (speaker role) with the display
  roles where the device can show them.
- R2 The protocol, the crypto, the pairing, the audio engine and the codecs are **not written a second time**: they come from a shared library.
- R3 The shared library lives in a **new repository** (`yaacc-libs`, created); the player is a **second new repository** (`yaasp`, created: "yet another Android Sendspin player") that references it. YAACC keeps its own copy of the code
  at first and migrates to the library only after the player works stably (D2).
- R4 The F-Droid build of both apps must stay possible: sources only, no binary of our own from a Maven repository (D4).
- R6 **FLAC in software.** A device that has no platform FLAC decoder (4.4 and 6, see the codec table in design.md) decodes FLAC itself, in the shared library, so
  that the server can send FLAC (about half the Wi-Fi traffic of PCM) to every player (D8). The platform decoder stays the first choice where there is one.
- R5 Later (not in the first step): the Snapcast client (and the server parts that make sense) in the same library, so that an old device could be a
  Snapcast client as well (D3).

## Out of scope

- The UPnP/DLNA stack (Cling and its replacement): another kind of work, no consumer waiting. Decide after the library has proven itself (D6).
- The server roles of YAACC on an old device (the Opus encoder exists only from API 29; the server needs a modern phone).
- Sendspin's `source` role (microphone) and the controller role on the old device.
