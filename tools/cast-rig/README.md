# Cast test rig (issue #372)

Two small tools to try the **Cast protocol** (the one of Chromecast, Google TV and OpenChromecast) from a notebook, **before YAACC can talk Cast itself**.
They belong to the spike of the spec `.claude/specs/2027-01-01-issue372-openchromecast/` (task group 1): what does a receiver accept, what does a real
device play, what does the protocol look like on the wire.

| | What it is |
| --- | --- |
| `cast_probe.py` | a command line **sender** (on [pychromecast](https://github.com/home-assistant-libs/pychromecast)): it does what a YAACC sender would do, find the device, connect, launch the Default Media Receiver, load **one URL**, then pause, resume, seek, change the volume and stop at the times you give. It prints every status the receiver reports. It never fetches the URL: the receiver does. |
| `Dockerfile`, `docker-compose.yml` | **OpenChromecast** (MIT, https://github.com/yukarikaname/openchromecast) as a test receiver, built from a pinned commit and run headless without a player: it answers the protocol and plays nothing. |

> Google Cast is a trademark of Google LLC. These tools are independent community work; they are not affiliated with or endorsed by Google, and they use no Google SDK.

## 1. A receiver

- **A real Chromecast or Google TV** in your network: nothing to start. This is the test that settles the open questions of the spec (which codecs and stream
  types play, whether CORS headers are needed, what an `http://` URL in the LAN does).
- **OpenChromecast on your notebook**, from its release page (tray app for Windows, macOS, Linux; APK for Android), or from the source:
  `cargo run --release -- --player none --no-tray -v` (protocol only; `--player mpv` or `vlc` plays the audio and video; `--friendly-name NAME` names it).
- **OpenChromecast in Docker (Linux only)**:
  ```
  cd tools/cast-rig
  docker compose up --build            # RIG_NAME="Living room rig" to name it
  ```
  The compose file uses the host network on purpose: the bridge network of Docker does not carry mDNS multicast, so nothing would find the receiver. Docker
  Desktop on Windows and macOS runs a virtual machine and cannot do that: use the release there. (The Dockerfile was written but **not built in the sandbox
  where this was written**: there was no Docker daemon. What it runs was built natively from the same commit and tried with the probe, see below. If the image
  does not build, say so in the issue.)

Firewall: allow **TCP 8009** (the protocol) and **UDP 5353** (mDNS) on the receiver's host, for the network of the sender.

## 2. The probe (`cast_probe.py`)

```
cd tools/cast-rig
python3 -m venv .venv
.venv/bin/pip install --no-input -r requirements.txt         # Windows: .venv\Scripts\pip ... and .venv\Scripts\python
.venv/bin/python cast_probe.py --browse 5                     # the devices that announce _googlecast._tcp
.venv/bin/python cast_probe.py 192.168.1.50                   # connect, print the state of the receiver
python3 -m http.server 8000                                   # in a folder with test files, in another terminal
.venv/bin/python cast_probe.py 192.168.1.50 --play http://192.168.1.20:8000/song.mp3 --content-type audio/mpeg \
    --do "pause@6,resume@9,seek:30@12,volume:0.3@15,stop@24" --seconds 30
.venv/bin/python cast_probe.py 192.168.1.50 --play ... --trace           # also every message in both directions
```

- The URL must be one **the receiver** can reach (its address, not `localhost`, unless the receiver runs on the same machine).
- `--do` takes `pause`, `resume`, `stop`, `quit`, `mute`, `unmute`, `seek:SECONDS`, `volume:0.0-1.0`, each with `@seconds` after the load.
- Things to try and to write down, with the model of the receiver and its version (the spec marks them *unverified*): `audio/mpeg`, `audio/flac`, `audio/ogg`,
  `audio/aac`, `video/mp4`, `image/jpeg`, an `m3u8` playlist; a URL from a server that sends no CORS headers; a wrong content type; a stream that is `LIVE`
  (`--stream-type LIVE`); what `idle reason:` says when the receiver cannot play the file.
- `--browse` and the connection need `pychromecast` and `zeroconf` (requirements.txt); the parsing of the arguments needs nothing:
  `python3 -s -m unittest test_cast_probe`.
- Exit codes: 0 ok (or devices found), 1 nothing found by `--browse`, 2 no connection, 130 stopped with Ctrl+C.

### What was tried (2027-01-02, Linux, no real device)

OpenChromecast 1.3.1 (commit `f9c93f0`), run natively with `--player none --no-tray`, and the probe against `127.0.0.1:18009` with an HTTP server for the URL:
connect, launch of the Default Media Receiver (`CC1AD845`), `LOAD`, `pause`, `resume`, `seek`, `volume` (the receiver reported 0.3), `stop` (`IDLE`, reason
`CANCELLED`) all went through. Without a player the media state stays `BUFFERING`: nothing plays. **Not tried:** a real Chromecast, a playing receiver, mDNS
(no network neighbours in the sandbox), the Docker image.

## 3. A capture of real traffic

OpenChromecast has a sniffer that sits between a sender and a device and writes the messages down, for the comparison with what YAACC sends later:

```
cargo run --bin cast-sniff -- --listen 0.0.0.0:8009 --target 192.168.1.50:8009 --out ./capture
```

(in the OpenChromecast checkout; point the sender at the notebook instead of the device.)
