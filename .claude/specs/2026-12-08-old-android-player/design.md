# Design notes: findings of the review (2026-12-08)

## What the player needs from the platform

The packages that a player needs are `sendspin/{secure,session,client,player,pairing,control,discovery,hub}` and `multiroom/{engine,codec,feed,discovery}`.
Reading them, and checking every imported platform class against the SDK's API database (`api-versions.xml`):

- **Crypto** is BouncyCastle's lightweight API (`org.bouncycastle.math.ec.rfc7748.X25519`, `crypto.modes.ChaCha20Poly1305`, `bcprov-jdk18on`): pure Java,
  no platform requirement. Hmac/SHA through `javax.crypto`/`java.security`, available on API 19.
- **Newer than API 19** in the player path: `java.util.function.*` (API 24), `java.util.Base64` (API 26), `android.media.AudioAttributes` (21),
  `AudioTrack.Builder` (23) and `setPerformanceMode` (26) in `AudioTrackSink`, `NotificationChannel` and the foreground service in the service.
  The `java.util` ones are covered by the core library desugaring; the audio output needs a fallback to the old `AudioTrack` constructor; the service
  needs version gates. The scan found no other call (it looked at imports, not at every method call: lint with `minSdk 19` is the real check).
- **Android-dependent files** are few: `AudioTrackSink`, `MediaCodecDecoder`, `CommandThread`, `SendspinPlayerService`, `SendspinServerAdvert`,
  `SendspinNsd` (the same for Snapcast: `SnapcastClientService`, `SnapcastNsd`, `SnapcastServerAdvert`, `SnapcastServerService`).
- **No TLS anywhere on the player and client side.** Sendspin is a plain WebSocket with its own Noise encryption; Snapcast is plain TCP. The only HTTP
  client is `BitmapArtworkEncoder` (the server fetching a cover). So the outdated CA store and the disabled TLS 1.2 of Android 4.4 do not matter.
- **Dex:** `minSdk 19` needs multidex if the method count passes 64k; with R8 and only the lightweight BouncyCastle classes it should not.

## Codecs on old devices (to be checked on the devices)

| | 4.4 (API 19) | 6 (API 23) |
|---|---|---|
| PCM | yes | yes |
| Opus (`MediaCodec`, API 21) | no | yes |
| Vorbis (`MediaCodec`, Snapcast) | yes (since 4.1) | yes |
| FLAC (`MediaCodec`, believed from API 27) | no | no |

The player offers only what the device can decode (`SendspinSettings.playerCodecs`, `SendspinCodecs.order`). A pure-Java FLAC decoder would be extra work and
is not planned: PCM on a local network is about 1.5 Mbit/s. For Snapcast the server must send `codec=pcm` (or Vorbis, Opus on 6) for that stream.

## Things that may hurt on old devices

- **mDNS:** the system `NsdManager` is unreliable on 4.4. A server that cannot find the player needs the address entered by hand, or a bundled small mDNS
  library. (Snapcast clients connect to the server: one address.)
- **Speed:** the X25519 handshake in Java on a slow Dalvik device may take a noticeable moment per connection; the stream itself is cheap. Not measured.
- **Doze (Android 6):** wake lock, Wi-Fi lock and the foreground notification, as in the current service.
- **UI:** a plain framework `Activity`, no AndroidX (current AndroidX needs API 21). The QR scanner (`zxing-android-embedded`) is not checked for API 19:
  start with pasting the pairing token.

## The repositories

```
yaacc-libs                 (new, GPL 3, multi-module Gradle, minSdk 19, Java 11 source with core library desugaring)
  multiroom/               engine, codecs, feed, discovery            (needed by both protocols)
  sendspin/                protocol, crypto, pairing, client, hub, player host
  snapcast/                (later) client, protocol, discovery, server parts
sendspin-player-android    (new, the app: service, settings, display screen)  references yaacc-libs as a git submodule
yaacc-code                 (existing) keeps its own copy until the migration (D2), then depends on yaacc-libs as well
```

Rules for the library: no class of the app (the logger, the preferences, `R`) — small interfaces that the app fills in; every Android class behind a
version gate or an interface; the tests move with the code (JVM tests as they are; the tests that read `src/main/res` stay with the app).
